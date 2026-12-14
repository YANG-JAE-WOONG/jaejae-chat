package jaejae.test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import jaejae.common.Protocol;
import jaejae.server.ChatServer;

/**
 * 완료 기준을 자동으로 돌려 보는 시나리오 테스트 (JUnit 없이 main 으로 실행).
 * [1]~[7] 10주차(로그인·채팅·퇴장), [8]~[15] 11주차(채팅방, docs/PROTOCOL.md v0.2),
 * [16]~[21] 12주차(참여자 목록·이모티콘·투표, v0.3), [22]~[26] 13주차(늦게 들어온 사람의 투표 상태, VOTED, v0.4),
 * [27]~[32] 14주차(만든 사람 퇴장, 빈 방, 읽지 않는 클라이언트, 서버 종료).
 *
 * 실행: java jaejae.test.ServerScenarioTest
 * 빈 포트로 서버를 띄우고, 가짜 클라이언트 여러 개로 접속해 결과를 확인한다. 실패하면 종료 코드 1.
 */
public class ServerScenarioTest {

    private static int passed = 0;
    private static int failed = 0;

    /** 소켓 하나 + 받은 메시지를 기다리는 기능만 있는 가짜 클라이언트 */
    static class Bot implements AutoCloseable {
        final String name;
        final Socket socket;
        final DataInputStream in;
        final DataOutputStream out;

        Bot(String name, int port) throws IOException {
            this.name = name;
            socket = new Socket("localhost", port);
            socket.setSoTimeout(2000);
            in = new DataInputStream(socket.getInputStream());
            out = new DataOutputStream(socket.getOutputStream());
        }

        void send(String msg) throws IOException {
            out.writeUTF(msg);
            out.flush();
        }

        /** 원하는 종류의 메시지가 올 때까지 읽는다 (다른 메시지는 건너뜀). 2초 안에 안 오면 null. */
        String waitFor(String type) throws IOException {
            try {
                while (true) {
                    String msg = in.readUTF();
                    if (Protocol.typeOf(msg).equals(type)) {
                        return msg;
                    }
                }
            } catch (SocketTimeoutException e) {
                return null;
            }
        }

        /** ms 동안 더 오는 메시지가 없을 때까지 모두 읽어 돌려준다. */
        List<String> drain(int ms) throws IOException {
            List<String> got = new ArrayList<>();
            socket.setSoTimeout(ms);
            try {
                while (true) {
                    got.add(in.readUTF());
                }
            } catch (SocketTimeoutException e) {
                return got;
            } finally {
                socket.setSoTimeout(2000);
            }
        }

        /** 조용해질 때까지 읽고, 그중 마지막 ROOM_LIST 를 돌려준다 (없으면 null). */
        String lastRoomList() throws IOException {
            String last = null;
            for (String m : drain(500)) {
                if (Protocol.typeOf(m).equals(Protocol.ROOM_LIST)) {
                    last = m;
                }
            }
            return last;
        }

        /** 로그인하고 첫 안내까지 받은 상태로 만든다. */
        static Bot ready(String name, int port) throws IOException {
            Bot b = login(name, port);
            b.waitFor(Protocol.INFO);
            return b;
        }

