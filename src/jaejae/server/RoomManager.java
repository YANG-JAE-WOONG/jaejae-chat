package jaejae.server;

import java.util.ArrayList;

import jaejae.common.Protocol;

/**
 * 접속자 명단과 방 목록을 같이 관리한다 (11주차, docs/PROTOCOL.md v0.2).
 *
 * 밖에서 부르는 메서드는 모두 synchronized 다. 서버에 RoomManager 는 하나뿐이라서
 * 여러 사용자 스레드가 동시에 방을 만들거나 옮겨도 한 번에 한 명씩 처리된다.
 * (스레드 동기화는 부교재 명품 JAVA 13장 참고)
 *
 * 방 상태를 바꾸는 일과 그 결과를 알리는 전송(ROOM_JOINED, ENTER, LEAVE, ROOM_LIST)을 같은 락 안에서 한다.
 * 락 밖에서 보내면 두 사람이 거의 동시에 방을 만들 때 나중 목록(방 2개)이 먼저 도착하고
 * 먼저 만든 목록(방 1개)이 뒤에 도착해서, 받는 사람 화면에 방 하나가 빠진 목록이 남을 수 있다.
 *
 * 락 순서는 RoomManager -> ClientHandler.send() 한 방향뿐이다 (send 안에서는 RoomManager 를 부르지 않음).
 * 그래서 두 스레드가 서로 상대의 락을 기다리는 데드락은 생기지 않는다.
 */
class RoomManager {

    private ChatServer server;
    /** 로그인을 마친 사용자 (닉네임 중복 검사용) */
    private ArrayList<ClientHandler> users = new ArrayList<>();
    /** 방 목록. 만든 순서대로 들어 있고 로비가 항상 첫 번째 */
    private ArrayList<Room> rooms = new ArrayList<>();
    private Room lobby = new Room(Protocol.LOBBY);

    RoomManager(ChatServer server) {
        this.server = server;
        rooms.add(lobby);
    }

    /**
     * 닉네임 중복 검사, 명단 추가, 로비 입장을 한 번에 한다.
     * 성공하면 이 사용자는 LOGIN_OK, ROOM_JOINED|로비, ROOM_LIST, INFO 순서로 받는다.
     */
    synchronized boolean login(ClientHandler user) {
        for (ClientHandler u : users) {
            if (u.getUserName().equals(user.getUserName())) {
                return false;
            }
        }
        users.add(user);
        server.log("입장: " + user.getUserName() + " (현재 " + users.size() + "명)");
        user.send(Protocol.make(Protocol.LOGIN_OK, user.getUserName()));
        enter(user, lobby);
        sendRoomListToAll();
        user.send(Protocol.make(Protocol.INFO, "현재 접속자 " + users.size() + "명"));
        return true;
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

    /** 요청한 사람에게만 지금 방 목록을 보낸다. */
    synchronized void sendRoomList(ClientHandler user) {
        user.send(roomListMessage());
    }

    /** 서버를 끌 때 쓰는 접속자 목록 복사본 */
    synchronized ArrayList<ClientHandler> usersCopy() {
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

    /** 방에 넣고, 그 방에 먼저 있던 사람에게 ENTER, 나에게 ROOM_JOINED 를 보낸다. */
    private void enter(ClientHandler user, Room room) {
        room.sendAll(Protocol.make(Protocol.ENTER, user.getUserName()), null);
        room.add(user);
        user.setRoom(room);
        user.send(Protocol.make(Protocol.ROOM_JOINED, room.getName()));
    }

    /** 지금 방에서 빼고 남은 사람에게 LEAVE 를 보낸다. 내가 마지막이었으면 방을 지운다 (로비는 안 지움). */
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
}
