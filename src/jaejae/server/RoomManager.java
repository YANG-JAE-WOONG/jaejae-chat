package jaejae.server;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jaejae.common.Protocol;

/**
 * 접속자 명단과 방 목록을 함께 관리한다 (11주차, docs/PROTOCOL.md v0.2).
 *
 * 공개 메서드는 모두 synchronized 다. 즉 이 객체 하나가 서버 전체의 "방 자물쇠"다.
 * 여러 사용자 스레드(ClientHandler)가 동시에 방을 만들고 옮겨도 한 번에 한 명씩만 처리된다.
 *
 * 상태를 바꾸는 일과 그 결과를 알리는 전송(ROOM_JOINED · ENTER · LEAVE · ROOM_LIST)을 같은 자물쇠 안에서 한다.
 * 자물쇠 밖에서 보내면, 두 사람이 거의 동시에 방을 만들 때 나중 목록(방 2개)이 먼저 도착하고
 * 먼저 만든 목록(방 1개)이 뒤에 도착해, 받는 사람 화면에 방 하나가 빠진 채로 남을 수 있다.
 *
 * 자물쇠 순서: RoomManager → ClientHandler.send() 한 방향뿐이다 (send 는 RoomManager 를 부르지 않음).
 * 그래서 두 자물쇠를 서로 반대 순서로 기다리는 교착 상태(deadlock)가 생기지 않는다.
 */
class RoomManager {

    private final ChatServer server;
    /** 로그인을 마친 사용자 (닉네임 중복 검사용) */
    private final List<ClientHandler> users = new ArrayList<>();
    /** 방 이름 → 방. LinkedHashMap 이라 넣은 순서(= 만든 순서)대로 돈다. 로비가 항상 첫 번째 */
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    private final Room lobby = new Room(Protocol.LOBBY);

    RoomManager(ChatServer server) {
        this.server = server;
        rooms.put(lobby.getName(), lobby);
    }

    /**
     * 닉네임 중복 검사 → 명단 추가 → 로비 입장을 한 번에 한다.
     * 성공하면 이 사용자는 LOGIN_OK → ROOM_JOINED|로비 → ROOM_LIST → INFO 순서로 받는다.
     */
    synchronized boolean login(ClientHandler user) {
        for (ClientHandler u : users) {
            if (u.getUserName().equals(user.getUserName())) {
                return false;
            }
        }
        users.add(user);
        server.log("입장: " + user.getUserName() + " · 현재 " + users.size() + "명");
        user.send(Protocol.make(Protocol.LOGIN_OK, user.getUserName()));
        enter(user, lobby);
        sendRoomListToAll();
        user.send(Protocol.make(Protocol.INFO, "현재 접속자 " + users.size() + "명"));
        return true;
    }

    /** 명단과 방에서 뺀다. 실제로 빠졌으면 true (같은 사용자를 두 번 정리해도 알림은 한 번만). */
    synchronized boolean logout(ClientHandler user) {
        if (!users.remove(user)) {
            return false;
        }
        leaveCurrent(user);
        sendRoomListToAll();
        server.log("퇴장: " + user.getUserName() + " · 현재 " + users.size() + "명");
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
        String name = rawName.strip();
        if (rooms.containsKey(name)) {
            fail(user, "이미 있는 방 이름입니다.");
            return;
        }
        leaveCurrent(user);
        Room room = new Room(name);
        rooms.put(name, room);
        server.log("방 생성: " + name + " (" + user.getUserName() + ")");
        enter(user, room);
        sendRoomListToAll();
    }

    synchronized void joinRoom(ClientHandler user, String rawName) {
        Room room = rawName == null ? null : rooms.get(rawName.strip());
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

    /** 지금 방에서 나가 로비로 간다. */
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

    synchronized List<ClientHandler> usersSnapshot() {
        return new ArrayList<>(users);
    }

    // ── 아래는 synchronized 메서드 안에서만 부르는 도우미 (자물쇠를 이미 잡은 상태) ──

    /** 방에 넣고, 그 방에 먼저 있던 사람에게 ENTER, 나에게 ROOM_JOINED. */
    private void enter(ClientHandler user, Room room) {
        room.sendAll(Protocol.make(Protocol.ENTER, user.getUserName()), null);
        room.add(user);
        user.setRoom(room);
        user.send(Protocol.make(Protocol.ROOM_JOINED, room.getName()));
    }

    /** 지금 방에서 빼고, 남은 사람에게 LEAVE. 내가 마지막이었으면 방을 지운다 (로비는 지우지 않음). */
    private void leaveCurrent(ClientHandler user) {
        Room room = user.getRoom();
        if (room == null) {
            return;
        }
        room.remove(user);
        user.setRoom(null);
        room.sendAll(Protocol.make(Protocol.LEAVE, user.getUserName()), null);
        if (room != lobby && room.isEmpty()) {
            rooms.remove(room.getName());
            server.log("방 삭제: " + room.getName() + " (빈 방)");
        }
    }

    /** ROOM_LIST|로비:3|스터디:2 */
    private String roomListMessage() {
        StringBuilder sb = new StringBuilder(Protocol.ROOM_LIST);
        for (Room r : rooms.values()) {
            sb.append(Protocol.SEP).append(r.getName()).append(Protocol.ROOM_COUNT_SEP).append(r.size());
        }
        return sb.toString();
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
