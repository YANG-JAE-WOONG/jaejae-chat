package jaejae.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import jaejae.common.Protocol;

/**
 * 채팅 서버. 수업 14장 예제 JavaChatServer 를 역할별로 나눈 것이다.
 *
 * - 이 클래스: 서버 소켓을 열고, 접속을 받는 스레드(accept 루프)를 돌리고, 접속자 목록을 관리한다.
 * - ClientHandler: 사용자 한 명당 스레드 하나. 그 사용자의 메시지를 읽고 종류별로 처리한다.
 *
 * 실행: java jaejae.server.ChatServer [포트]   (기본 30000)
 */
public class ChatServer {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final int port;
    /**
     * 로그인을 마친 사용자 목록. 여러 ClientHandler 스레드가 동시에 읽고(전송) 바꾼다(입장·퇴장).
     * CopyOnWriteArrayList 는 순회하는 도중 다른 스레드가 지워도 예외 없이, 순회 시작 시점의 목록으로 돈다.
     */
    private final List<ClientHandler> users = new CopyOnWriteArrayList<>();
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

    /**
     * 닉네임 중복 검사와 목록 추가를 한 번에 한다.
     * synchronized 가 없으면 두 사람이 같은 닉네임으로 동시에 로그인할 때
     * 둘 다 "중복 아님"을 확인한 뒤 둘 다 추가될 수 있다.
     */
    synchronized boolean register(ClientHandler user) {
        for (ClientHandler u : users) {
            if (u.getUserName().equals(user.getUserName())) {
                return false;
            }
        }
        users.add(user);
        log("입장: " + user.getUserName() + " · 현재 " + users.size() + "명");
        return true;
    }

    /** 목록에서 뺀다. 실제로 빠졌으면 true (같은 사용자를 두 번 정리해도 퇴장 알림은 한 번만). */
    synchronized boolean unregister(ClientHandler user) {
        boolean removed = users.remove(user);
        if (removed) {
            log("퇴장: " + user.getUserName() + " · 현재 " + users.size() + "명");
        }
        return removed;
    }

    /** 로그인한 모든 사용자에게 보낸다. except 가 있으면 그 사람은 뺀다. */
    void broadcast(String msg, ClientHandler except) {
        for (ClientHandler u : users) {
            if (u != except) {
                u.send(msg);
            }
        }
    }

    int userCount() {
        return users.size();
    }

    public void stop() throws IOException {
        serverSocket.close();
        for (ClientHandler u : users) {
            u.close();
        }
    }

    void log(String text) {
        System.out.println("[" + LocalTime.now().format(TIME) + "] " + text);
    }
}
