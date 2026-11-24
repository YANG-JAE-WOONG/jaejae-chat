package jaejae.client;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.LocalDateTime;

import javax.swing.JButton;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.ListSelectionModel;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.ImageIcon;
import javax.swing.text.BadLocationException;
import javax.swing.text.AttributeSet;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

import jaejae.common.Protocol;

/**
 * 12주차 클라이언트: 방별 채팅·이모티콘·참여자 목록과 현재 방 대화 저장.
 * 수신 Thread는 메시지와 로컬 수신 시각을 EDT에 전달한다.
 */
public class ChatClient extends JFrame implements ActionListener {
    private static final long serialVersionUID = 1L;

    private final JTextField nameField = new JTextField();
    private final JTextField hostField = new JTextField("localhost");
    private final JTextField portField = new JTextField(String.valueOf(Protocol.DEFAULT_PORT));
    private final JButton connectButton = new JButton("접속");
    private final JLabel loginStatus = new JLabel("닉네임과 서버 주소를 입력하세요.");
    private final JTextPane chatArea = new JTextPane();
    private final EmojiImages emojiImages = new EmojiImages();
    private final JButton[] emojiButtons = new JButton[Protocol.EMOJIS.length];
    private final DefaultListModel<String> memberModel = new DefaultListModel<>();
    private final JList<String> memberList = new JList<>(memberModel);
    private final JButton saveButton = new JButton("현재 방 대화 저장");
    private final ConversationLog conversation = new ConversationLog();
    private final JTextField messageField = new JTextField();
    private final JButton sendButton = new JButton("전송");
    private final JButton exitButton = new JButton("접속 종료");
    private final JLabel roomLabel = new JLabel("현재 방: 입장 대기 중");
    private final JLabel roomStatus = new JLabel(" ");
    private final DefaultListModel<RoomItem> roomModel = new DefaultListModel<>();
    private final JList<RoomItem> roomList = new JList<>(roomModel);
    private final JTextField roomNameField = new JTextField();
    private final JButton createRoomButton = new JButton("방 만들기");
    private final JButton joinRoomButton = new JButton("선택 방 입장");
    private final JButton leaveRoomButton = new JButton("로비로 나가기");
    private final JButton refreshRoomsButton = new JButton("목록 새로고침");

    // 화면과 아래 연결 상태는 EDT에서만 변경한다.
    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private boolean loggedIn;
    private String nickname = "";
    private String currentRoom = "";
    private boolean roomRequestPending;

    // 표시용 인원 문자열과 서버에 보낼 실제 방 이름을 분리한다.
    private static class RoomItem {
        final String name;
        final int count;

        RoomItem(String name, int count) {
            this.name = name;
            this.count = count;
        }

        @Override
        public String toString() {
            return name + " (" + count + "명)";
        }
    }

