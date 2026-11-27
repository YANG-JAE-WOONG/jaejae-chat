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
    /**
     * 이미 투표한 사람의 닉네임과 그 사람이 고른 번호(1부터). 같은 순서로 넣어서 i 번째끼리 짝이 된다.
     * 닉네임으로 기억하므로 방을 나갔다 다시 들어와도 한 표가 그대로 남는다.
     */
    private ArrayList<String> voters = new ArrayList<>();
    private ArrayList<Integer> choices = new ArrayList<>();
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

    /** 이 사람이 고른 선택지 번호(1부터). 아직 투표하지 않았으면 0. */
    int choiceOf(String name) {
        for (int i = 0; i < voters.size(); i++) {
            if (voters.get(i).equals(name)) {
                return choices.get(i);
            }
        }
        return 0;
    }

    /** number 는 1부터. 검사(진행 중인지, 이미 투표했는지, 번호 범위)는 부르는 쪽에서 먼저 한다. */
    void cast(String name, int number) {
        voters.add(name);
        choices.add(number);
        counts[number - 1]++;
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
