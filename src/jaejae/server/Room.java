package jaejae.server;

import java.util.ArrayList;

/**
 * 채팅방 하나. 이름과 지금 들어와 있는 사람 목록을 가진다.
 * RoomManager 의 synchronized 메서드 안에서만 쓰기 때문에 여기에는 synchronized 를 붙이지 않았다.
 */
class Room {

    private String name;
    private ArrayList<ClientHandler> members = new ArrayList<>();

    Room(String name) {
        this.name = name;
    }

    String getName() {
        return name;
    }

    void add(ClientHandler user) {
        members.add(user);
    }

    void remove(ClientHandler user) {
        members.remove(user);
    }

    boolean isEmpty() {
        return members.isEmpty();
    }

    int size() {
        return members.size();
    }

    /** 이 방 사람에게만 보낸다. except 가 있으면 그 사람은 빼고 보낸다. */
    void sendAll(String msg, ClientHandler except) {
        for (ClientHandler u : members) {
            if (u != except) {
                u.send(msg);
            }
        }
    }
}
