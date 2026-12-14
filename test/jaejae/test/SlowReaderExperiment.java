package jaejae.test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;

import jaejae.common.Protocol;
import jaejae.server.ChatServer;

/**
 * 실험: 로그인만 하고 메시지를 전혀 읽지 않는 클라이언트가 있을 때 다른 방 사람도 멈추는지.
 *
 * 느림(로비, 안 읽음) / 수다(로비, 500자 채팅을 계속 보냄) / 딴방(다른 방에서 1초마다 채팅 왕복 시간 측정).
 * 느림의 소켓 버퍼가 차서 서버의 writeUTF 가 막히면, 그 전송이 락 안에서 일어나는 한 딴방의 왕복도 멈춘다.
 *
 * 실행: java jaejae.test.SlowReaderExperiment [수다 메시지 수]   (기본 3000)
 */
public class SlowReaderExperiment {

    public static void main(String[] args) throws Exception {
        int count = args.length > 0 ? Integer.parseInt(args[0]) : 3000;
        ChatServer server = new ChatServer(0);
        int port = server.start();

        Socket slow = new Socket("localhost", port);
        new DataOutputStream(slow.getOutputStream()).writeUTF(Protocol.make(Protocol.LOGIN, "느림"));

        Socket other = new Socket("localhost", port);
        DataInputStream otherIn = new DataInputStream(other.getInputStream());
        DataOutputStream otherOut = new DataOutputStream(other.getOutputStream());
        otherOut.writeUTF(Protocol.make(Protocol.LOGIN, "딴방"));
        otherOut.writeUTF(Protocol.make(Protocol.ROOM_CREATE, "딴방"));
        waitFor(otherIn, "ROOM_JOINED|딴방", 3000);

        Socket talker = new Socket("localhost", port);
        DataInputStream talkerIn = new DataInputStream(talker.getInputStream());
        DataOutputStream talkerOut = new DataOutputStream(talker.getOutputStream());
        talkerOut.writeUTF(Protocol.make(Protocol.LOGIN, "수다"));

        // 수다는 자기 메시지를 계속 읽어서 자기 쪽은 막히지 않게 한다
        Thread talkerReader = new Thread(() -> {
            try {
                while (true) {
                    talkerIn.readUTF();
                }
            } catch (IOException e) {
                // 끝
            }
        });
        talkerReader.setDaemon(true);
        talkerReader.start();

        String text = "가".repeat(500);
        Thread spammer = new Thread(() -> {
            try {
                for (int i = 0; i < count; i++) {
                    talkerOut.writeUTF(Protocol.make(Protocol.CHAT, text));
                }
            } catch (IOException e) {
                System.out.println("수다 전송 중단: " + e.getMessage());
            }
        });
        spammer.setDaemon(true);
        long start = System.currentTimeMillis();
        spammer.start();

        System.out.println("수다 " + count + "개(각 500자) 전송 시작, 딴방에서 1초마다 왕복 측정");
        int stalls = 0;
        for (int i = 1; i <= 10; i++) {
            Thread.sleep(1000);
            long t0 = System.currentTimeMillis();
            otherOut.writeUTF(Protocol.make(Protocol.CHAT, "핑" + i));
            boolean ok = waitFor(otherIn, "CHAT|딴방|핑" + i, 5000);
            long ms = System.currentTimeMillis() - t0;
            if (!ok) {
                stalls++;
            }
            System.out.println("  " + i + "초: 딴방 왕복 " + (ok ? ms + "ms" : "5초 안에 응답 없음 (멈춤)")
                    + ", 수다 전송 " + (spammer.isAlive() ? "진행 중" : "끝남"));
        }
        System.out.println("멈춤 " + stalls + "/10회");

        System.out.println("느림 소켓을 닫는다");
        slow.close();
        long t0 = System.currentTimeMillis();
        otherOut.writeUTF(Protocol.make(Protocol.CHAT, "닫은 뒤"));
        boolean ok = waitFor(otherIn, "CHAT|딴방|닫은 뒤", 10000);
        System.out.println("느림을 닫은 뒤 딴방 왕복: " + (ok ? (System.currentTimeMillis() - t0) + "ms" : "10초 안에 응답 없음"));
        System.out.println("총 경과 " + (System.currentTimeMillis() - start) + "ms");

        talker.close();
        other.close();
        server.stop();
        System.exit(0);
    }

    /** expect 와 같은 메시지가 올 때까지 읽는다. ms 안에 안 오면 false. */
    private static boolean waitFor(DataInputStream in, String expect, int ms) throws IOException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            try {
                if (in.available() == 0) {
                    Thread.sleep(5);
                    continue;
                }
                if (in.readUTF().equals(expect)) {
                    return true;
                }
            } catch (InterruptedException e) {
                return false;
            }
        }
        return false;
    }
}
