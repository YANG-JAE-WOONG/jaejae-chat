package jaejae.test;

import java.io.*;
import java.net.*;
import jaejae.server.ChatServer;

/**
 * 실험(10주차 남은 문제): 클라이언트 쪽 writeUTF 한도는 안 넘지만, 서버가 이름을 붙여 다시 보내면 넘는 길이를 보낸다.
 * 실행: java jaejae.test.LongMessageExperiment
 * 10주차 결과: 서버 전송 실패 → 받는 사람 모두 연결 끊김 (logs/week10_long_message.log)
 * 11주차 결과: 500자 제한으로 보낸 사람에게만 CHAT_FAIL, 아무도 끊기지 않음 (logs/week11_long_message.log)
 */
public class LongMessageExperiment {
    static Socket login(int port, String name) throws IOException {
        Socket s = new Socket("localhost", port);
        s.setSoTimeout(3000);
        new DataOutputStream(s.getOutputStream()).writeUTF("LOGIN|" + name);
        DataInputStream in = new DataInputStream(s.getInputStream());
        System.out.println("  " + name + " ← " + in.readUTF());
        return s;
    }
    static void drain(String name, Socket s) {
        try {
            DataInputStream in = new DataInputStream(s.getInputStream());
            while (true) {
                String m = in.readUTF();
                System.out.println("  " + name + " ← " + (m.length() > 40 ? m.substring(0, 40) + "…(" + m.length() + "자)" : m));
            }
        } catch (SocketTimeoutException e) {
            System.out.println("  " + name + ": 더 받은 메시지 없음 (연결은 살아 있음)");
        } catch (IOException e) {
            System.out.println("  " + name + ": 연결 끊김 (" + e.getClass().getSimpleName() + ")");
        }
    }
    public static void main(String[] a) throws Exception {
        ChatServer server = new ChatServer(0);
        int port = server.start();
        Socket jw = login(port, "재웅");
        Socket ju = login(port, "재우");
        String body = "a".repeat(65535 - "CHAT|".length());   // 클라이언트가 보내는 CHAT|본문 = 정확히 65,535바이트
        System.out.println("보내는 메시지: CHAT|본문 = " + ("CHAT|" + body).length() + "바이트 (한도 안)");
        System.out.println("서버가 보낼 메시지: CHAT|재웅|본문 = " + ("CHAT|재웅|" + body).getBytes("UTF-8").length + "바이트 (한도 65,535)");
        new DataOutputStream(jw.getOutputStream()).writeUTF("CHAT|" + body);
        Thread.sleep(500);
        drain("재우", ju);
        drain("재웅", jw);
        server.stop();
        System.exit(0);
    }
}
