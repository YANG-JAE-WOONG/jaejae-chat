package jaejae.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Scanner;

import jaejae.common.Protocol;

/**
 * 채팅 서버. 서버 소켓을 열고 접속을 받는 스레드를 돌린다.
 * 접속한 사용자마다 ClientHandler 스레드를 하나씩 만들고, 접속자와 방은 RoomManager 가 관리한다.
 *
 * 실행: java jaejae.server.ChatServer [포트]   (기본 30000). 끌 때는 콘솔에 quit 를 입력한다.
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
        ChatServer server = new ChatServer(port);
        server.start();
        server.log("끄려면 quit 를 입력하세요.");
        Scanner keyboard = new Scanner(System.in);
        while (keyboard.hasNextLine()) {
            if (keyboard.nextLine().trim().equals("quit")) {
                server.stop();
                keyboard.close();
                // 로그인 전에 멈춰 있는 접속은 접속자 명단에 없어서 stop() 이 닫지 못하므로 프로그램을 여기서 끝낸다
                System.exit(0);
            }
        }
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
                log("새 접속 (" + socket.getInetAddress().getHostAddress() + ")");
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

    /**
     * 서버를 끈다. 새 접속을 막고 접속자 모두에게 종료 안내를 보낸다.
     * 안내를 보낼 시간을 1초 준 뒤, 그때까지 닫히지 않은 연결(메시지를 읽지 않는 클라이언트 등)은 바로 끊는다.
     */
    public void stop() throws IOException {
        serverSocket.close();
        ArrayList<ClientHandler> users = rooms.shutdown();
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            // 기다리지 못해도 아래에서 모두 끊는다
        }
        for (ClientHandler u : users) {
            u.close();
        }
        log("서버 종료");
    }

    void log(String text) {
        System.out.println("[서버] " + text);
    }
}
