package jaejae.server;

import java.util.ArrayList;

import jaejae.common.Protocol;

/**
 * 접속자 명단과 방 목록을 같이 관리한다. 방 안의 참여자 목록과 투표도 여기서 바꾼다.
 * 밖에서 부르는 메서드는 모두 synchronized 라서 여러 스레드가 동시에 방을 바꿔도 한 번에 하나씩 처리된다.
 *
 * 결과를 알리는 send(ENTER, LEAVE, ROOM_LIST 등)도 락 안에서 부른다. 락 밖에서 부르면
 * 나중에 만든 방 목록이 먼저 도착하고 옛날 목록이 뒤에 도착해서 화면에 방이 빠질 수 있다.
 * send() 는 보낼 목록에 넣기만 하므로 받는 사람이 읽지 않아도 락을 오래 잡지 않는다.
 * send() 안에서는 RoomManager 를 부르지 않으므로 락 순서가 한 방향이라 데드락이 생기지 않는다.
 */
class RoomManager {

    private ChatServer server;
    /** 로그인을 마친 사용자 (닉네임 중복 검사용) */
    private ArrayList<ClientHandler> users = new ArrayList<>();
    /** 방 목록. 만든 순서대로 들어 있고 로비가 항상 첫 번째 */
    private ArrayList<Room> rooms = new ArrayList<>();
    private Room lobby = new Room(Protocol.LOBBY);
    /** 서버를 끄는 중이면 새 로그인을 받지 않는다. */
    private boolean closing = false;

    RoomManager(ChatServer server) {
        this.server = server;
        rooms.add(lobby);
    }

    /**
     * 닉네임 중복 검사, 명단 추가, 로비 입장을 한 번에 한다.
     * 성공하면 null 을 돌려주고, 이 사용자는 LOGIN_OK, ROOM_JOINED|로비, MEMBERS, (로비에 투표가 있으면 VOTE), ROOM_LIST, INFO 순서로 받는다.
     * 실패하면 거부 이유를 돌려준다.
     */
    synchronized String login(ClientHandler user) {
        if (closing) {
            return "서버가 종료 중입니다.";
        }
        for (ClientHandler u : users) {
            if (u.getUserName().equals(user.getUserName())) {
                return "이미 사용 중인 닉네임입니다.";
            }
        }
        users.add(user);
        server.log("입장: " + user.getUserName() + " (현재 " + users.size() + "명)");
        user.send(Protocol.make(Protocol.LOGIN_OK, user.getUserName()));
        enter(user, lobby);
        sendRoomListToAll();
        user.send(Protocol.make(Protocol.INFO, "현재 접속자 " + users.size() + "명"));
        return null;
    }

    /** 명단과 방에서 뺀다. 실제로 빠졌으면 true (같은 사용자를 두 번 정리해도 알림은 한 번만 간다). */
    synchronized boolean logout(ClientHandler user) {
        if (!users.remove(user)) {
            return false;
        }
        leaveCurrent(user);
        sendRoomListToAll();
        server.log("퇴장: " + user.getUserName() + " (현재 " + users.size() + "명)");
        return true;
    }

    /** 지금 있는 방 사람에게만(나 포함) 채팅을 보낸다. */
    synchronized void chat(ClientHandler user, String text) {
        Room room = user.getRoom();
        if (room != null) {
            server.log("[" + room.getName() + "] " + user.getUserName() + ": " + text);
            room.sendAll(Protocol.make(Protocol.CHAT, user.getUserName(), text), null);
        }
    }

    synchronized void createRoom(ClientHandler user, String rawName) {
        if (!Protocol.isValidRoomName(rawName)) {
            fail(user, "방 이름은 1~" + Protocol.MAX_ROOM_NAME_LENGTH + "자, '|' ':' 없이 입력하세요.");
            return;
        }
        String name = rawName.trim();
        if (findRoom(name) != null) {
            fail(user, "이미 있는 방 이름입니다.");
            return;
        }
        leaveCurrent(user);
        Room room = new Room(name);
        rooms.add(room);
        server.log("방 생성: " + name + " (" + user.getUserName() + ")");
        enter(user, room);
        sendRoomListToAll();
    }

    synchronized void joinRoom(ClientHandler user, String rawName) {
        Room room = null;
        if (rawName != null) {
            room = findRoom(rawName.trim());
        }
        if (room == null) {
            fail(user, "없는 방입니다.");
            return;
        }
        if (room == user.getRoom()) {
            fail(user, "이미 들어와 있는 방입니다.");
            return;
        }
        leaveCurrent(user);
        enter(user, room);
        sendRoomListToAll();
    }

