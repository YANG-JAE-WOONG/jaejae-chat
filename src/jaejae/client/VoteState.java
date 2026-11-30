package jaejae.client;

import java.util.ArrayList;
import java.util.List;
import jaejae.common.Protocol;

/** 현재 방의 투표 상태. ChatClient가 EDT에서만 변경한다. 서버에는 방 이름/투표 ID가 없다. */
final class VoteState {
    enum Pending { NONE, CREATE, CAST, END }

    record Snapshot(boolean open, String creator, String question, List<String> options, List<Integer> counts) {
        int total() { return counts.stream().mapToInt(Integer::intValue).sum(); }
        boolean sameQuestion(Snapshot other) {
            return creator.equals(other.creator) && question.equals(other.question) && options.equals(other.options);
        }
    }

    Snapshot current;
    int myChoice;
    long generation;
    Pending pending = Pending.NONE;
    String notice = "";

    void reset() {
        current = null;
        myChoice = 0;
        pending = Pending.NONE;
        notice = "";
        generation++;
    }

    boolean canCreate() { return pending == Pending.NONE && (current == null || !current.open()); }
    boolean canCast() { return pending == Pending.NONE && current != null && current.open() && myChoice == 0; }
    boolean canEnd(String nickname) {
        return pending == Pending.NONE && current != null && current.open() && current.creator().equals(nickname);
    }

    void begin(Pending request) { pending = request; notice = "서버 응답을 기다리는 중입니다…"; }

    void receiveVote(String message, String nickname) {
        Snapshot next = parse(message); // 잘못된 응답은 기존 상태를 훼손하지 않는다.
        boolean fresh = current == null || !current.sameQuestion(next)
                || (!current.open() && next.open())
                || (next.open() && next.total() == 0 && current.total() > 0);
        Pending waiting = pending;
        if (fresh) {
            myChoice = 0;
            generation++;
            notice = "";
            // 다른 사람의 생성이 먼저 도착하면 내 CREATE 거부 응답까지 기다린다.
            pending = waiting == Pending.CREATE ? waiting : Pending.NONE;
            if (pending != Pending.NONE) notice = "서버 응답을 기다리는 중입니다…";
        }
        current = next;
        if ((pending == Pending.CREATE && fresh && next.open() && next.creator().equals(nickname))
                || (pending == Pending.END && !next.open())) {
            pending = Pending.NONE;
            notice = "";
        }
        // CAST는 집계가 변해도 유지한다. 성공 여부는 VOTED만 알려 준다.
    }

    void receiveVoted(String message) {
        String[] p = message.split("\\|", -1);
        if (p.length != 2 || !Protocol.VOTED.equals(p[0]) || current == null)
            throw new IllegalArgumentException("잘못된 VOTED 응답");
        int choice = Integer.parseInt(p[1]);
        if (choice < 1 || choice > current.options().size()) throw new IllegalArgumentException("잘못된 선택 번호");
        myChoice = choice;
        if (pending == Pending.CAST) pending = Pending.NONE;
        notice = "";
    }

    void fail(String reason) { pending = Pending.NONE; notice = reason; }

    static Snapshot parse(String message) {
        String[] p = message.split("\\|", -1);
        if (p.length < 6 || p.length > 9 || !Protocol.VOTE.equals(p[0])
                || !(Protocol.VOTE_OPEN.equals(p[1]) || Protocol.VOTE_CLOSED.equals(p[1]))
                || !Protocol.isValidName(p[2]) || !Protocol.isValidVoteQuestion(p[3]))
            throw new IllegalArgumentException("잘못된 VOTE 응답");
        List<String> options = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        int total = 0;
        for (int i = 4; i < p.length; i++) {
            int colon = p[i].lastIndexOf(':');
            if (colon < 1) throw new IllegalArgumentException("잘못된 투표 선택지");
            String option = p[i].substring(0, colon);
            int count = Integer.parseInt(p[i].substring(colon + 1));
            if (!Protocol.isValidVoteOption(option) || options.contains(option) || count < 0)
                throw new IllegalArgumentException("잘못된 투표 집계");
            total = Math.addExact(total, count);
            options.add(option); counts.add(count);
        }
        return new Snapshot(Protocol.VOTE_OPEN.equals(p[1]), p[2], p[3], List.copyOf(options), List.copyOf(counts));
    }

    /** 서버와 같은 trim/Java 문자열 길이 검사에, 전송 구분자 검사를 더한다. */
    static String createMessage(String question, List<String> rawOptions) {
        if (question == null || question.contains(Protocol.SEP) || !Protocol.isValidVoteQuestion(question))
            throw new IllegalArgumentException("질문은 1~50자이며 '|'를 사용할 수 없습니다.");
        if (rawOptions.size() < Protocol.MIN_VOTE_OPTIONS || rawOptions.size() > Protocol.MAX_VOTE_OPTIONS)
            throw new IllegalArgumentException("선택지는 2~5개로 입력하세요.");
        List<String> options = new ArrayList<>();
        for (String raw : rawOptions) {
            if (raw == null || raw.contains(Protocol.SEP) || !Protocol.isValidVoteOption(raw))
                throw new IllegalArgumentException("선택지는 1~20자이며 '|'와 ':'를 사용할 수 없습니다.");
            String option = raw.trim();
            if (options.contains(option)) throw new IllegalArgumentException("같은 선택지가 두 번 있습니다.");
            options.add(option);
        }
        return Protocol.VOTE_CREATE + Protocol.SEP + question.trim() + Protocol.SEP + String.join(Protocol.SEP, options);
    }
}
