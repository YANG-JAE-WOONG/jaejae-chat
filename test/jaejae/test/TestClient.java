package jaejae.test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Scanner;

import jaejae.common.Protocol;

/**
 * 서버 확인용 콘솔 클라이언트 (화면 없음). 클라이언트 화면이 없어도 서버를 직접 시험해 볼 수 있다.
 *
 * 실행: java jaejae.test.TestClient 닉네임 [호스트] [포트]
 * 입력한 줄은 CHAT|입력 으로 보내고, /exit 은 EXIT, /raw 메시지 는 그대로 보낸다(형식 시험용).
 * 받은 메시지는 원문 그대로 찍는다.
 */
public class TestClient {

    public static void main(String[] args) throws IOException {
        String name = args.length > 0 ? args[0] : "tester";
        String host = args.length > 1 ? args[1] : "localhost";
        int port = args.length > 2 ? Integer.parseInt(args[2]) : Protocol.DEFAULT_PORT;

        try (Socket socket = new Socket(host, port);
             Scanner keyboard = new Scanner(System.in, "UTF-8")) {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());

            // 받기 스레드: 서버가 보낸 메시지를 기다렸다가 찍는다
            Thread reader = new Thread(() -> {
                try {
                    while (true) {
                        System.out.println("← " + in.readUTF());
                    }
                } catch (IOException e) {
                    System.out.println("(연결 종료)");
                }
            }, "reader");
            reader.setDaemon(true);
            reader.start();

            // main 스레드: 키보드 입력을 기다렸다가 보낸다
            out.writeUTF(Protocol.make(Protocol.LOGIN, name));
            while (keyboard.hasNextLine()) {
                String line = keyboard.nextLine();
                if (line.equals("/exit")) {
                    out.writeUTF(Protocol.EXIT);
                    break;
                }
                out.writeUTF(line.startsWith("/raw ") ? line.substring(5) : Protocol.make(Protocol.CHAT, line));
            }
        }
    }
}
