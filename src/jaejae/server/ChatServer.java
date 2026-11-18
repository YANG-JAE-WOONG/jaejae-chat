package jaejae.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

import jaejae.common.Protocol;

/**
 * 채팅 서버. 수업 14장 예제 JavaChatServer 를 역할별로 나눈 것이다.
 *
 * ChatServer  : 서버 소켓을 열고 접속을 받는 스레드를 돌린다.
 * ClientHandler : 사용자 한 명당 스레드 하나 (예제의 UserService). 그 사용자의 메시지를 읽고 종류별로 처리한다.
 * RoomManager : 접속자 명단과 방 목록 (11주차). 방을 바꾸는 일은 모두 여기서 처리한다.
 * Room        : 방 하나. 이름과 들어와 있는 사람 목록 (11주차).
 *
 * 실행: java jaejae.server.ChatServer [포트]   (기본 30000)
 */
public class ChatServer {

    private int port;
    /** 접속자 명단과 방 목록. 10주차에는 이 클래스가 접속자 목록만 가졌는데 방이 생기면서 RoomManager 로 옮겼다. */
    private RoomManager rooms = new RoomManager(this);
    private ServerSocket serverSocket;

    public ChatServer(int port) {
        this.port = port;
    }

    public static void main(String[] args) throws IOException {
        int port = Protocol.DEFAULT_PORT;
        if (args.length > 0) {
            port = Integer.parseInt(args[0]);
        }
        new ChatServer(port).start();
    }

    /** 서버 소켓을 열고 접속 받는 스레드를 시작한다. 실제로 열린 포트를 돌려준다 (0을 주면 빈 포트를 자동으로 고름). */
    public int start() throws IOException {
        serverSocket = new ServerSocket(port);
        Thread acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        });
        acceptThread.start();
        log("서버 시작 (포트 " + serverSocket.getLocalPort() + ")");
        return serverSocket.getLocalPort();
    }

    /** 접속 받는 스레드: accept()에서 기다리다가 접속이 오면 그 사용자 전용 스레드를 만들어 시작한다. */
    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                log("새 접속");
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
        for (ClientHandler u : rooms.usersCopy()) {
            u.close();
        }
    }

    void log(String text) {
        System.out.println("[서버] " + text);
    }
}
