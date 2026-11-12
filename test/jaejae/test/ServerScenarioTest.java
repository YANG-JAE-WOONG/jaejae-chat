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
 * [1]~[7] 10주차(로그인·채팅·퇴장), [8]~[14] 11주차(채팅방, docs/PROTOCOL.md v0.2).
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

        server.stop();
        System.out.println("\n== 결과: 통과 " + passed + " · 실패 " + failed + " ==");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** 11주차 완료 기준 (채팅방) */
    private static void roomScenarios(int port) throws Exception {
        System.out.println("\n[8] 로그인하면 로비에 자동 입장: LOGIN_OK → ROOM_JOINED|로비 → ROOM_LIST 순서");
        Bot watcher = Bot.login("관찰자", port);   // 로비에 머물며 방 목록 변화를 지켜보는 사람
        List<String> first = watcher.drain(500);
        check("첫 메시지 LOGIN_OK", first.size() > 0 && first.get(0).equals("LOGIN_OK|관찰자"), String.valueOf(first));
        check("두 번째 ROOM_JOINED|로비", first.size() > 1 && first.get(1).equals("ROOM_JOINED|로비"), "");
        check("세 번째 ROOM_LIST, 로비가 첫 칸", first.size() > 2 && first.get(2).startsWith("ROOM_LIST|로비:"), first.size() > 2 ? first.get(2) : "");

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