    public ChatClient() {
        setTitle("재재 채팅 - 로그인");
        setSize(960, 640);
        setMinimumSize(new Dimension(840, 560));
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
        createRoomButton.addActionListener(this);
        roomNameField.addActionListener(this);
        joinRoomButton.addActionListener(this);
        leaveRoomButton.addActionListener(this);
        refreshRoomsButton.addActionListener(this);
        saveButton.addActionListener(e -> {
            if (canUseRoom()) conversation.save(this);
        });
        for (int i = 0; i < Protocol.EMOJIS.length; i++) {
            String name = Protocol.EMOJIS[i];
            JButton button = new JButton(name, emojiImages.get(name));
            button.setToolTipText("이모티콘 보내기: " + name);
            button.addActionListener(e -> sendEmoji(name));
            emojiButtons[i] = button;
        }
        roomList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        roomList.setFixedCellWidth(220);
        roomList.addListSelectionListener(e -> updateControls());
        chatArea.setEditable(false);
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
        JPanel topActions = new JPanel();
        topActions.add(saveButton);
        topActions.add(exitButton);
        top.add(topActions, BorderLayout.EAST);
        top.add(roomLabel, BorderLayout.SOUTH);
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.add(messageField, BorderLayout.CENTER);
        bottom.add(sendButton, BorderLayout.EAST);
        chatArea.setText("");
        messageField.setText("");
        JPanel rooms = new JPanel(new BorderLayout(4, 4));
        rooms.add(new JLabel("채팅방 / 인원"), BorderLayout.NORTH);
        rooms.add(new JScrollPane(roomList), BorderLayout.CENTER);
        JPanel roomActions = new JPanel(new GridLayout(3, 2, 4, 4));
        roomActions.add(new JLabel("새 방 이름"));
        roomActions.add(roomNameField);
        roomActions.add(createRoomButton);
        roomActions.add(joinRoomButton);
        roomActions.add(leaveRoomButton);
        roomActions.add(refreshRoomsButton);
        rooms.add(roomActions, BorderLayout.SOUTH);
        JPanel members = new JPanel(new BorderLayout(4, 4));
        members.add(new JLabel("현재 방 참여자"), BorderLayout.NORTH);
        members.add(new JScrollPane(memberList), BorderLayout.CENTER);
        members.setPreferredSize(new Dimension(240, 110));
        JPanel sidebar = new JPanel(new BorderLayout(0, 12));
        sidebar.add(rooms, BorderLayout.CENTER);
        sidebar.add(members, BorderLayout.SOUTH);
        JPanel emojis = new JPanel(new GridLayout(2, 4, 4, 4));
        for (JButton button : emojiButtons) emojis.add(button);
        JPanel footer = new JPanel(new BorderLayout(4, 4));
        footer.add(roomStatus, BorderLayout.NORTH);
        footer.add(emojis, BorderLayout.CENTER);
        footer.add(bottom, BorderLayout.SOUTH);
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(chatArea), BorderLayout.CENTER);
        panel.add(sidebar, BorderLayout.EAST);
        panel.add(footer, BorderLayout.SOUTH);
        updateControls();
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
                    LocalDateTime receivedAt = LocalDateTime.now();
                    if (Protocol.LOGIN_OK.equals(Protocol.typeOf(message))) {
                        connection.setSoTimeout(0); // 로그인 후에는 다른 사람의 말을 계속 기다림
                    }
                    SwingUtilities.invokeLater(() -> {
                        // 이전 연결에서 늦게 도착한 메시지가 재접속 화면을 바꾸지 않게 한다.
                        if (socket == connection) handleServerMessage(message, receivedAt);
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
    private void handleServerMessage(String message, LocalDateTime receivedAt) {
        String type = Protocol.typeOf(message);
        if (Protocol.ROOM_LIST.equals(type)) {
            if (loggedIn) updateRoomList(message);
            return;
        }
        if (Protocol.MEMBERS.equals(type)) {
            if (loggedIn) updateMembers(message);
            return;
        }
        String[] fields = Protocol.parse(message,
                Protocol.CHAT.equals(type) || Protocol.EMOJI.equals(type) ? 3 : 2);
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
                if (loggedIn && !currentRoom.isEmpty() && fields.length == 3) {
                    appendText(fields[1] + ": " + fields[2]);
                    conversation.add(receivedAt, currentRoom, fields[1], fields[2]);
                }
                break;
            case Protocol.EMOJI:
                if (loggedIn && !currentRoom.isEmpty() && fields.length == 3) {
                    appendEmoji(fields[1], fields[2]);
                    conversation.add(receivedAt, currentRoom, fields[1], "[이모티콘: " + fields[2] + "]");
                }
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
            case Protocol.ROOM_JOINED:
                if (!loggedIn) return;
                // 서버가 이동을 승인한 뒤에만 이전 방 대화를 지우고 현재 방을 바꾼다.
                if (!currentRoom.equals(fields[1])) {
                    chatArea.setText("");
                    conversation.clear();
                    messageField.setText("");
                }
                memberModel.clear();
                currentRoom = fields[1];
                roomRequestPending = false;
                roomLabel.setText("현재 방: " + currentRoom);
                roomStatus.setText(" ");
                updateControls();
                messageField.requestFocusInWindow();
                break;
            case Protocol.ROOM_FAIL:
                if (!loggedIn) return;
                roomRequestPending = false;
                roomStatus.setText(fields[1]);
                updateControls();
                break;
            case Protocol.CHAT_FAIL:
                if (loggedIn) appendText("[안내] " + fields[1]);
                break;
            default:
                // 아직 지원하지 않는 종류는 무시한다.
                break;
        }
    }

    private void appendText(String text) {
        insertText(text + "\n", null);
    }

    private void insertText(String text, AttributeSet attributes) {
        try {
            chatArea.getStyledDocument().insertString(chatArea.getDocument().getLength(), text, attributes);
        } catch (BadLocationException e) {
            throw new IllegalStateException("대화 끝에 삽입할 수 없습니다.", e);
        }
        chatArea.setCaretPosition(chatArea.getDocument().getLength());
    }

    private void appendEmoji(String sender, String name) {
        ImageIcon icon = emojiImages.get(name);
        if (icon == null) {
            appendText(sender + ": [이모티콘: " + name + "]");
            return;
        }
        insertText(sender + ": ", null);
        SimpleAttributeSet attributes = new SimpleAttributeSet();
        StyleConstants.setIcon(attributes, icon);
        insertText(" ", attributes);
        insertText("\n", null);
    }

    private void sendEmoji(String name) {
        if (canUseRoom() && Protocol.isValidEmoji(name)) {
            sendMessage(Protocol.make(Protocol.EMOJI, name));
        }
    }

    private void updateMembers(String message) {
        String[] fields = Protocol.parse(message, 0);
        if (fields.length < 2 || currentRoom.isEmpty() || !currentRoom.equals(fields[1])) return;
        memberModel.clear();
        for (int i = 2; i < fields.length; i++) memberModel.addElement(fields[i]);
    }

    private void sendChat() {
        if (!canUseRoom()) return;
        String text = messageField.getText();
        if (text.isBlank()) return;
        if (text.length() > Protocol.MAX_CHAT_LENGTH) {
            appendText("[안내] 채팅은 " + Protocol.MAX_CHAT_LENGTH + "자까지 보낼 수 있습니다.");
            return;
        }
        if (sendMessage(Protocol.make(Protocol.CHAT, text))) {
            messageField.setText("");
            messageField.requestFocusInWindow();
            // 내 메시지도 서버의 CHAT을 받았을 때만 출력한다.
        }
    }

    private boolean sendMessage(String message) {
        if (!loggedIn || out == null) return false;
        try {
            out.writeUTF(message);
            out.flush();
            return true;
        } catch (IOException e) {
            cleanup(false);
            showLoginPanel();
            loginStatus.setText("전송 실패: 서버 연결이 끊겼습니다. 다시 접속하세요.");
            return false;
        }
    }

    private boolean canUseRoom() {
        return loggedIn && out != null && !currentRoom.isEmpty() && !roomRequestPending;
    }

    /** 로그인 직후에도 ROOM_JOINED가 올 때까지 전송을 기다린다. */
    private void updateControls() {
        boolean ready = canUseRoom();
        messageField.setEnabled(ready);
        sendButton.setEnabled(ready);
        for (JButton button : emojiButtons) button.setEnabled(ready);
        saveButton.setEnabled(ready);
        roomNameField.setEnabled(ready);
        createRoomButton.setEnabled(ready);
        RoomItem selected = roomList.getSelectedValue();
        joinRoomButton.setEnabled(ready && selected != null && !selected.name.equals(currentRoom));
        leaveRoomButton.setEnabled(ready && !Protocol.LOBBY.equals(currentRoom));
        refreshRoomsButton.setEnabled(ready);
        roomList.setEnabled(ready);
    }

    private void updateRoomList(String message) {
        RoomItem selected = roomList.getSelectedValue();
        String selectedName = selected == null ? null : selected.name;
        roomModel.clear();
        for (String entry : Protocol.parse(message, 0)) {
            int separator = entry.lastIndexOf(Protocol.ROOM_COUNT_SEP);
            if (separator < 1) continue;
            String name = entry.substring(0, separator);
            try {
                int count = Integer.parseInt(entry.substring(separator + 1));
                roomModel.addElement(new RoomItem(name, count));
                if (name.equals(selectedName)) roomList.setSelectedIndex(roomModel.size() - 1);
            } catch (NumberFormatException ignored) {
                // 인원 수가 잘못된 항목은 표시하지 않는다.
            }
        }
        updateControls();
    }

    private void createRoom() {
        if (!canUseRoom()) return;
        String name = roomNameField.getText().strip();
        if (!Protocol.isValidRoomName(name)) {
            roomStatus.setText("방 이름은 1~" + Protocol.MAX_ROOM_NAME_LENGTH + "자, '|' ':' 없이 입력하세요.");
            return;
        }
        requestRoomChange(Protocol.make(Protocol.ROOM_CREATE, name));
    }

    private void joinRoom() {
        if (!canUseRoom()) return;
        RoomItem selected = roomList.getSelectedValue();
        if (selected == null || selected.name.equals(currentRoom)) return;
        requestRoomChange(Protocol.make(Protocol.ROOM_JOIN, selected.name));
    }

    private void leaveRoom() {
        if (!canUseRoom() || Protocol.LOBBY.equals(currentRoom)) return;
        requestRoomChange(Protocol.make(Protocol.ROOM_LEAVE));
    }

    private void requestRoomChange(String message) {
        // 응답 전에는 실제 방을 알 수 없으므로 채팅과 중복 이동을 막는다.
        roomRequestPending = true;
        roomStatus.setText("방 이동 응답을 기다리는 중입니다...");
        updateControls();
        sendMessage(message);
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
        nickname = "";
        currentRoom = "";
        roomRequestPending = false;
        roomModel.clear();
        memberModel.clear();
        conversation.clear();
        roomNameField.setText("");
        messageField.setText("");
        chatArea.setText("");
        roomLabel.setText("현재 방: 입장 대기 중");
        roomStatus.setText(" ");
        // 하나를 닫다가 예외가 나도 나머지 자원은 각각 닫는다.
        try { if (in != null) in.close(); } catch (IOException ignored) { }
        try { if (out != null) out.close(); } catch (IOException ignored) { }
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        in = null;
        out = null;
        socket = null;
        updateControls();
        connectButton.setEnabled(true);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        Object source = e.getSource();
        if (source == sendButton || source == messageField) {
            sendChat();
        } else if (source == createRoomButton || source == roomNameField) {
            createRoom();
        } else if (source == joinRoomButton) {
            joinRoom();
        } else if (source == leaveRoomButton) {
            leaveRoom();
        } else if (source == refreshRoomsButton) {
            if (canUseRoom()) sendMessage(Protocol.make(Protocol.ROOM_LIST));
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