        static Bot login(String name, int port) throws IOException {
            Bot b = new Bot(name, port);
            b.send(Protocol.make(Protocol.LOGIN, name));
            return b;
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    static void check(String what, boolean ok, String detail) {
        System.out.println((ok ? "  [통과] " : "  [실패] ") + what + (detail.isEmpty() ? "" : "  → " + detail));
        if (ok) {
            passed++;
        } else {
            failed++;
        }
    }

    public static void main(String[] args) throws Exception {
        ChatServer server = new ChatServer(0);
        int port = server.start();
        System.out.println("== 서버 시나리오 테스트 (포트 " + port + ") ==");

        System.out.println("\n[1] 클라이언트 3개 접속 → 한 명의 메시지가 3명 모두에게");
        Bot a = Bot.login("재웅", port);
        check("재웅 로그인", (Protocol.LOGIN_OK + "|재웅").equals(a.waitFor(Protocol.LOGIN_OK)), "");
        Bot b = Bot.login("재우", port);
        check("재우 로그인", b.waitFor(Protocol.LOGIN_OK) != null, "");
        String enter = a.waitFor(Protocol.ENTER);
        check("먼저 들어온 재웅에게 재우 입장 알림", "ENTER|재우".equals(enter), String.valueOf(enter));
        Bot c = Bot.login("테스터", port);
        c.waitFor(Protocol.LOGIN_OK);
        a.waitFor(Protocol.ENTER);
        b.waitFor(Protocol.ENTER);

        a.send(Protocol.make(Protocol.CHAT, "안녕하세요 | 반갑습니다"));
        for (Bot bot : List.of(a, b, c)) {
            String got = bot.waitFor(Protocol.CHAT);
            check(bot.name + " 수신", "CHAT|재웅|안녕하세요 | 반갑습니다".equals(got), String.valueOf(got));
        }

        System.out.println("\n[2] 한 명을 강제 종료(EXIT 없이 소켓만 닫음) → 나머지 정상 + 퇴장 알림");
        c.close();
        String leaveA = a.waitFor(Protocol.LEAVE);
        String leaveB = b.waitFor(Protocol.LEAVE);
        check("재웅에게 퇴장 알림", "LEAVE|테스터".equals(leaveA), String.valueOf(leaveA));
        check("재우에게 퇴장 알림", "LEAVE|테스터".equals(leaveB), String.valueOf(leaveB));
        b.send(Protocol.make(Protocol.CHAT, "아직 잘 되나요?"));
        String after = a.waitFor(Protocol.CHAT);
        check("강제 종료 후에도 채팅 정상", "CHAT|재우|아직 잘 되나요?".equals(after), String.valueOf(after));

        System.out.println("\n[3] 나가기(EXIT) → 퇴장 알림, 같은 닉네임으로 다시 들어올 수 있음");
        b.send(Protocol.EXIT);
        check("EXIT 후 퇴장 알림", "LEAVE|재우".equals(a.waitFor(Protocol.LEAVE)), "");
        b.close();
        Bot b2 = Bot.login("재우", port);
        check("같은 닉네임 재입장", b2.waitFor(Protocol.LOGIN_OK) != null, "");

        System.out.println("\n[4] 로그인 거부");
        try (Bot dup = Bot.login("재웅", port)) {
            String r = dup.waitFor(Protocol.LOGIN_FAIL);
            check("이미 있는 닉네임 → LOGIN_FAIL", r != null, String.valueOf(r));
        }
        try (Bot bad = Bot.login("a|b", port)) {
            check("'|' 가 든 닉네임 → LOGIN_FAIL", bad.waitFor(Protocol.LOGIN_FAIL) != null, "");
        }

        System.out.println("\n[5] 동시성: 같은 닉네임 10명이 동시에 로그인 → 정확히 1명만 성공");
        List<Bot> racers = new ArrayList<>();
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        int[] ok = {0};
        for (int i = 0; i < 10; i++) {
            Bot r = new Bot("동시", port);
            racers.add(r);
            Thread t = new Thread(() -> {
                try {
                    go.await();
                    r.send(Protocol.make(Protocol.LOGIN, "동시"));
                    String first = r.in.readUTF();
                    if (Protocol.typeOf(first).equals(Protocol.LOGIN_OK)) {
                        synchronized (ok) {
                            ok[0]++;
                        }
                    }
                } catch (Exception ignored) {
                    // 거부된 쪽은 서버가 연결을 끊는다
                }
            });
            threads.add(t);
            t.start();
        }
        go.countDown();
        for (Thread t : threads) {
            t.join();
        }
        check("성공한 로그인 수 = 1", ok[0] == 1, ok[0] + "명 성공");
        for (Bot r : racers) {
            r.close();
        }

        System.out.println("\n[6] 동시성: 두 사람이 동시에 100개씩 보내도 받는 쪽 메시지가 섞이지 않음");
        a.waitFor("NONE");   // 앞 단계의 입퇴장 알림 비우기 (2초 대기)
        b2.waitFor("NONE");
        Thread s1 = new Thread(() -> spam(a, "A"));
        Thread s2 = new Thread(() -> spam(b2, "B"));
        s1.start();
        s2.start();
        s1.join();
        s2.join();
        int good = 0;
        int bad = 0;
        while (true) {
            String m = a.waitFor(Protocol.CHAT);
            if (m == null) {
                break;
            }
            if (m.matches("CHAT\\|(재웅\\|A|재우\\|B)-\\d+")) {
                good++;
            } else {
                bad++;
            }
        }
        check("재웅이 받은 채팅 200개 모두 온전함", good == 200 && bad == 0, "온전 " + good + " · 깨짐 " + bad);

        System.out.println("\n[7] 접속만 하고 로그인을 안 보내는 클라이언트가 있어도 다른 사람은 들어올 수 있음");
        // 14장 예제는 로그인 메시지를 접속 받는 스레드에서 읽어서, 이런 접속 하나가 서버 전체 접속을 막는다
        try (Bot silent = new Bot("무응답", port);
             Bot late = Bot.login("늦게온사람", port)) {
            String r = late.waitFor(Protocol.LOGIN_OK);
            check("무응답 접속이 있어도 다음 사람 로그인", r != null && silent.socket.isConnected(), String.valueOf(r));
        }

        a.close();
        b2.close();
        Thread.sleep(300);   // 앞 단계 접속들이 서버에서 정리될 시간

        roomScenarios(port);
        Thread.sleep(300);
        week12Scenarios(port);
        week13Scenarios(port);
        Thread.sleep(300);
        week14Scenarios(port);
        shutdownScenario(server, port);

        System.out.println("\n== 결과: 통과 " + passed + " · 실패 " + failed + " ==");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** 11주차 완료 기준 (채팅방) */
    private static void roomScenarios(int port) throws Exception {
        System.out.println("\n[8] 로그인하면 로비에 자동 입장: LOGIN_OK → ROOM_JOINED|로비 → MEMBERS → ROOM_LIST 순서");
        Bot watcher = Bot.login("관찰자", port);   // 로비에 머물며 방 목록 변화를 지켜보는 사람
        List<String> first = watcher.drain(500);
        check("첫 메시지 LOGIN_OK", first.size() > 0 && first.get(0).equals("LOGIN_OK|관찰자"), String.valueOf(first));
        check("두 번째 ROOM_JOINED|로비", first.size() > 1 && first.get(1).equals("ROOM_JOINED|로비"), "");
        check("세 번째 MEMBERS|로비|관찰자 (v0.3)", first.size() > 2 && first.get(2).equals("MEMBERS|로비|관찰자"), first.size() > 2 ? first.get(2) : "");
        check("네 번째 ROOM_LIST, 로비가 첫 칸", first.size() > 3 && first.get(3).startsWith("ROOM_LIST|로비:"), first.size() > 3 ? first.get(3) : "");

        System.out.println("\n[9] 방 2개 × 2명: 방 A 메시지가 방 B에 안 보임");
        Bot a1 = Bot.ready("가1", port);
        Bot a2 = Bot.ready("가2", port);
        Bot b1 = Bot.ready("나1", port);
        Bot b2 = Bot.ready("나2", port);
        a1.send(Protocol.make(Protocol.ROOM_CREATE, "방A"));
        check("가1 방A 만들고 입장", "ROOM_JOINED|방A".equals(a1.waitFor(Protocol.ROOM_JOINED)), "");
        b1.send(Protocol.make(Protocol.ROOM_CREATE, "방B"));
        check("나1 방B 만들고 입장", "ROOM_JOINED|방B".equals(b1.waitFor(Protocol.ROOM_JOINED)), "");
        a2.send(Protocol.make(Protocol.ROOM_JOIN, "방A"));
        check("가2 방A 입장", "ROOM_JOINED|방A".equals(a2.waitFor(Protocol.ROOM_JOINED)), "");
        String enterA = a1.waitFor(Protocol.ENTER);
        check("방A의 가1에게 가2 입장 알림", "ENTER|가2".equals(enterA), String.valueOf(enterA));
        b2.send(Protocol.make(Protocol.ROOM_JOIN, " 방B "));   // 앞뒤 공백은 서버가 지움
        check("나2 방B 입장 (이름 앞뒤 공백 무시)", "ROOM_JOINED|방B".equals(b2.waitFor(Protocol.ROOM_JOINED)), "");
        List<String> a1Rest = a1.drain(500);
        check("다른 방(방B) 입장 알림은 가1에게 안 감", !a1Rest.contains("ENTER|나2"), String.valueOf(a1Rest));
        a2.drain(300);
        b1.drain(300);
        b2.drain(300);

        a1.send(Protocol.make(Protocol.CHAT, "방A 비밀 이야기"));
        check("방A 가1(보낸 사람) 수신", "CHAT|가1|방A 비밀 이야기".equals(a1.waitFor(Protocol.CHAT)), "");
        check("방A 가2 수신", "CHAT|가1|방A 비밀 이야기".equals(a2.waitFor(Protocol.CHAT)), "");
        check("방B 나1은 못 받음", !b1.drain(500).toString().contains("CHAT|"), "");
        check("방B 나2는 못 받음", !b2.drain(300).toString().contains("CHAT|"), "");
        check("로비 관찰자도 못 받음", !watcher.drain(300).toString().contains("CHAT|"), "");
        b2.send(Protocol.make(Protocol.CHAT, "방B 이야기"));
        check("방B 나1 수신", "CHAT|나2|방B 이야기".equals(b1.waitFor(Protocol.CHAT)), "");
        check("방A 가1은 못 받음", !a1.drain(500).toString().contains("CHAT|"), "");

        System.out.println("\n[10] 방이 생기고 없어지면 모두의 방 목록이 바로 바뀜");
        // [9] 에서 drain 으로 관찰자가 받은 ROOM_LIST 까지 읽어 버렸으므로, 지금 목록을 직접 요청해서 받는다
        watcher.send(Protocol.ROOM_LIST);
        String list = watcher.lastRoomList();
        check("로비 관찰자 목록 = 로비 · 방A 2명 · 방B 2명 (만든 순서)",
                list != null && list.matches("ROOM_LIST\\|로비:\\d+\\|방A:2\\|방B:2"), String.valueOf(list));
        a1.send(Protocol.ROOM_LEAVE);
        check("가1 나가기 → 로비로", "ROOM_JOINED|로비".equals(a1.waitFor(Protocol.ROOM_JOINED)), "");
        check("방A에 남은 가2에게 퇴장 알림", "LEAVE|가1".equals(a2.waitFor(Protocol.LEAVE)), "");
        a2.send(Protocol.ROOM_LEAVE);
        a2.waitFor(Protocol.ROOM_JOINED);
        list = watcher.lastRoomList();
        check("방A가 비자 목록에서 빠짐", list != null && !list.contains("방A") && list.contains("방B:2"), String.valueOf(list));

        System.out.println("\n[11] 거부 응답 (방 이름 규칙 · 중복 · 없는 방 · 로비 나가기 · 채팅 길이)");
        Bot r = Bot.ready("거부확인", port);
        String[][] cases = {
                {Protocol.make(Protocol.ROOM_CREATE, "방B"), "ROOM_FAIL|이미 있는 방 이름입니다.", "이미 있는 방 이름"},
                {Protocol.make(Protocol.ROOM_CREATE, "로비"), "ROOM_FAIL|이미 있는 방 이름입니다.", "로비 이름으로 만들기"},
                {Protocol.make(Protocol.ROOM_CREATE, "a:b"), "ROOM_FAIL|방 이름은 1~20자, '|' ':' 없이 입력하세요.", "':' 가 든 이름"},
                {Protocol.make(Protocol.ROOM_CREATE, "a|b"), "ROOM_FAIL|방 이름은 1~20자, '|' ':' 없이 입력하세요.", "'|' 가 든 이름"},
                {Protocol.make(Protocol.ROOM_CREATE, "가".repeat(21)), "ROOM_FAIL|방 이름은 1~20자, '|' ':' 없이 입력하세요.", "21자 이름"},
                {Protocol.make(Protocol.ROOM_CREATE, "   "), "ROOM_FAIL|방 이름은 1~20자, '|' ':' 없이 입력하세요.", "공백뿐인 이름"},
                {Protocol.make(Protocol.ROOM_JOIN, "없는방"), "ROOM_FAIL|없는 방입니다.", "없는 방 입장"},
                {Protocol.make(Protocol.ROOM_JOIN, "로비"), "ROOM_FAIL|이미 들어와 있는 방입니다.", "지금 방 다시 입장"},
                {Protocol.ROOM_LEAVE, "ROOM_FAIL|로비에서는 나갈 수 없습니다.", "로비에서 나가기"},
        };
        for (String[] c : cases) {
            r.send(c[0]);
            String got = r.waitFor(Protocol.ROOM_FAIL);
            check(c[2] + " → 거부", c[1].equals(got), String.valueOf(got));
        }
        r.send(Protocol.make(Protocol.CHAT, "가".repeat(501)));
        String cf = r.waitFor(Protocol.CHAT_FAIL);
        check("501자 채팅 → CHAT_FAIL", "CHAT_FAIL|채팅은 500자까지 보낼 수 있습니다.".equals(cf), String.valueOf(cf));
        r.send(Protocol.make(Protocol.CHAT, "가".repeat(500)));
        String ok500 = r.waitFor(Protocol.CHAT);
        check("500자 채팅은 통과", ok500 != null && ok500.length() == "CHAT|거부확인|".length() + 500, "");
        r.send(Protocol.ROOM_LIST);
        String asked = r.waitFor(Protocol.ROOM_LIST);
        check("ROOM_LIST 요청 → 목록 응답", asked != null && asked.startsWith("ROOM_LIST|로비:"), String.valueOf(asked));

        System.out.println("\n[12] 동시성: 10명이 동시에 서로 다른 방을 만들어도 목록이 안 깨짐");
        List<Bot> makers = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            makers.add(Bot.ready("만든이" + i, port));
        }
        watcher.drain(300);
        runTogether(makers, (bot, i) -> bot.send(Protocol.make(Protocol.ROOM_CREATE, "동시방" + i)));
        list = watcher.lastRoomList();
        int found = 0;
        for (int i = 0; i < 10; i++) {
            if (list != null && list.contains("|동시방" + i + ":1")) {
                found++;
            }
        }
        check("관찰자가 마지막에 받은 목록에 10개 방이 모두 있음", found == 10, found + "개 · " + list);
        for (Bot m : makers) {
            m.close();   // 방 안에서 강제 종료 → 혼자 있던 방은 없어져야 함
        }
        list = watcher.lastRoomList();
        check("만든 사람들이 강제 종료하자 10개 방이 모두 빠짐", list != null && !list.contains("동시방"), String.valueOf(list));

        System.out.println("\n[13] 동시성: 10명이 동시에 같은 이름의 방을 만들면 정확히 1명만 성공");
        List<Bot> rivals = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            rivals.add(Bot.ready("경쟁" + i, port));
        }
        runTogether(rivals, (bot, i) -> bot.send(Protocol.make(Protocol.ROOM_CREATE, "한방")));
        int joined = 0;
        int refused = 0;
        for (Bot rv : rivals) {
            for (String m : rv.drain(500)) {
                if (m.equals("ROOM_JOINED|한방")) {
                    joined++;
                } else if (m.equals("ROOM_FAIL|이미 있는 방 이름입니다.")) {
                    refused++;
                }
            }
        }
        check("성공 1 · 거부 9", joined == 1 && refused == 9, "성공 " + joined + " · 거부 " + refused);
        for (Bot rv : rivals) {
            rv.close();
        }

        System.out.println("\n[14] 방 안에서 강제 종료 → 같은 방 사람에게만 퇴장 알림, 인원 갱신");
        watcher.drain(300);
        a1.drain(300);
        b2.close();   // 방B 의 나2 가 EXIT 없이 끊김
        check("방B 나1에게 퇴장 알림", "LEAVE|나2".equals(b1.waitFor(Protocol.LEAVE)), "");
        check("로비 사람(가1)에게는 퇴장 알림 안 감", !a1.drain(500).contains("LEAVE|나2"), "");
        list = watcher.lastRoomList();
        check("방B 인원 2 → 1", list != null && list.contains("|방B:1"), String.valueOf(list));
        b1.send(Protocol.EXIT);
        list = watcher.lastRoomList();
        check("마지막 사람이 EXIT → 방B 삭제", list != null && !list.contains("방B"), String.valueOf(list));

        System.out.println("\n[15] 10주차 남은 문제: 아주 긴 채팅을 보내도 아무도 연결이 끊기지 않음");
        a2.drain(300);
        r.drain(300);
        r.send(Protocol.make(Protocol.CHAT, "a".repeat(65_535 - "CHAT|".length())));   // 클라이언트가 보낼 수 있는 최대 길이
        check("보낸 사람에게 CHAT_FAIL", r.waitFor(Protocol.CHAT_FAIL) != null, "");
        r.send(Protocol.make(Protocol.CHAT, "아직 연결돼 있나요?"));
        check("보낸 사람 연결 유지", "CHAT|거부확인|아직 연결돼 있나요?".equals(r.waitFor(Protocol.CHAT)), "");
        check("같은 방(로비) 다른 사람 연결 유지", "CHAT|거부확인|아직 연결돼 있나요?".equals(a2.waitFor(Protocol.CHAT)), "");

        for (Bot bot : List.of(watcher, a1, a2, b1, r)) {
            bot.close();
        }
    }