    /** 지금 방에서 나와 로비로 간다. */
    synchronized void leaveRoom(ClientHandler user) {
        if (user.getRoom() == lobby) {
            fail(user, "로비에서는 나갈 수 없습니다.");
            return;
        }
        leaveCurrent(user);
        enter(user, lobby);
        sendRoomListToAll();
    }

    /** 지금 있는 방 사람에게만(나 포함) 이모티콘 이름을 보낸다. 이름 검사는 ClientHandler 가 먼저 한다. */
    synchronized void emoji(ClientHandler user, String emojiName) {
        Room room = user.getRoom();
        if (room != null) {
            server.log("[" + room.getName() + "] " + user.getUserName() + " 이모티콘 " + emojiName);
            room.sendAll(Protocol.make(Protocol.EMOJI, user.getUserName(), emojiName), null);
        }
    }

    /**
     * 지금 방에 투표를 만든다. p 는 VOTE_CREATE 메시지를 '|' 로 모두 자른 것이다.
     * p[0] = VOTE_CREATE, p[1] = 질문, p[2] 부터 선택지.
     * 방에 진행 중인 투표가 있으면 거부하고, 끝난 투표는 새 투표로 바꾼다.
     */
    synchronized void createVote(ClientHandler user, String[] p) {
        Room room = user.getRoom();
        Vote old = room.getVote();
        if (old != null && old.isOpen()) {
            voteFail(user, "이미 진행 중인 투표가 있습니다.");
            return;
        }
        if (p.length < 2 || !Protocol.isValidVoteQuestion(p[1])) {
            voteFail(user, "질문은 1~" + Protocol.MAX_VOTE_QUESTION_LENGTH + "자로 입력하세요.");
            return;
        }
        int optionCount = p.length - 2;
        if (optionCount < Protocol.MIN_VOTE_OPTIONS || optionCount > Protocol.MAX_VOTE_OPTIONS) {
            voteFail(user, "선택지는 " + Protocol.MIN_VOTE_OPTIONS + "~" + Protocol.MAX_VOTE_OPTIONS + "개로 입력하세요.");
            return;
        }
        ArrayList<String> options = new ArrayList<>();
        for (int i = 2; i < p.length; i++) {
            if (!Protocol.isValidVoteOption(p[i])) {
                voteFail(user, "선택지는 1~" + Protocol.MAX_VOTE_OPTION_LENGTH + "자, ':' 없이 입력하세요.");
                return;
            }
            String option = p[i].trim();
            if (options.contains(option)) {
                voteFail(user, "같은 선택지가 두 번 있습니다.");
                return;
            }
            options.add(option);
        }
        Vote vote = new Vote(user.getUserName(), p[1].trim(), options);
        room.setVote(vote);
        server.log("[" + room.getName() + "] 투표 시작: " + p[1].trim() + " (" + user.getUserName() + ")");
        room.sendAll(vote.stateMessage(), null);
    }

    /** 지금 방의 투표에 한 표를 넣고, 바뀐 집계를 방 사람 모두에게 보낸다. numberText 는 1부터 세는 선택지 번호. */
    synchronized void castVote(ClientHandler user, String numberText) {
        Room room = user.getRoom();
        Vote vote = room.getVote();
        if (vote == null || !vote.isOpen()) {
            voteFail(user, "진행 중인 투표가 없습니다.");
            return;
        }
        if (vote.hasVoted(user.getUserName())) {
            voteFail(user, "이미 투표했습니다.");
            return;
        }
        int number = 0;
        try {
            number = Integer.parseInt(numberText.trim());
        } catch (NumberFormatException e) {
            number = 0;   // 숫자가 아니면 아래에서 없는 선택지로 거부
        }
        if (number < 1 || number > vote.optionCount()) {
            voteFail(user, "없는 선택지입니다.");
            return;
        }
        vote.cast(user.getUserName(), number);
        server.log("[" + room.getName() + "] " + user.getUserName() + " 투표 " + number + "번");
        room.sendAll(vote.stateMessage(), null);
        user.send(Protocol.make(Protocol.VOTED, String.valueOf(number)));   // 투표한 사람에게만
    }

    /** 투표를 끝낸다. 만든 사람만 끝낼 수 있고, 끝나면 최종 결과(CLOSED)를 방 사람 모두에게 보낸다. */
    synchronized void endVote(ClientHandler user) {
        Room room = user.getRoom();
        Vote vote = room.getVote();
        if (vote == null || !vote.isOpen()) {
            voteFail(user, "진행 중인 투표가 없습니다.");
            return;
        }
        if (!vote.getCreator().equals(user.getUserName())) {
            voteFail(user, "투표를 만든 사람만 끝낼 수 있습니다.");
            return;
        }
        vote.close();
        server.log("[" + room.getName() + "] 투표 종료: " + vote.stateMessage());
        room.sendAll(vote.stateMessage(), null);
    }

