package jaejae.server;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UTFDataFormatException;
import java.net.Socket;
import java.util.ArrayList;

import jaejae.common.Protocol;

/**
 * 사용자 한 명을 맡는 스레드 (수업 예제의 UserService 역할).
 * run() 은 이 사용자의 메시지를 readUTF() 에서 기다렸다가 종류별로 RoomManager 에 넘긴다.
 * 보내기는 따로 만든 보내기 스레드가 맡는다. send() 는 보낼 목록에 넣기만 하므로 상대가 읽지 않아도 부른 쪽이 멈추지 않는다.
 */
public class ClientHandler extends Thread {

    /** 보내지 못하고 밀린 메시지가 이만큼 쌓이면 메시지를 읽지 않는 클라이언트로 보고 연결을 끊는다. */
    private static final int MAX_OUTBOX = 1000;

    private ChatServer server;
    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private String userName = "";
    private boolean loggedIn = false;
    /** 소켓을 닫았는지. 여러 스레드가 같이 보므로 volatile */
    private volatile boolean closed = false;
    /** 이 사용자에게 보낼 메시지. 다른 사용자의 스레드가 넣고 보내기 스레드가 앞에서부터 꺼낸다. */
    private ArrayList<String> outbox = new ArrayList<>();
    /** 넣어 둔 메시지만 다 보내고 닫기로 했는지 (나가기, 로그인 실패, 서버 종료) */
    private boolean ending = false;
    /** 지금 있는 방. RoomManager 의 synchronized 메서드 안에서만 읽고 바꾼다. */
    private Room room;

