package jaejae.server;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;

import jaejae.common.Protocol;

/**
 * 사용자 한 명을 맡는 스레드 (수업 예제의 UserService).
 *
 * run() 은 이 사용자가 보낸 메시지를 readUTF() 에서 기다렸다가 종류별로 처리하는 일만 한다.
 * 다른 사용자에게 보내는 send() 는 "그 메시지를 받은 다른 사용자의 스레드"가 호출한다.
 * 그래서 한 사용자의 출력 스트림에 여러 스레드가 동시에 쓸 수 있고, send() 를 synchronized 로 막는다.
 */
public class ClientHandler extends Thread {

    private final ChatServer server;
    private final Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private String userName = "";
    private boolean loggedIn = false;
    private volatile boolean closed = false;

    ClientHandler(ChatServer server, Socket socket) {
        super("user-" + socket.getPort());
        this.server = server;
        this.socket = socket;
    }

    String getUserName() {
        return userName;
    }

    @Override
    public void run() {
        try {
            in = new DataInputStream(socket.getInputStream());
            out = new DataOutputStream(socket.getOutputStream());
            if (!login()) {
                return;
            }
            while (true) {
                String msg = in.readUTF();   // 이 사용자가 보낼 때까지 여기서 기다린다
                if (!handle(msg)) {
                    break;                   // EXIT
                }
            }
        } catch (IOException e) {
            // readUTF 중 상대가 소켓을 끊으면(창 강제 종료 등) EOFException / SocketException 이 난다
            if (!closed) {
                server.log((userName.isEmpty() ? getName() : userName) + " 연결 끊김 (" + e.getClass().getSimpleName() + ")");
            }
        } finally {
            cleanup();
        }
    }

    /** 첫 메시지는 반드시 LOGIN|닉네임. 성공하면 LOGIN_OK, 실패하면 LOGIN_FAIL 을 보내고 연결을 끊는다. */
    private boolean login() throws IOException {
        String[] p = Protocol.parse(in.readUTF(), 2);
        if (!Protocol.LOGIN.equals(p[0]) || p.length < 2 || !Protocol.isValidName(p[1])) {
            send(Protocol.make(Protocol.LOGIN_FAIL, "닉네임은 1~" + Protocol.MAX_NAME_LENGTH + "자, '|' 없이 입력하세요."));
            return false;
        }
        userName = p[1].strip();
        if (!server.register(this)) {
            send(Protocol.make(Protocol.LOGIN_FAIL, "이미 사용 중인 닉네임입니다."));
            userName = "";
            return false;
        }
        loggedIn = true;
        send(Protocol.make(Protocol.LOGIN_OK, userName));
        send(Protocol.make(Protocol.INFO, "현재 접속자 " + server.userCount() + "명"));
        server.broadcast(Protocol.make(Protocol.ENTER, userName), this);
        return true;
    }

    /** 메시지 하나를 처리한다. 계속 읽어야 하면 true, 나가야 하면 false. */
    private boolean handle(String msg) {
        String type = Protocol.typeOf(msg);
        switch (type) {
            case Protocol.CHAT -> {
                String[] p = Protocol.parse(msg, 2);
                String text = p.length < 2 ? "" : p[1];
                if (!text.isBlank()) {
                    server.log(userName + ": " + text);
                    server.broadcast(Protocol.make(Protocol.CHAT, userName, text), null); // 보낸 사람 포함 전체
                }
                return true;
            }
            case Protocol.EXIT -> {
                server.log(userName + " 나가기 요청");
                return false;
            }
            default -> {
                send(Protocol.make(Protocol.INFO, "알 수 없는 메시지입니다: " + type));
                return true;
            }
        }
    }

    /**
     * 이 사용자에게 한 메시지를 보낸다. 여러 스레드가 동시에 부를 수 있으므로 synchronized.
     * 보내다 실패하면 소켓만 닫는다. 그러면 이 사용자의 run() 이 readUTF 에서 예외로 깨어나 cleanup 을 한다.
     * (여기서 바로 목록 정리·퇴장 알림을 하면, 남의 스레드가 broadcast 도중에 또 broadcast 를 하게 된다.)
     */
    synchronized void send(String msg) {
        if (closed) {
            return;
        }
        try {
            out.writeUTF(msg);
            out.flush();
        } catch (IOException e) {
            server.log(userName + " 에게 전송 실패 → 연결 닫음");
            close();
        }
    }

    void close() {
        closed = true;
        try {
            socket.close();
        } catch (IOException ignored) {
            // 이미 닫힌 소켓
        }
    }

    /** 나가기·강제 종료·로그인 실패 모두 여기로 온다. 퇴장 알림은 실제로 목록에서 빠졌을 때 한 번만. */
    private void cleanup() {
        boolean wasLoggedIn = loggedIn && server.unregister(this);
        close();
        if (wasLoggedIn) {
            server.broadcast(Protocol.make(Protocol.LEAVE, userName), null);
        }
    }
}