    /** 12주차 완료 기준 (참여자 목록, 이모티콘, 투표 미리 만들기) */
    private static void week12Scenarios(int port) throws Exception {
        System.out.println("\n[16] 입장·이동·나가기·강제 종료 때 그 방 참여자 목록(MEMBERS) 전송");
        Bot p1 = Bot.ready("참1", port);
        Bot p2 = Bot.ready("참2", port);
        Bot p3 = Bot.ready("참3", port);
        // 로그인 때 받은 로비 MEMBERS 가 남아 있으면 아래 waitFor 가 그걸 먼저 읽으므로 비우고 시작한다
        p1.drain(300);
        p2.drain(300);
        p3.drain(300);
        p1.send(Protocol.make(Protocol.ROOM_CREATE, "회의실"));
        check("만든 사람에게 MEMBERS|회의실|참1", "MEMBERS|회의실|참1".equals(p1.waitFor(Protocol.MEMBERS)), "");
        p2.drain(300);
        p3.drain(300);
        p2.send(Protocol.make(Protocol.ROOM_JOIN, "회의실"));
        List<String> p2Got = p2.drain(500);
        int joinedAt = p2Got.indexOf("ROOM_JOINED|회의실");
        int membersAt = p2Got.indexOf("MEMBERS|회의실|참1|참2");
        check("들어간 사람은 ROOM_JOINED 다음에 새 방 참여자 목록", joinedAt >= 0 && membersAt > joinedAt, String.valueOf(p2Got));
        check("먼저 있던 사람도 같은 목록 받음", "MEMBERS|회의실|참1|참2".equals(p1.waitFor(Protocol.MEMBERS)), "");
        String lobbyMembers = p3.waitFor(Protocol.MEMBERS);
        check("로비에 남은 사람은 로비 목록 갱신 (참2 빠짐)",
                lobbyMembers != null && lobbyMembers.startsWith("MEMBERS|로비|") && !lobbyMembers.contains("참2"), String.valueOf(lobbyMembers));
        p3.send(Protocol.make(Protocol.ROOM_JOIN, "회의실"));
        p3.waitFor(Protocol.ROOM_JOINED);
        check("세 번째 입장 → 3명 목록", "MEMBERS|회의실|참1|참2|참3".equals(p1.waitFor(Protocol.MEMBERS)), "");
        p2.drain(300);
        p2.send(Protocol.ROOM_LEAVE);
        check("나간 사람 빼고 목록 갱신", "MEMBERS|회의실|참1|참3".equals(p1.waitFor(Protocol.MEMBERS)), "");
        p3.drain(300);
        p3.close();   // 방 안에서 강제 종료
        check("강제 종료해도 목록 갱신", "MEMBERS|회의실|참1".equals(p1.waitFor(Protocol.MEMBERS)), "");
        check("다른 방(로비)의 참2는 회의실 목록 안 받음", !p2.drain(500).toString().contains("MEMBERS|회의실"), "");

        System.out.println("\n[17] 이모티콘은 같은 방에만, 목록에 없는 이름은 거부");
        p2.send(Protocol.make(Protocol.ROOM_JOIN, "회의실"));
        p2.waitFor(Protocol.ROOM_JOINED);
        Bot other = Bot.ready("딴방", port);
        other.send(Protocol.make(Protocol.ROOM_CREATE, "딴방"));
        other.waitFor(Protocol.ROOM_JOINED);
        p1.drain(300);
        p2.drain(300);
        other.drain(300);
        p1.send(Protocol.make(Protocol.EMOJI, "smile"));
        check("보낸 사람도 받음", "EMOJI|참1|smile".equals(p1.waitFor(Protocol.EMOJI)), "");
        check("같은 방 참2 받음", "EMOJI|참1|smile".equals(p2.waitFor(Protocol.EMOJI)), "");
        check("다른 방은 못 받음", !other.drain(500).toString().contains("EMOJI"), "");
        p1.send(Protocol.make(Protocol.EMOJI, "nothing"));
        check("없는 이모티콘 → CHAT_FAIL", "CHAT_FAIL|없는 이모티콘입니다.".equals(p1.waitFor(Protocol.CHAT_FAIL)), "");
        p1.send(Protocol.EMOJI);
        check("이름 없이 EMOJI → CHAT_FAIL", "CHAT_FAIL|없는 이모티콘입니다.".equals(p1.waitFor(Protocol.CHAT_FAIL)), "");
        check("거부된 이모티콘은 같은 방에 안 감", !p2.drain(500).toString().contains("EMOJI"), "");

        System.out.println("\n[18] 투표: 만들기, 1인 1표, 집계 전송, 만든 사람만 종료");
        p1.send("VOTE_CREATE|점심 뭐 먹지?|짜장|짬뽕|볶음밥");
        String v = "VOTE|OPEN|참1|점심 뭐 먹지?|짜장:0|짬뽕:0|볶음밥:0";
        check("만든 사람에게 투표 상태", v.equals(p1.waitFor(Protocol.VOTE)), "");
        check("같은 방 참2에게 투표 상태", v.equals(p2.waitFor(Protocol.VOTE)), "");
        check("다른 방에는 안 감", !other.drain(500).toString().contains("VOTE"), "");
        p2.send(Protocol.make(Protocol.VOTE_CAST, "2"));
        v = "VOTE|OPEN|참1|점심 뭐 먹지?|짜장:0|짬뽕:1|볶음밥:0";
        check("참2 투표 → 방 모두에게 집계", v.equals(p1.waitFor(Protocol.VOTE)) && v.equals(p2.waitFor(Protocol.VOTE)), "");
        p2.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        check("두 번 투표 → 거부", "VOTE_FAIL|이미 투표했습니다.".equals(p2.waitFor(Protocol.VOTE_FAIL)), "");
        p2.send(Protocol.VOTE_END);
        check("만든 사람이 아닌 사람이 종료 → 거부", "VOTE_FAIL|투표를 만든 사람만 끝낼 수 있습니다.".equals(p2.waitFor(Protocol.VOTE_FAIL)), "");
        p1.send("VOTE_CREATE|또 만들기|a|b");
        check("진행 중에 새 투표 → 거부", "VOTE_FAIL|이미 진행 중인 투표가 있습니다.".equals(p1.waitFor(Protocol.VOTE_FAIL)), "");
        String[][] bad = {
                {"VOTE_CAST|0", "VOTE_FAIL|없는 선택지입니다.", "0번"},
                {"VOTE_CAST|4", "VOTE_FAIL|없는 선택지입니다.", "범위 밖 4번"},
                {"VOTE_CAST|하나", "VOTE_FAIL|없는 선택지입니다.", "숫자가 아님"},
                {"VOTE_CAST", "VOTE_FAIL|없는 선택지입니다.", "번호 없음"},
        };
        for (String[] c : bad) {
            p1.send(c[0]);
            String got = p1.waitFor(Protocol.VOTE_FAIL);
            check(c[2] + " → 거부", c[1].equals(got), String.valueOf(got));
        }
        p1.drain(300);
        p2.drain(300);
        p1.send(Protocol.VOTE_END);
        v = "VOTE|CLOSED|참1|점심 뭐 먹지?|짜장:0|짬뽕:1|볶음밥:0";
        check("만든 사람이 종료 → 방 모두에게 최종 결과", v.equals(p1.waitFor(Protocol.VOTE)) && v.equals(p2.waitFor(Protocol.VOTE)), "");
        p1.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        check("끝난 투표에 투표 → 거부", "VOTE_FAIL|진행 중인 투표가 없습니다.".equals(p1.waitFor(Protocol.VOTE_FAIL)), "");
        p1.send(Protocol.VOTE_END);
        check("끝난 투표 다시 종료 → 거부", "VOTE_FAIL|진행 중인 투표가 없습니다.".equals(p1.waitFor(Protocol.VOTE_FAIL)), "");
        p2.send("VOTE_CREATE|두 번째 투표|예|아니오");
        check("끝난 뒤에는 다른 사람이 새 투표 가능", "VOTE|OPEN|참2|두 번째 투표|예:0|아니오:0".equals(p1.waitFor(Protocol.VOTE)), "");

        System.out.println("\n[19] 투표 만들기 거부 (질문 · 선택지 개수 · 선택지 규칙 · 중복)");
        String[][] createBad = {
                {"VOTE_CREATE|질문|하나", "VOTE_FAIL|선택지는 2~5개로 입력하세요.", "선택지 1개"},
                {"VOTE_CREATE|질문|1|2|3|4|5|6", "VOTE_FAIL|선택지는 2~5개로 입력하세요.", "선택지 6개"},
                {"VOTE_CREATE|   |a|b", "VOTE_FAIL|질문은 1~50자로 입력하세요.", "공백뿐인 질문"},
                {"VOTE_CREATE|" + "가".repeat(51) + "|a|b", "VOTE_FAIL|질문은 1~50자로 입력하세요.", "51자 질문"},
                {"VOTE_CREATE", "VOTE_FAIL|질문은 1~50자로 입력하세요.", "질문 없음"},
                {"VOTE_CREATE|질문|a:b|c", "VOTE_FAIL|선택지는 1~20자, ':' 없이 입력하세요.", "':' 가 든 선택지"},
                {"VOTE_CREATE|질문|a||c", "VOTE_FAIL|선택지는 1~20자, ':' 없이 입력하세요.", "빈 선택지"},
                {"VOTE_CREATE|질문|" + "가".repeat(21) + "|b", "VOTE_FAIL|선택지는 1~20자, ':' 없이 입력하세요.", "21자 선택지"},
                {"VOTE_CREATE|질문|같음| 같음 ", "VOTE_FAIL|같은 선택지가 두 번 있습니다.", "같은 선택지 (공백 무시)"},
        };
        for (String[] c : createBad) {
            other.send(c[0]);
            String got = other.waitFor(Protocol.VOTE_FAIL);
            check(c[2] + " → 거부", c[1].equals(got), String.valueOf(got));
        }
        other.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        check("투표 없는 방에서 투표 → 거부", "VOTE_FAIL|진행 중인 투표가 없습니다.".equals(other.waitFor(Protocol.VOTE_FAIL)), "");

        System.out.println("\n[20] 방마다 투표가 따로: 회의실 투표 중에도 딴방은 자기 투표 가능");
        other.send("VOTE_CREATE|딴방 투표|O|X");
        check("딴방 투표 시작", "VOTE|OPEN|딴방|딴방 투표|O:0|X:0".equals(other.waitFor(Protocol.VOTE)), "");
        other.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        check("딴방 투표 집계", "VOTE|OPEN|딴방|딴방 투표|O:1|X:0".equals(other.waitFor(Protocol.VOTE)), "");
        p1.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        String mine = p1.waitFor(Protocol.VOTE);
        check("회의실 투표는 회의실 것만 바뀜", "VOTE|OPEN|참2|두 번째 투표|예:1|아니오:0".equals(mine), String.valueOf(mine));
        check("딴방은 회의실 집계를 못 받음", !other.drain(500).toString().contains("두 번째 투표"), "");

        System.out.println("\n[21] 동시성: 10명이 동시에 투표해도 집계가 정확히 10표, 모두가 같은 최종 집계를 받음");
        List<Bot> voters = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Bot bot = Bot.ready("투표" + i, port);
            bot.send(Protocol.make(Protocol.ROOM_JOIN, "딴방"));
            bot.waitFor(Protocol.ROOM_JOINED);
            voters.add(bot);
        }
        other.drain(500);
        for (Bot bot : voters) {
            bot.drain(200);
        }
        runTogether(voters, (bot, i) -> bot.send(Protocol.make(Protocol.VOTE_CAST, i % 2 == 0 ? "1" : "2")));
        String last = lastOf(other.drain(800), Protocol.VOTE);
        String expect = "VOTE|OPEN|딴방|딴방 투표|O:6|X:5";   // 딴방 1표 + 짝수 5명 O, 홀수 5명 X
        check("만든 사람이 마지막에 받은 집계 = O:6 X:5", expect.equals(last), String.valueOf(last));
        int same = 0;
        for (Bot bot : voters) {
            if (expect.equals(lastOf(bot.drain(300), Protocol.VOTE))) {
                same++;
            }
        }
        check("10명 모두 마지막 집계가 같음", same == 10, same + "명");
        runTogether(voters, (bot, i) -> bot.send(Protocol.make(Protocol.VOTE_CAST, "1")));
        int refused = 0;
        for (Bot bot : voters) {
            if ("VOTE_FAIL|이미 투표했습니다.".equals(bot.waitFor(Protocol.VOTE_FAIL))) {
                refused++;
            }
        }
        check("10명이 동시에 다시 투표 → 10명 모두 거부", refused == 10, refused + "명");
        check("다시 투표한 뒤에도 집계 그대로", !other.drain(500).toString().contains("VOTE|"), "");