    ClientHandler(ChatServer server, Socket socket) {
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
            startSender();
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
            // readUTF 중에 상대가 소켓을 끊으면(창 강제 종료 등) EOFException 이나 SocketException 이 난다
            if (!closed) {
                String who = userName.isEmpty() ? "로그인 전 사용자" : userName;
                server.log(who + " 연결 끊김 (" + e.getClass().getSimpleName() + ")");
            }
        } finally {
            cleanup();
        }
    }

    /**
     * 첫 메시지는 반드시 LOGIN|닉네임. 실패하면 LOGIN_FAIL 을 보내고 연결을 끊는다.
     * 성공했을 때 보내는 것(LOGIN_OK, 로비 입장, 방 목록, 입장 알림)은 RoomManager.login() 이 한 번에 처리한다.
     */
    private boolean login() throws IOException {
        String[] p = Protocol.parse(in.readUTF(), 2);
        if (!Protocol.LOGIN.equals(p[0]) || p.length < 2 || !Protocol.isValidName(p[1])) {
            send(Protocol.make(Protocol.LOGIN_FAIL, "닉네임은 1~" + Protocol.MAX_NAME_LENGTH + "자, '|' 없이 입력하세요."));
            return false;
        }
        userName = p[1].trim();
        String reason = server.rooms().login(this);
        if (reason != null) {
            send(Protocol.make(Protocol.LOGIN_FAIL, reason));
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
            case Protocol.CHAT:
                String text = valueOf(msg);
                if (text.length() > Protocol.MAX_CHAT_LENGTH) {
                    send(Protocol.make(Protocol.CHAT_FAIL, "채팅은 " + Protocol.MAX_CHAT_LENGTH + "자까지 보낼 수 있습니다."));
                } else if (!text.trim().isEmpty()) {
                    server.rooms().chat(this, text); // 같은 방 사람에게만 (보낸 사람 포함)
                }
                return true;
            case Protocol.ROOM_CREATE:
                server.rooms().createRoom(this, valueOf(msg));
                return true;
            case Protocol.ROOM_JOIN:
                server.rooms().joinRoom(this, valueOf(msg));
                return true;
            case Protocol.ROOM_LEAVE:
                server.rooms().leaveRoom(this);
                return true;
            case Protocol.ROOM_LIST:
                server.rooms().sendRoomList(this);
                return true;
            case Protocol.EMOJI:
                String emojiName = valueOf(msg).trim();
                if (Protocol.isValidEmoji(emojiName)) {
                    server.rooms().emoji(this, emojiName);
                } else {
                    send(Protocol.make(Protocol.CHAT_FAIL, "없는 이모티콘입니다."));
                }
                return true;
            case Protocol.VOTE_CREATE:
                // 질문과 선택지가 모두 따로 칸이므로 칸 수를 정하지 않고 '|' 마다 자른다
                server.rooms().createVote(this, Protocol.parse(msg, 0));
                return true;
            case Protocol.VOTE_CAST:
                server.rooms().castVote(this, valueOf(msg));
                return true;
            case Protocol.VOTE_END:
                server.rooms().endVote(this);
                return true;
            case Protocol.EXIT:
                server.log(userName + " 나가기 요청");
                return false;
            default:
                send(Protocol.make(Protocol.INFO, "알 수 없는 메시지입니다: " + type));
                return true;
        }
    }

    /** "종류|값" 에서 값 부분. 값이 없으면 빈 문자열. 값 안의 '|' 는 그대로 둔다. */
    private static String valueOf(String msg) {
        String[] p = Protocol.parse(msg, 2);
        if (p.length < 2) {
            return "";
        }
        return p[1];
    }

    /**
     * 이 사용자에게 보낼 메시지를 목록에 넣고 보내기 스레드를 깨운다. 실제 전송은 보내기 스레드가 한다.
     * RoomManager 가 락을 잡은 채 부르므로, 넣는 순서가 곧 이 사용자가 받는 순서다.
     */
    synchronized void send(String msg) {
        if (closed || ending) {
            return;
        }
        if (outbox.size() >= MAX_OUTBOX) {
            server.log(userName + " 이(가) 메시지를 읽지 않아 " + MAX_OUTBOX + "개가 밀림, 연결 닫음");
            close();
            return;
        }
        outbox.add(msg);
        notifyAll();
    }

    private void startSender() {
        Thread sender = new Thread(new Runnable() {
            @Override
            public void run() {
                sendLoop();
            }
        });
        sender.setDaemon(true);   // 서버를 끌 때 보내다 막힌 스레드가 프로그램 종료를 막지 않게
        sender.start();
    }

    /**
     * 보내기 스레드: 목록에 메시지가 들어오길 기다렸다가 하나씩 보낸다.
     * 상대가 읽지 않아 writeUTF 가 막혀도 이 사용자의 보내기 스레드만 멈추고 다른 사용자 처리는 계속된다.
     * 더 보낼 것이 없거나 보내다 실패하면 소켓을 닫는다. 그러면 run() 의 readUTF 가 예외로 끝나 cleanup() 으로 간다.
     */
    private void sendLoop() {
        try {
            while (true) {
                String msg = nextMessage();
                if (msg == null) {
                    break;
                }
                try {
                    out.writeUTF(msg);
                    out.flush();
                } catch (UTFDataFormatException e) {
                    // writeUTF 한도(65,535바이트)를 넘은 경우. 연결 문제가 아니므로 이 메시지만 버린다.
                    server.log(userName + " 에게 보낼 메시지가 너무 김, 이 메시지만 버림");
                }
            }
        } catch (IOException e) {
            if (!closed) {
                server.log(userName + " 에게 전송 실패, 연결 닫음");
            }
        } catch (InterruptedException e) {
            // 기다리다 깨워진 경우도 그냥 닫는다
        } finally {
            close();
        }
    }

    /** 보낼 메시지를 하나 꺼낸다. 목록이 비어 있으면 send() 나 finish() 가 깨울 때까지 기다린다. 끝낼 때면 null. */
    private synchronized String nextMessage() throws InterruptedException {
        while (outbox.isEmpty() && !closed && !ending) {
            wait();
        }
        if (closed || outbox.isEmpty()) {
            return null;
        }
        return outbox.remove(0);
    }

    /** 이미 넣은 메시지는 다 보낸 뒤 닫게 한다. 실제로 닫는 것은 보내기 스레드다. */
    synchronized void finish() {
        ending = true;
        notifyAll();
    }

    /** 남은 메시지를 버리고 바로 닫는다. 보내다 막혀 있던 writeUTF 도 소켓이 닫히면서 예외로 빠져나온다. */
    synchronized void close() {
        closed = true;
        outbox.clear();
        notifyAll();
        try {
            socket.close();
        } catch (IOException e) {
            // 이미 닫힌 소켓
        }
    }

    /** 나가기, 강제 종료, 로그인 실패 모두 여기서 정리한다. */
    private void cleanup() {
        if (loggedIn) {
            server.rooms().logout(this);
        }
        if (out == null) {
            close();    // 스트림을 만들다 실패해서 보내기 스레드가 없음
        } else {
            finish();   // LOGIN_FAIL 처럼 마지막으로 넣은 메시지까지 보내고 닫는다
        }
    }
}
