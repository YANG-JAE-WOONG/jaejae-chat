package jaejae.client;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UTFDataFormatException;
import java.net.InetSocketAddress;
import java.net.Socket;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

import jaejae.common.Protocol;

/**
 * 10주차 클라이언트: 로그인 → 기본 채팅 → EXIT와 자원 정리.
 * 11장 화면 구성, 13장 수신 Thread/cleanup, 14장 로그인/메시지 분기를 참고했다.
 * 통신 형식은 수업 예제의 /login 대신 팀 서버의 Protocol v0.1을 사용한다.
 */
public class ChatClient extends JFrame implements ActionListener {
    private static final long serialVersionUID = 1L;

    private final JTextField nameField = new JTextField();
    private final JTextField hostField = new JTextField("localhost");
    private final JTextField portField = new JTextField(String.valueOf(Protocol.DEFAULT_PORT));
    private final JButton connectButton = new JButton("접속");
    private final JLabel loginStatus = new JLabel("닉네임과 서버 주소를 입력하세요.");
    private final JTextArea chatArea = new JTextArea();
    private final JTextField messageField = new JTextField();
    private final JButton sendButton = new JButton("전송");
    private final JButton exitButton = new JButton("나가기");

    // 화면과 아래 연결 상태는 EDT에서만 변경한다.
    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private boolean loggedIn;
    private String nickname = "";