        for (Bot bot : voters) {
            bot.close();
        }
        for (Bot bot : List.of(p1, p2, other)) {
            bot.close();
        }
    }

    private static void week13Scenarios(int port) throws Exception {
        System.out.println("\n[22] 투표 중에 늦게 들어온 사람은 들어오자마자 지금 투표 상태를 받음");
        Bot host = Bot.ready("방장", port);
        Bot early = Bot.ready("먼저", port);
        Bot late = Bot.ready("늦게", port);
        host.send(Protocol.make(Protocol.ROOM_CREATE, "투표방"));
        host.waitFor(Protocol.ROOM_JOINED);
        early.send(Protocol.make(Protocol.ROOM_JOIN, "투표방"));
        early.waitFor(Protocol.ROOM_JOINED);
        host.send("VOTE_CREATE|회식 장소|고기|회|치킨");
        host.waitFor(Protocol.VOTE);
        early.waitFor(Protocol.VOTE);
        early.send(Protocol.make(Protocol.VOTE_CAST, "3"));
        List<String> earlyGot = early.drain(500);
        String v = "VOTE|OPEN|방장|회식 장소|고기:0|회:0|치킨:1";
        int stateAt = earlyGot.indexOf(v);
        int votedAt = earlyGot.indexOf("VOTED|3");
        check("투표한 사람은 집계 다음에 VOTED|3 받음", stateAt >= 0 && votedAt > stateAt, String.valueOf(earlyGot));
        check("다른 사람은 VOTED 안 받음", !host.drain(500).toString().contains("VOTED"), "");
        late.drain(300);
        late.send(Protocol.make(Protocol.ROOM_JOIN, "투표방"));
        List<String> lateGot = late.drain(500);
        int membersAt = lateGot.indexOf("MEMBERS|투표방|방장|먼저|늦게");
        int lateStateAt = lateGot.indexOf(v);
        check("늦게 들어온 사람: MEMBERS 다음에 지금 투표 상태", membersAt >= 0 && lateStateAt > membersAt, String.valueOf(lateGot));
        check("투표 안 한 사람에게는 VOTED 없음", !lateGot.toString().contains("VOTED"), "");
        check("먼저 있던 사람은 투표 상태를 다시 받지 않음", !host.drain(500).toString().contains("VOTE|"), "");
        late.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        v = "VOTE|OPEN|방장|회식 장소|고기:1|회:0|치킨:1";
        check("늦게 들어온 사람도 투표 가능", v.equals(host.waitFor(Protocol.VOTE)), "");

        System.out.println("\n[23] 투표하고 방을 나가도 표는 남고, 다시 들어오면 VOTED 로 내 선택을 알려 줌");
        early.drain(300);
        early.send(Protocol.ROOM_LEAVE);
        early.waitFor(Protocol.ROOM_JOINED);
        List<String> hostGot = host.drain(500);
        check("남은 사람은 새 참여자 목록만 받고 집계는 안 바뀜",
                hostGot.contains("MEMBERS|투표방|방장|늦게") && !hostGot.toString().contains("VOTE|"), String.valueOf(hostGot));
        late.drain(300);
        early.drain(300);
        early.send(Protocol.make(Protocol.ROOM_JOIN, "투표방"));
        List<String> backGot = early.drain(500);
        int backStateAt = backGot.indexOf(v);
        int backVotedAt = backGot.indexOf("VOTED|3");
        check("다시 들어오면 같은 집계 + VOTED|3", backStateAt >= 0 && backVotedAt > backStateAt, String.valueOf(backGot));
        early.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        check("다시 들어와도 두 번 투표는 거부", "VOTE_FAIL|이미 투표했습니다.".equals(early.waitFor(Protocol.VOTE_FAIL)), "");
        check("거부된 뒤 집계 그대로", !host.drain(500).toString().contains("VOTE|"), "");

        System.out.println("\n[24] 끝난 투표가 있는 방에 들어오면 최종 결과(CLOSED)를 받음");
        host.send(Protocol.VOTE_END);
        host.waitFor(Protocol.VOTE);
        Bot after = Bot.ready("나중", port);
        after.drain(300);
        after.send(Protocol.make(Protocol.ROOM_JOIN, "투표방"));
        String closed = after.waitFor(Protocol.VOTE);
        check("들어오자마자 CLOSED 결과", "VOTE|CLOSED|방장|회식 장소|고기:1|회:0|치킨:1".equals(closed), String.valueOf(closed));
        Bot empty = Bot.ready("빈방", port);
        empty.send(Protocol.make(Protocol.ROOM_CREATE, "투표없는방"));
        List<String> emptyGot = empty.drain(500);
        check("투표 없는 방에 들어가면 VOTE 없음", emptyGot.contains("ROOM_JOINED|투표없는방") && !emptyGot.toString().contains("VOTE|"), String.valueOf(emptyGot));

        System.out.println("\n[25] 동시성: 10명이 투표하는 도중에 10명이 동시에 들어와도 모두 같은 최종 집계를 봄");
        host.send("VOTE_CREATE|동시 투표|A|B");
        host.waitFor(Protocol.VOTE);
        List<Bot> voters = new ArrayList<>();
        List<Bot> joiners = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Bot bot = Bot.ready("동투" + i, port);
            bot.send(Protocol.make(Protocol.ROOM_JOIN, "투표방"));
            bot.waitFor(Protocol.ROOM_JOINED);
            voters.add(bot);
        }
        for (int i = 0; i < 10; i++) {
            joiners.add(Bot.ready("동입" + i, port));
        }
        for (Bot bot : voters) {
            bot.drain(200);
        }
        for (Bot bot : joiners) {
            bot.drain(200);
        }
        host.drain(300);
        List<Bot> all = new ArrayList<>();
        all.addAll(voters);
        all.addAll(joiners);
        // 앞 10명은 투표, 뒤 10명은 입장을 같은 순간에 시작한다
        runTogether(all, (bot, i) -> bot.send(i < 10
                ? Protocol.make(Protocol.VOTE_CAST, i % 2 == 0 ? "1" : "2")
                : Protocol.make(Protocol.ROOM_JOIN, "투표방")));
        String expect = "VOTE|OPEN|방장|동시 투표|A:5|B:5";
        check("만든 사람이 마지막에 받은 집계 = A:5 B:5", expect.equals(lastOf(host.drain(1000), Protocol.VOTE)), "");
        int same = 0;
        int noVoted = 0;
        // 들어온 사람마다 받은 VOTE 개수. 1이면 투표가 다 끝난 뒤에 들어온 것이고, 2 이상이면 투표 도중에 들어와 이후 집계를 더 받은 것
        String voteCounts = "";
        for (Bot bot : joiners) {
            List<String> got = bot.drain(300);
            int n = 0;
            for (String m : got) {
                if (Protocol.typeOf(m).equals(Protocol.VOTE)) {
                    n++;
                }
            }
            voteCounts = voteCounts + n + " ";
            if (expect.equals(lastOf(got, Protocol.VOTE))) {
                same++;
            }
            if (!got.toString().contains("VOTED")) {
                noVoted++;
            }
        }
        check("동시에 들어온 10명 모두 마지막 집계가 같음", same == 10, same + "명, 받은 VOTE 개수: " + voteCounts.trim());
        check("들어오기만 한 10명은 VOTED 를 받지 않음", noVoted == 10, noVoted + "명");
        int votedOk = 0;
        for (int i = 0; i < voters.size(); i++) {
            List<String> got = voters.get(i).drain(300);
            if (got.contains("VOTED|" + (i % 2 == 0 ? "1" : "2")) && expect.equals(lastOf(got, Protocol.VOTE))) {
                votedOk++;
            }
        }
        check("투표한 10명은 자기 번호의 VOTED 와 같은 최종 집계", votedOk == 10, votedOk + "명");

