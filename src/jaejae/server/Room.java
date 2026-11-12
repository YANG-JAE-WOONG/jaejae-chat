package jaejae.server;

import java.util.ArrayList;
import java.util.List;

/**
 * 채팅방 하나 (11주차). 이름과 지금 들어와 있는 사람 목록만 가진다.
 *
 * 이 클래스에는 synchronized 가 없다. 방을 만들고·지우고·사람을 넣고·빼는 일은 모두
 * RoomManager 의 synchronized 메서드 안에서만 일어나므로, 한 번에 한 스레드만 이 객체를 만진다.
 */
class Room {

    private final String name;
    private final List<ClientHandler> members = new ArrayList<>();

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

    /** 이 방 사람에게만 보낸다. except 가 있으면 그 사람은 뺀다. (10주차 broadcast 를 방 단위로 좁힌 것) */
    void sendAll(String msg, ClientHandler except) {
        for (ClientHandler u : members) {
            if (u != except) {
                u.send(msg);
            }
        }
    }
}
