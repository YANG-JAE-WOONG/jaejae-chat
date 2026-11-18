package jaejae.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

import jaejae.common.Protocol;

/**
 * 채팅 서버. 서버 소켓을 열고 접속을 받는 스레드를 돌린다.
 * 접속한 사용자마다 ClientHandler 스레드를 하나씩 만들고, 접속자와 방은 RoomManager 가 관리한다.
 *
 * 실행: java jaejae.server.ChatServer [포트]   (기본 30000)
 */
public class ChatServer {

    private int port;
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

    /** 서버 소켓을 열고 접속 받는 스레드를 시작한다. 실제로 열린 포트를 돌려준다. */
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
