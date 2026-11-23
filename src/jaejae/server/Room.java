package jaejae.server;

import java.util.ArrayList;

import jaejae.common.Protocol;

/**
 * 채팅방 하나. 이름, 지금 들어와 있는 사람 목록, 이 방의 투표(없으면 null)를 가진다.
 * RoomManager 의 synchronized 메서드 안에서만 쓰기 때문에 여기에는 synchronized 를 붙이지 않았다.
 */
class Room {

    private String name;
    private ArrayList<ClientHandler> members = new ArrayList<>();
    /** 방마다 투표는 하나만. 끝난 투표도 새 투표를 만들 때까지 남겨 둔다. */
    private Vote vote;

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

    Vote getVote() {
        return vote;
    }

    void setVote(Vote vote) {
        this.vote = vote;
    }

    /** 예) MEMBERS|스터디|재웅|재우 (들어온 순서) */
    String membersMessage() {
        String msg = Protocol.MEMBERS + Protocol.SEP + name;
        for (ClientHandler u : members) {
            msg = msg + Protocol.SEP + u.getUserName();
        }
        return msg;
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
