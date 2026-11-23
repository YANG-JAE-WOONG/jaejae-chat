package jaejae.server;

import java.util.ArrayList;

import jaejae.common.Protocol;

/**
 * 방 하나의 투표. 질문, 선택지, 선택지별 표 수, 이미 투표한 사람을 가진다.
 * Room 처럼 RoomManager 의 synchronized 메서드 안에서만 쓰기 때문에 여기에는 synchronized 를 붙이지 않았다.
 */
class Vote {

    private String creator;
    private String question;
    private ArrayList<String> options;
    private int[] counts;
    /** 이미 투표한 사람의 닉네임. 한 사람이 두 번 투표하지 못하게 막는 데 쓴다. */
    private ArrayList<String> voters = new ArrayList<>();
    private boolean open = true;

    Vote(String creator, String question, ArrayList<String> options) {
        this.creator = creator;
        this.question = question;
        this.options = options;
        this.counts = new int[options.size()];
    }

    String getCreator() {
        return creator;
    }

    boolean isOpen() {
        return open;
    }

    int optionCount() {
        return options.size();
    }

    boolean hasVoted(String name) {
        return voters.contains(name);
    }

    /** index 는 0부터. 검사(진행 중인지, 이미 투표했는지, 번호 범위)는 부르는 쪽에서 먼저 한다. */
    void cast(String name, int index) {
        voters.add(name);
        counts[index]++;
    }

    void close() {
        open = false;
    }

    /** 예) VOTE|OPEN|재웅|점심 메뉴?|짜장:2|짬뽕:1 */
    String stateMessage() {
        String msg = Protocol.VOTE + Protocol.SEP + (open ? Protocol.VOTE_OPEN : Protocol.VOTE_CLOSED)
                + Protocol.SEP + creator + Protocol.SEP + question;
        for (int i = 0; i < options.size(); i++) {
            msg = msg + Protocol.SEP + options.get(i) + Protocol.ROOM_COUNT_SEP + counts[i];
        }
        return msg;
    }
}
