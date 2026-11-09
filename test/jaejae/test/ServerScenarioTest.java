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
 * 10주차 완료 기준을 자동으로 돌려 보는 시나리오 테스트 (JUnit 없이 main 으로 실행).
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
        server.stop();
        System.out.println("\n== 결과: 통과 " + passed + " · 실패 " + failed + " ==");
        System.exit(failed == 0 ? 0 : 1);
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