        System.out.println("\n[26] 로비에 투표가 있으면 로그인하자마자 로비 투표 상태를 받음");
        Bot lobbyHost = Bot.ready("로비장", port);
        lobbyHost.send("VOTE_CREATE|로비 투표|네|아니오");
        lobbyHost.waitFor(Protocol.VOTE);
        Bot newcomer = Bot.login("신입", port);
        List<String> loginGot = newcomer.drain(500);
        int okAt = loginGot.indexOf("LOGIN_OK|신입");
        int lobbyVoteAt = loginGot.indexOf("VOTE|OPEN|로비장|로비 투표|네:0|아니오:0");
        int listAt = -1;
        for (int i = 0; i < loginGot.size(); i++) {
            if (Protocol.typeOf(loginGot.get(i)).equals(Protocol.ROOM_LIST)) {
                listAt = i;
                break;
            }
        }
        check("LOGIN_OK 다음, ROOM_LIST 앞에 로비 투표 상태", okAt == 0 && lobbyVoteAt > okAt && listAt > lobbyVoteAt, String.valueOf(loginGot));
        lobbyHost.send(Protocol.VOTE_END);   // 뒤에 다른 테스트가 붙어도 로비에 진행 중 투표가 남지 않게

        for (Bot bot : all) {
            bot.close();
        }
        for (Bot bot : List.of(host, early, late, after, empty, lobbyHost, newcomer)) {
            bot.close();
        }
    }

    /** 14주차 완료 기준 (예외 처리, 동기화 다시 점검) */
    private static void week14Scenarios(int port) throws Exception {
        System.out.println("\n[27] 투표를 만든 사람이 방을 나가면 지금까지의 표로 투표가 끝남");
        Bot maker = Bot.ready("만듦", port);
        Bot stay1 = Bot.ready("남음1", port);
        Bot stay2 = Bot.ready("남음2", port);
        maker.send(Protocol.make(Protocol.ROOM_CREATE, "퇴장방"));
        maker.waitFor(Protocol.ROOM_JOINED);
        stay1.send(Protocol.make(Protocol.ROOM_JOIN, "퇴장방"));
        stay1.waitFor(Protocol.ROOM_JOINED);
        stay2.send(Protocol.make(Protocol.ROOM_JOIN, "퇴장방"));
        stay2.waitFor(Protocol.ROOM_JOINED);
        maker.send("VOTE_CREATE|영화|액션|코미디");
        maker.waitFor(Protocol.VOTE);
        stay1.send(Protocol.make(Protocol.VOTE_CAST, "2"));
        stay1.waitFor(Protocol.VOTED);
        stay2.drain(300);
        stay2.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        stay2.waitFor(Protocol.VOTED);
        stay1.drain(300);
        stay2.send(Protocol.ROOM_LEAVE);   // 만든 사람이 아닌 사람이 나가면 투표는 그대로
        stay2.waitFor(Protocol.ROOM_JOINED);
        List<String> notMaker = stay1.drain(500);
        check("만든 사람이 아닌 사람이 나가면 투표는 계속", !notMaker.toString().contains("VOTE|"), String.valueOf(notMaker));
        maker.drain(300);
        maker.send(Protocol.ROOM_LEAVE);
        List<String> got = stay1.drain(500);
        String closed = "VOTE|CLOSED|만듦|영화|액션:1|코미디:1";
        int leaveAt = got.indexOf("LEAVE|만듦");
        int membersAt = got.indexOf("MEMBERS|퇴장방|남음1");
        int infoAt = got.indexOf("INFO|투표를 만든 만듦님이 나가서 투표가 끝났습니다.");
        int closedAt = got.indexOf(closed);
        check("남은 사람: LEAVE, MEMBERS 다음에 안내와 최종 결과(CLOSED)",
                leaveAt >= 0 && membersAt > leaveAt && infoAt > membersAt && closedAt > infoAt, String.valueOf(got));
        stay1.send(Protocol.make(Protocol.VOTE_CAST, "1"));
        check("끝난 투표에 투표 → 거부", "VOTE_FAIL|진행 중인 투표가 없습니다.".equals(stay1.waitFor(Protocol.VOTE_FAIL)), "");
        maker.drain(300);
        maker.send(Protocol.make(Protocol.ROOM_JOIN, "퇴장방"));
        check("만든 사람이 다시 들어와도 CLOSED", closed.equals(maker.waitFor(Protocol.VOTE)), "");
        stay1.drain(300);
        stay1.send("VOTE_CREATE|다음 투표|예|아니오");
        check("남은 사람이 새 투표를 만들 수 있음", "VOTE|OPEN|남음1|다음 투표|예:0|아니오:0".equals(maker.waitFor(Protocol.VOTE)), "");

        System.out.println("\n[28] 만든 사람이 강제 종료(소켓만 닫음)해도 같은 처리");
        maker.drain(300);
        stay1.drain(300);
        stay1.close();
        got = maker.drain(800);
        check("남은 사람에게 안내와 CLOSED",
                got.contains("INFO|투표를 만든 남음1님이 나가서 투표가 끝났습니다.") && got.contains("VOTE|CLOSED|남음1|다음 투표|예:0|아니오:0"), String.valueOf(got));

        System.out.println("\n[29] 투표 있는 방이 비면 방과 투표가 같이 없어지고, 같은 이름으로 다시 만들면 새 방");
        maker.send(Protocol.ROOM_LEAVE);
        String list = maker.lastRoomList();
        check("빈 방이 목록에서 빠짐", list != null && !list.contains("퇴장방"), String.valueOf(list));
        maker.send(Protocol.make(Protocol.ROOM_CREATE, "퇴장방"));
        List<String> again = maker.drain(500);
        check("다시 만든 방에는 옛 투표가 없음", again.contains("ROOM_JOINED|퇴장방") && !again.toString().contains("VOTE|"), String.valueOf(again));

        System.out.println("\n[30] 동시성: 만든 사람이 나가는 순간 10명이 동시에 투표해도 모두 같은 최종 결과");
        List<Bot> crowd = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Bot bot = Bot.ready("막판" + i, port);
            bot.send(Protocol.make(Protocol.ROOM_JOIN, "퇴장방"));
            bot.waitFor(Protocol.ROOM_JOINED);
            crowd.add(bot);
        }
        maker.send("VOTE_CREATE|막판 투표|A|B");
        for (Bot bot : crowd) {
            bot.drain(200);
        }
        maker.drain(200);
        List<Bot> racers = new ArrayList<>(crowd);
        racers.add(maker);
        runTogether(racers, (bot, i) -> bot.send(i < 10 ? Protocol.make(Protocol.VOTE_CAST, i % 2 == 0 ? "1" : "2") : Protocol.ROOM_LEAVE));
        String finalState = null;
        int sameFinal = 0;
        int accepted = 0;
        boolean afterClose = false;
        for (Bot bot : crowd) {
            List<String> mine = bot.drain(500);
            String last = lastOf(mine, Protocol.VOTE);
            if (finalState == null) {
                finalState = last;
            }
            if (last != null && last.equals(finalState)) {
                sameFinal++;
            }
            if (mine.toString().contains("VOTED|")) {
                accepted++;
            }
            // CLOSED 다음에 다시 OPEN 이 오면 끝난 투표가 바뀐 것
            boolean seenClosed = false;
            for (String m : mine) {
                if (m.startsWith("VOTE|CLOSED|")) {
                    seenClosed = true;
                } else if (seenClosed && m.startsWith("VOTE|OPEN|")) {
                    afterClose = true;
                }
            }
        }
        int total = 0;
        if (finalState != null) {
            String[] f = Protocol.parse(finalState, 0);
            for (int i = 4; i < f.length; i++) {
                total += Integer.parseInt(f[i].substring(f[i].lastIndexOf(':') + 1));
            }
        }
        check("10명 모두 마지막으로 받은 것이 같은 CLOSED 결과", sameFinal == 10 && finalState != null && finalState.startsWith("VOTE|CLOSED|"),
                sameFinal + "명, " + finalState);
        check("결과의 표 수 합 = 투표가 받아들여진 사람 수", total == accepted, "합 " + total + ", 받아들여짐 " + accepted);
        check("끝난 뒤에 OPEN 이 다시 오지 않음", !afterClose, "");

        System.out.println("\n[31] 동시성: 메시지를 읽지 않는 클라이언트가 있어도 다른 방은 멈추지 않고, 그 클라이언트만 끊김");
        Socket slow = new Socket("localhost", port);
        DataOutputStream slowOut = new DataOutputStream(slow.getOutputStream());
        slowOut.writeUTF(Protocol.make(Protocol.LOGIN, "안읽음"));
        slowOut.writeUTF(Protocol.make(Protocol.ROOM_CREATE, "수다방"));
        Bot talker = Bot.ready("수다쟁이", port);
        Thread.sleep(300);
        talker.send(Protocol.make(Protocol.ROOM_JOIN, "수다방"));
        talker.waitFor(Protocol.ROOM_JOINED);
        Bot other = Bot.ready("다른방", port);
        other.send(Protocol.make(Protocol.ROOM_CREATE, "조용한방"));
        other.waitFor(Protocol.ROOM_JOINED);
        other.drain(300);
        List<String> talkerGot = new ArrayList<>();
        Thread talkerReader = new Thread(() -> {
            try {
                while (true) {
                    String m = talker.in.readUTF();
                    synchronized (talkerGot) {
                        if (!m.startsWith("CHAT|")) {
                            talkerGot.add(m);
                        }
                    }
                }
            } catch (IOException e) {
                // 테스트 끝에 소켓을 닫으면 끝남
            }
        });
        talker.socket.setSoTimeout(0);
        talkerReader.start();
        String longText = "가".repeat(500);
        Thread spammer = new Thread(() -> {
            try {
                for (int i = 0; i < 3000; i++) {
                    talker.send(Protocol.make(Protocol.CHAT, longText));
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        spammer.start();
        int fast = 0;
        long worst = 0;
        for (int i = 0; i < 5; i++) {
            Thread.sleep(300);
            long t0 = System.currentTimeMillis();
            other.send(Protocol.make(Protocol.CHAT, "핑" + i));
            String echo = other.waitFor(Protocol.CHAT);
            long ms = System.currentTimeMillis() - t0;
            worst = Math.max(worst, ms);
            if (("CHAT|다른방|핑" + i).equals(echo)) {
                fast++;
            }
        }
        spammer.join();
        check("수다 3000개가 오가는 중에도 다른 방 채팅 5번 모두 2초 안에 돌아옴", fast == 5, fast + "번, 가장 느린 왕복 " + worst + "ms");
        Thread.sleep(1000);
        boolean slowLeft;
        synchronized (talkerGot) {
            slowLeft = talkerGot.contains("LEAVE|안읽음");
        }
        check("읽지 않던 클라이언트는 끊기고 같은 방에 LEAVE", slowLeft, "");
        slow.close();
        talker.close();
        talkerReader.join();

        for (Bot bot : crowd) {
            bot.close();
        }
        for (Bot bot : List.of(maker, stay2, other)) {
            bot.close();
        }
    }

    /** [32] 서버 종료: 접속자 모두 안내를 받고 연결이 끊기며, 그 뒤에는 새로 접속할 수 없음 */
    private static void shutdownScenario(ChatServer server, int port) throws Exception {
        System.out.println("\n[32] 서버 종료: 접속자에게 안내 후 연결 끊김, 이후 접속 불가");
        Thread.sleep(300);
        Bot u1 = Bot.ready("끝1", port);
        Bot u2 = Bot.ready("끝2", port);
        u2.send(Protocol.make(Protocol.ROOM_CREATE, "마지막방"));
        u2.waitFor(Protocol.ROOM_JOINED);
        u1.drain(300);
        u2.drain(300);
        Thread stopper = new Thread(() -> {
            try {
                server.stop();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        stopper.start();
        int notified = 0;
        int disconnected = 0;
        for (Bot bot : List.of(u1, u2)) {
            List<String> got = new ArrayList<>();
            try {
                while (true) {
                    got.add(bot.in.readUTF());
                }
            } catch (java.io.EOFException e) {
                disconnected++;
            } catch (IOException e) {
                // 2초 안에 안 끊기면 SocketTimeoutException
            }
            if (got.contains("INFO|서버가 종료되어 연결이 끊어집니다.")) {
                notified++;
            }
        }
        stopper.join();
        check("방에 있는 사람, 로비에 있는 사람 모두 종료 안내를 받음", notified == 2, notified + "명");
        check("안내 뒤 서버가 연결을 닫음 (EOF)", disconnected == 2, disconnected + "명");
        boolean refused = false;
        try (Socket s = new Socket("localhost", port)) {
            refused = false;
        } catch (IOException e) {
            refused = true;
        }
        check("종료 뒤 새 접속은 거부됨", refused, "");
        u1.close();
        u2.close();
    }

    /** 받은 메시지 중 type 종류의 마지막 것 (없으면 null) */
    private static String lastOf(List<String> got, String type) {
        String last = null;
        for (String m : got) {
            if (Protocol.typeOf(m).equals(type)) {
                last = m;
            }
        }
        return last;
    }

    interface BotAction {
        void run(Bot bot, int index) throws IOException;
    }

    /** 봇마다 스레드를 하나씩 만들어 출발 신호(CountDownLatch)에 맞춰 동시에 action 을 실행한다. */
    private static void runTogether(List<Bot> bots, BotAction action) throws InterruptedException {
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < bots.size(); i++) {
            Bot bot = bots.get(i);
            int index = i;
            Thread t = new Thread(() -> {
                try {
                    go.await();
                    action.run(bot, index);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            threads.add(t);
            t.start();
        }
        go.countDown();
        for (Thread t : threads) {
            t.join();
        }
    }

    private static void spam(Bot bot, String tag) {
        try {
            for (int i = 0; i < 100; i++) {
                bot.send(Protocol.make(Protocol.CHAT, tag + "-" + i));
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
