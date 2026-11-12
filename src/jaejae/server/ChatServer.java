package jaejae.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import jaejae.common.Protocol;

/**
 * 채팅 서버. 수업 14장 예제 JavaChatServer 를 역할별로 나눈 것이다.
 *
 * - 이 클래스: 서버 소켓을 열고, 접속을 받는 스레드(accept 루프)를 돌린다.
 * - ClientHandler: 사용자 한 명당 스레드 하나. 그 사용자의 메시지를 읽고 종류별로 처리한다.
 * - RoomManager (11주차): 접속자 명단 + 방 목록. 방을 바꾸는 일은 모두 여기서 한 자물쇠로 처리한다.
 * - Room (11주차): 방 하나 = 이름 + 들어와 있는 사람 목록.
 *
 * 실행: java jaejae.server.ChatServer [포트]   (기본 30000)
 */
public final class ChatServer {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final int port;
    /**
     * 접속자 명단과 방 목록 (11주차). 10주차에는 이 클래스가 CopyOnWriteArrayList 로 접속자 목록만 가졌는데,
     * 방이 생기면서 "명단 + 방 + 누가 어느 방" 을 한 자물쇠로 함께 바꿔야 해서 RoomManager 로 옮겼다.
     */
    private final RoomManager rooms = new RoomManager(this);
    private ServerSocket serverSocket;

    public ChatServer(int port) {
        this.port = port;
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : Protocol.DEFAULT_PORT;
        new ChatServer(port).start();
    }

    /** 서버 소켓을 열고 접속 받는 스레드를 시작한다. 실제로 열린 포트를 돌려준다(0이면 빈 포트 자동 선택). */
    public int start() throws IOException {
        serverSocket = new ServerSocket(port);
        Thread acceptThread = new Thread(this::acceptLoop, "accept");
        acceptThread.start();
        log("서버 시작 · 포트 " + serverSocket.getLocalPort());
        return serverSocket.getLocalPort();
    }

    /** 접속 받는 스레드: accept()에서 기다리다가 접속이 오면 그 사용자 전용 스레드를 만들어 넘긴다. */
    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                log("새 접속 " + socket.getRemoteSocketAddress());
                new ClientHandler(this, socket).start();
            } catch (IOException e) {
                if (!serverSocket.isClosed()) {
                    log("accept 오류: " + e.getMessage());
                }
            }
        }
        log("접속 받기 종료");
    }

    RoomManager rooms() {
        return rooms;
    }

    public void stop() throws IOException {
        serverSocket.close();
        for (ClientHandler u : rooms.usersSnapshot()) {
            u.close();
        }
    }

    void log(String text) {
        System.out.println("[" + LocalTime.now().format(TIME) + "] " + text);
    }
}