    public ChatClient() {
        setTitle("재재 채팅 - 로그인");
        setSize(560, 420);
        setLocationByPlatform(true);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                cleanup(true);
                dispose();
            }
        });
        connectButton.addActionListener(this);
        nameField.addActionListener(this);
        hostField.addActionListener(this);
        portField.addActionListener(this);
        sendButton.addActionListener(this);
        messageField.addActionListener(this);
        exitButton.addActionListener(this);
        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        showLoginPanel();
    }

    private void showLoginPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(20, 20, 20, 20));
        JPanel fields = new JPanel(new GridLayout(3, 2, 10, 10));
        fields.add(new JLabel("닉네임"));
        fields.add(nameField);
        fields.add(new JLabel("서버 IP"));
        fields.add(hostField);
        fields.add(new JLabel("포트"));
        fields.add(portField);
        panel.add(loginStatus, BorderLayout.NORTH);
        panel.add(fields, BorderLayout.CENTER);
        panel.add(connectButton, BorderLayout.SOUTH);
        setTitle("재재 채팅 - 로그인");
        setContentPane(panel);
        connectButton.setEnabled(true);
        revalidate();
        repaint();
    }

    private void showChatPanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));
        JPanel top = new JPanel(new BorderLayout());
        top.add(new JLabel("닉네임: " + nickname), BorderLayout.CENTER);
        top.add(exitButton, BorderLayout.EAST);
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.add(messageField, BorderLayout.CENTER);
        bottom.add(sendButton, BorderLayout.EAST);
        chatArea.setText("");
        messageField.setText("");
        messageField.setEnabled(true);
        sendButton.setEnabled(true);
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(chatArea), BorderLayout.CENTER);
        panel.add(bottom, BorderLayout.SOUTH);
        setTitle("재재 채팅 - " + nickname);
        setContentPane(panel);
        revalidate();
        repaint();
        messageField.requestFocusInWindow();
    }

    private void connectToServer() {
        if (socket != null) return; // 접속 버튼/Enter 중복 실행 방지
        String name = nameField.getText().strip();
        String host = hostField.getText().strip();
        if (!Protocol.isValidName(name)) {
            loginStatus.setText("닉네임은 1~12자, '|' 없이 입력하세요.");
            return;
        }
        if (host.isEmpty()) {
            loginStatus.setText("서버 IP를 입력하세요.");
            return;
        }
        int port;
        try {
            port = Integer.parseInt(portField.getText().strip());
            if (port < 1 || port > 65535) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            loginStatus.setText("포트는 1~65535 사이의 숫자로 입력하세요.");
            return;
        }

        connectButton.setEnabled(false);
        loginStatus.setText("서버에 접속 중입니다...");
        Socket connection = new Socket();
        socket = connection;
        // 접속이 늦어져도 창이 멈추지 않도록 연결 작업 역시 별도 Thread에서 한다.
        Thread connector = new Thread(() -> {
            try {
                connection.connect(new InetSocketAddress(host, port), 5000);
                connection.setSoTimeout(10000); // 로그인 응답을 무한히 기다리지 않는다.
                DataInputStream input = new DataInputStream(connection.getInputStream());
                DataOutputStream output = new DataOutputStream(connection.getOutputStream());
                output.writeUTF(Protocol.make(Protocol.LOGIN, name));
                output.flush();
                SwingUtilities.invokeLater(() -> {
                    if (socket != connection) return; // 연결 도중 창을 닫은 경우
                    in = input;
                    out = output;
                    startReceiver(connection, input);
                });
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> {
                    if (socket != connection) return;
                    cleanup(false);
                    loginStatus.setText("접속 실패: 서버 주소와 실행 상태를 확인하세요.");
                });
            }
        }, "chat-connect");
        connector.setDaemon(true);
        connector.start();
    }

    private void startReceiver(Socket connection, DataInputStream input) {
        Thread receiver = new Thread(() -> {
            try {
                while (!connection.isClosed()) {
                    String message = input.readUTF();
                    if (Protocol.LOGIN_OK.equals(Protocol.typeOf(message))) {
                        connection.setSoTimeout(0); // 로그인 후에는 다른 사람의 말을 계속 기다림
                    }
                    SwingUtilities.invokeLater(() -> {
                        // 이전 연결에서 늦게 도착한 메시지가 재접속 화면을 바꾸지 않게 한다.
                        if (socket == connection) handleServerMessage(message);
                    });
                }
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> {
                    if (socket != connection) return;
                    cleanup(false);
                    showLoginPanel();
                    loginStatus.setText("서버 연결이 끊겼습니다. 다시 접속하세요.");
                });
            }
        }, "chat-receiver");
        receiver.setDaemon(true);
        receiver.start();
    }

    // 수신 Thread가 invokeLater로 넘겼으므로 이 메서드는 EDT에서 실행된다.
    private void handleServerMessage(String message) {
        String type = Protocol.typeOf(message);
        String[] fields = Protocol.parse(message, Protocol.CHAT.equals(type) ? 3 : 2);
        if (fields.length < 2) return;
        switch (type) {
            case Protocol.LOGIN_OK:
                if (loggedIn) return;
                nickname = fields[1]; // 서버가 확정한 이름
                loggedIn = true;
                showChatPanel();
                break;
            case Protocol.LOGIN_FAIL:
                cleanup(false);
                showLoginPanel();
                loginStatus.setText(fields[1]);
                break;
            case Protocol.CHAT:
                if (loggedIn && fields.length == 3) appendText(fields[1] + ": " + fields[2]);
                break;
            case Protocol.ENTER:
                if (loggedIn) appendText("[알림] " + fields[1] + "님이 입장했습니다.");
                break;
            case Protocol.LEAVE:
                if (loggedIn) appendText("[알림] " + fields[1] + "님이 퇴장했습니다.");
                break;
            case Protocol.INFO:
                if (loggedIn) appendText("[안내] " + fields[1]);
                break;
            default:
                // 다음 주차의 ROOM_LIST 등 아직 지원하지 않는 종류는 무시한다.
                break;
        }
    }

    private void appendText(String text) {
        chatArea.append(text + "\n");
        chatArea.setCaretPosition(chatArea.getDocument().getLength());
    }

    private void sendChat() {
        if (!loggedIn || out == null) return;
        String text = messageField.getText();
        if (text.isBlank()) return;
        try {
            out.writeUTF(Protocol.make(Protocol.CHAT, text));
            out.flush();
            messageField.setText("");
            messageField.requestFocusInWindow();
            // 내 메시지도 서버의 CHAT을 받았을 때만 출력한다.
        } catch (UTFDataFormatException e) {
            // v0.1에는 500자 제한이 없지만 writeUTF 자체의 전송 크기 제한은 있다.
            appendText("[안내] 메시지가 너무 깁니다. 내용을 줄여 주세요.");
        } catch (IOException e) {
            cleanup(false);
            showLoginPanel();
            loginStatus.setText("전송 실패: 서버 연결이 끊겼습니다. 다시 접속하세요.");
        }
    }

    /** 정상 종료에는 EXIT를 보내고, 실패/연결 끊김에는 자원만 정리한다. */
    private void cleanup(boolean sendExit) {
        if (sendExit && loggedIn && out != null) {
            try {
                out.writeUTF(Protocol.EXIT);
                out.flush();
            } catch (IOException ignored) { }
        }
        loggedIn = false;
        // 하나를 닫다가 예외가 나도 나머지 자원은 각각 닫는다.
        try { if (in != null) in.close(); } catch (IOException ignored) { }
        try { if (out != null) out.close(); } catch (IOException ignored) { }
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        in = null;
        out = null;
        socket = null;
        messageField.setEnabled(false);
        sendButton.setEnabled(false);
        connectButton.setEnabled(true);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        Object source = e.getSource();
        if (source == sendButton || source == messageField) {
            sendChat();
        } else if (source == exitButton) {
            cleanup(true);
            dispose();
        } else {
            connectToServer();
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ChatClient().setVisible(true));
    }
}
