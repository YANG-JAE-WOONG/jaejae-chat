package jaejae.server;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UTFDataFormatException;
import java.net.Socket;

import jaejae.common.Protocol;

/**
 * 사용자 한 명을 맡는 스레드 (수업 예제의 UserService).
 *
 * run() 은 이 사용자가 보낸 메시지를 readUTF() 에서 기다렸다가 종류별로 처리하는 일만 한다.
 * 다른 사용자에게 보내는 send() 는 "그 메시지를 받은 다른 사용자의 스레드"가 호출한다.
 * 그래서 한 사용자의 출력 스트림에 여러 스레드가 동시에 쓸 수 있고, send() 를 synchronized 로 막는다.
 *
 * 11주차: 방 관련 메시지(ROOM_CREATE · ROOM_JOIN · ROOM_LEAVE · ROOM_LIST)를 받으면 RoomManager 에 넘긴다.
 * 이 클래스는 "무슨 요청인지 가려서 넘기기"만 하고, 방 상태를 바꾸는 일은 RoomManager 가 자물쇠를 잡고 한다.
 */
public class ClientHandler extends Thread {

    private final ChatServer server;
    private final Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private String userName = "";
    private boolean loggedIn = false;
    private volatile boolean closed = false;
    /** 지금 있는 방. RoomManager 의 자물쇠 안에서만 읽고 바꾼다. */
    private Room room;

    ClientHandler(ChatServer server, Socket socket) {
        super("user-" + socket.getPort());
        this.server = server;
        this.socket = socket;
    }

    String getUserName() {
        return userName;
    }

    Room getRoom() {
        return room;
    }

    void setRoom(Room room) {
        this.room = room;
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

    /**
     * 첫 메시지는 반드시 LOGIN|닉네임. 실패하면 LOGIN_FAIL 을 보내고 연결을 끊는다.
     * 성공 처리(LOGIN_OK · 로비 입장 · 방 목록 · 입장 알림)는 RoomManager.login() 이 한 자물쇠 안에서 한다.
     */
    private boolean login() throws IOException {
        String[] p = Protocol.parse(in.readUTF(), 2);
        if (!Protocol.LOGIN.equals(p[0]) || p.length < 2 || !Protocol.isValidName(p[1])) {
            send(Protocol.make(Protocol.LOGIN_FAIL, "닉네임은 1~" + Protocol.MAX_NAME_LENGTH + "자, '|' 없이 입력하세요."));
            return false;
        }
        userName = p[1].strip();
        if (!server.rooms().login(this)) {
            send(Protocol.make(Protocol.LOGIN_FAIL, "이미 사용 중인 닉네임입니다."));
            userName = "";
            return false;
        }
        loggedIn = true;
        return true;
    }

    /** 메시지 하나를 처리한다. 계속 읽어야 하면 true, 나가야 하면 false. */
    private boolean handle(String msg) {
        String type = Protocol.typeOf(msg);
        switch (type) {
            case Protocol.CHAT -> {
                String text = valueOf(msg);
                if (text.length() > Protocol.MAX_CHAT_LENGTH) {
                    // 10주차 남은 문제: 긴 본문을 그대로 중계하면 서버가 보낼 메시지가 writeUTF 한도를 넘었다
                    send(Protocol.make(Protocol.CHAT_FAIL, "채팅은 " + Protocol.MAX_CHAT_LENGTH + "자까지 보낼 수 있습니다."));
                } else if (!text.isBlank()) {
                    server.rooms().chat(this, text); // 같은 방 사람에게만 (보낸 사람 포함)
                }
                return true;
            }
            case Protocol.ROOM_CREATE -> {
                server.rooms().createRoom(this, valueOf(msg));
                return true;
            }
            case Protocol.ROOM_JOIN -> {
                server.rooms().joinRoom(this, valueOf(msg));
                return true;
            }
            case Protocol.ROOM_LEAVE -> {
                server.rooms().leaveRoom(this);
                return true;
            }
            case Protocol.ROOM_LIST -> {
                server.rooms().sendRoomList(this);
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

    /** "종류|값" 에서 값 부분. 값이 없으면 빈 문자열. 값 안의 '|' 는 그대로 둔다. */
    private static String valueOf(String msg) {
        String[] p = Protocol.parse(msg, 2);
        return p.length < 2 ? "" : p[1];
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
        } catch (UTFDataFormatException e) {
            // writeUTF 한도(65,535바이트)를 넘는 메시지. 연결 문제가 아니므로 이 메시지만 버리고 연결은 유지한다.
            // (10주차에는 이것도 IOException 으로 같이 잡혀 받는 사람 연결을 끊었다)
            server.log(userName + " 에게 보낼 메시지가 너무 김 → 이 메시지만 버림");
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

    /**
     * 나가기·강제 종료·로그인 실패 모두 여기로 온다.
     * logout() 이 명단과 방에서 빼고, 같은 방 사람에게 LEAVE, 모두에게 ROOM_LIST 를 보낸다 (실제로 빠졌을 때 한 번만).
     */
    private void cleanup() {
        if (loggedIn) {
            server.rooms().logout(this);
        }
        close();
    }
}