    /** 요청한 사람에게만 지금 방 목록을 보낸다. */
    synchronized void sendRoomList(ClientHandler user) {
        user.send(roomListMessage());
    }

    /**
     * 서버를 끌 때 부른다. 새 로그인을 막고, 접속자 모두에게 안내를 넣은 뒤 그것까지 보내면 닫게 한다.
     * 정해진 시간 안에 못 보낸 사람을 바로 끊을 수 있도록 접속자 목록 복사본을 돌려준다.
     */
    synchronized ArrayList<ClientHandler> shutdown() {
        closing = true;
        for (ClientHandler u : users) {
            u.send(Protocol.make(Protocol.INFO, "서버가 종료되어 연결이 끊어집니다."));
            u.finish();
        }
        server.log("서버 종료 안내 보냄 (" + users.size() + "명)");
        return new ArrayList<>(users);
    }

    // 아래 메서드들은 위의 synchronized 메서드 안에서만 부른다 (이미 락을 잡은 상태).

    /** 이름으로 방을 찾는다. 없으면 null. */
    private Room findRoom(String name) {
        for (Room r : rooms) {
            if (r.getName().equals(name)) {
                return r;
            }
        }
        return null;
    }

    /**
     * 방에 넣고, 그 방에 먼저 있던 사람에게 ENTER, 나에게 ROOM_JOINED 를 보낸 뒤
     * 나를 포함한 방 사람 모두에게 새 참여자 목록(MEMBERS)을 보낸다.
     * 방에 투표가 있으면 나에게만 지금 투표 상태를 보내고, 이미 투표한 사람이면 고른 번호(VOTED)도 보낸다.
     */
    private void enter(ClientHandler user, Room room) {
        room.sendAll(Protocol.make(Protocol.ENTER, user.getUserName()), null);
        room.add(user);
        user.setRoom(room);
        user.send(Protocol.make(Protocol.ROOM_JOINED, room.getName()));
        room.sendAll(room.membersMessage(), null);
        Vote vote = room.getVote();
        if (vote != null) {
            user.send(vote.stateMessage());
            int choice = vote.choiceOf(user.getUserName());
            if (choice > 0) {
                user.send(Protocol.make(Protocol.VOTED, String.valueOf(choice)));
            }
        }
    }

    /**
     * 지금 방에서 빼고 남은 사람에게 LEAVE 와 새 참여자 목록을 보낸다.
     * 내가 마지막이었으면 방을 지운다 (로비는 안 지움). 방의 투표도 방과 같이 없어진다.
     * 방이 남는데 내가 진행 중인 투표를 만든 사람이면, 그 투표를 끝낼 사람이 없어지므로 지금까지의 표로 끝낸다.
     */
    private void leaveCurrent(ClientHandler user) {
        Room room = user.getRoom();
        if (room == null) {
            return;
        }
        room.remove(user);
        user.setRoom(null);
        room.sendAll(Protocol.make(Protocol.LEAVE, user.getUserName()), null);
        if (room != lobby && room.isEmpty()) {
            rooms.remove(room);
            server.log("방 삭제: " + room.getName() + " (빈 방)");
        } else {
            room.sendAll(room.membersMessage(), null);
            Vote vote = room.getVote();
            if (vote != null && vote.isOpen() && vote.getCreator().equals(user.getUserName())) {
                vote.close();
                server.log("[" + room.getName() + "] 만든 사람이 나가서 투표 종료: " + vote.stateMessage());
                room.sendAll(Protocol.make(Protocol.INFO, "투표를 만든 " + user.getUserName() + "님이 나가서 투표가 끝났습니다."), null);
                room.sendAll(vote.stateMessage(), null);
            }
        }
    }

    /** 예) ROOM_LIST|로비:3|스터디:2 */
    private String roomListMessage() {
        String msg = Protocol.ROOM_LIST;
        for (Room r : rooms) {
            msg = msg + Protocol.SEP + r.getName() + Protocol.ROOM_COUNT_SEP + r.size();
        }
        return msg;
    }

    private void sendRoomListToAll() {
        String msg = roomListMessage();
        for (ClientHandler u : users) {
            u.send(msg);
        }
    }

    private void fail(ClientHandler user, String reason) {
        user.send(Protocol.make(Protocol.ROOM_FAIL, reason));
    }

    private void voteFail(ClientHandler user, String reason) {
        user.send(Protocol.make(Protocol.VOTE_FAIL, reason));
    }
}
