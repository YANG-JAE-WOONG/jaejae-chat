package jaejae.client;

import java.awt.*;
import java.awt.event.*;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.LocalDateTime;
import javax.swing.*;

import jaejae.common.Protocol;

/**
 * 세로형 화면 전환과 12주차 방·이모티콘·참여자·저장 기능을 연결하는 컨트롤러.
 * 수신 Thread는 메시지와 로컬 수신 시각을 EDT에 전달한다.
 */
public class ChatClient extends JFrame implements ActionListener {
    private static final long serialVersionUID = 1L;

    private final JTextField nameField = new UiTheme.Input();
    private final JTextField hostField = new UiTheme.Input("localhost");
    private final JTextField portField = new UiTheme.Input(String.valueOf(Protocol.DEFAULT_PORT));
    private final JButton connectButton = UiTheme.button("접속", true);
    private final JLabel loginStatus = new JLabel("닉네임과 서버 주소를 입력하세요.");
    private final EmojiImages emojiImages = new EmojiImages();
    private final JButton[] emojiButtons = new JButton[Protocol.EMOJIS.length];
    private final DefaultListModel<String> memberModel = new DefaultListModel<>();
    private final JList<String> memberList = new JList<>(memberModel);
    private final JButton saveButton = UiTheme.button("현재 방 대화 저장", false);
    private final ConversationLog conversation = new ConversationLog();
    private final JTextField messageField = new UiTheme.Input();
    private final JButton sendButton = UiTheme.button("전송", true);
    private final JButton exitButton = UiTheme.button("접속 종료", false);
    private final JLabel roomLabel = new JLabel("현재 방: 입장 대기 중");
    private final JLabel roomStatus = new JLabel(" ");
    private final DefaultListModel<RoomItem> roomModel = new DefaultListModel<>();
    private final JList<RoomItem> roomList = new JList<>(roomModel);
    private final JTextField roomNameField = new UiTheme.Input();
    private final JButton createRoomButton = UiTheme.button("방 만들기", false);
    private final JButton joinRoomButton = UiTheme.button("선택 방 입장", false);
    private final JButton leaveRoomButton = UiTheme.button("로비로 나가기", false);
    private final JButton refreshRoomsButton = UiTheme.button("목록 새로고침", false);
    private final JButton createVoteButton = UiTheme.button("투표 만들기", false);
    private final VoteState voteState = new VoteState();

    // 화면과 아래 연결 상태는 EDT에서만 변경한다.
    private Socket socket;
    private static final String SERVER_SHUTDOWN = "서버가 종료되어 연결이 끊어집니다.";
    private boolean shutdownAnnounced;
    private DataInputStream in;
    private DataOutputStream out;
    private boolean loggedIn;
    private String nickname = "";
    private String currentRoom = "";
    private boolean roomRequestPending;

    // 표시용 인원 문자열과 서버에 보낼 실제 방 이름을 분리한다.
    static class RoomItem {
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

    private final CardLayout screens = new CardLayout();
    private final JPanel cards = new JPanel(screens);
    private final RoomListView roomsView;
    private final ConversationView chatView;
    private final LoginView loginView;
    private final JPanel connectedView = new JPanel(new BorderLayout());
    private JDialog membersDialog;

    public ChatClient() {
        setTitle("재재 채팅");
        Rectangle work = getGraphicsConfiguration().getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(getGraphicsConfiguration());
        work = new Rectangle(work.x + insets.left, work.y + insets.top,
                work.width - insets.left - insets.right, work.height - insets.top - insets.bottom);
        setMinimumSize(new Dimension(Math.min(340, work.width), Math.min(480, work.height)));
        setSize(Math.min(430, work.width), Math.min(800, work.height));
        setLocation(work.x + (work.width - getWidth()) / 2, work.y + (work.height - getHeight()) / 2);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { cleanup(true); dispose(); }
        });
        for (JButton b : new JButton[]{connectButton, sendButton, exitButton, joinRoomButton,
                leaveRoomButton, refreshRoomsButton}) b.addActionListener(this);
        for (JTextField f : new JTextField[]{nameField, hostField, portField, messageField})
            f.addActionListener(this);
        createRoomButton.addActionListener(e -> promptCreateRoom());
        createVoteButton.addActionListener(e -> promptCreateVote());
        saveButton.addActionListener(e -> { if (canUseRoom()) conversation.save(this); });
        for (int i = 0; i < Protocol.EMOJIS.length; i++) {
            String name = Protocol.EMOJIS[i];
            JButton button = UiTheme.button(emojiImages.get(name) == null ? name : "", false);
            button.setIcon(emojiImages.get(name));
            button.setToolTipText("이모티콘 보내기: " + name);
            button.getAccessibleContext().setAccessibleName(name);
            button.addActionListener(e -> sendEmoji(name));
            emojiButtons[i] = button;
        }
        roomList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        roomList.addListSelectionListener(e -> updateControls());
        roomsView = new RoomListView(roomList, createRoomButton, refreshRoomsButton,
                this::joinRoom, this::disconnect);
        chatView = new ConversationView(roomLabel, messageField, sendButton, emojiButtons,
                this::showRooms, this::showMembers, saveButton, leaveRoomButton, exitButton,
                createVoteButton, this::castVote, this::confirmEndVote);
        loginView = new LoginView(nameField, hostField, portField, connectButton, loginStatus);
        cards.add(roomsView, "rooms"); cards.add(chatView, "chat");
        connectedView.add(cards);
        JTextArea status = new JTextArea();
        status.setEditable(false); status.setFocusable(false);
        status.setLineWrap(true); status.setWrapStyleWord(true);
        status.setFont(UiTheme.font(12, false)); status.setForeground(UiTheme.MUTED);
        status.setBackground(UiTheme.SOFT);
        status.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        roomStatus.addPropertyChangeListener("text", e -> {
            status.setText(roomStatus.getText());
            status.setVisible(!roomStatus.getText().isBlank());
            connectedView.revalidate();
        });
        status.setVisible(false);
        connectedView.add(status, BorderLayout.SOUTH);
        showLoginPanel();
    }

    private void showLoginPanel() {
        setTitle("재재 채팅 - 로그인");
        setContentPane(loginView);
        connectButton.setEnabled(socket == null);
        revalidate(); repaint();
    }

    private void showRooms() {
        screens.show(cards, "rooms");
        roomsView.setSession(nickname, currentRoom);
    }

    private void showConversation() {
        screens.show(cards, "chat");
        chatView.timeline.restoreView();
        messageField.requestFocusInWindow();
    }

    private void showChatPanel() {
        setTitle("재재 채팅 - " + nickname);
        setContentPane(connectedView);
        showRooms(); updateControls();
        revalidate(); repaint();
    }

    private void promptCreateRoom() {
        if (!canUseRoom()) return;
        String name = JOptionPane.showInputDialog(this, "새 방 이름 (1~20자)", "방 만들기", JOptionPane.PLAIN_MESSAGE);
        if (name != null && canUseRoom()) { roomNameField.setText(name); createRoom(); }
    }

    private void showMembers() {
        if (!canUseRoom()) return;
        if (membersDialog == null) {
            membersDialog = new JDialog(this, "현재 방 참여자", false);
            memberList.setFont(UiTheme.font(16, false)); memberList.setFixedCellHeight(40);
            membersDialog.add(new JScrollPane(memberList));
            membersDialog.setSize(280, 360);
        }
        membersDialog.setTitle(currentRoom + " · 참여자 " + memberModel.size() + "명");
        membersDialog.setLocationRelativeTo(this); membersDialog.setVisible(true);
    }

    private void disconnect() {
        cleanup(true); showLoginPanel();
        loginStatus.setText("접속을 종료했습니다. 다시 접속할 수 있습니다.");
    }

    private void promptCreateVote() {
        if (!canUseRoom() || !voteState.canCreate()) return;
        Socket connection = socket;
        long generation = voteState.generation;
        String request = VoteCreateDialog.showDialog(this);
        // 모달 창이 떠 있어도 EDT는 서버 응답을 계속 처리한다.
        if (request != null && socket == connection && generation == voteState.generation)
            createVote(request);
    }

    private void createVote(String request) {
        if (!canUseRoom() || !voteState.canCreate()) return;
        sendVoteRequest(VoteState.Pending.CREATE, request);
    }

    private void castVote(int number) {
        if (!canUseRoom() || !voteState.canCast() || number < 1 || number > voteState.current.options().size()) return;
        sendVoteRequest(VoteState.Pending.CAST, Protocol.make(Protocol.VOTE_CAST, Integer.toString(number)));
    }

    private void confirmEndVote() {
        if (!canUseRoom() || !voteState.canEnd(nickname)) return;
        long generation = voteState.generation;
        int answer = JOptionPane.showConfirmDialog(this, "투표를 끝내고 최종 결과를 표시할까요?",
                "투표 끝내기", JOptionPane.YES_NO_OPTION);
        if (answer == JOptionPane.YES_OPTION && generation == voteState.generation) endVote();
    }

    private void endVote() {
        if (canUseRoom() && voteState.canEnd(nickname))
            sendVoteRequest(VoteState.Pending.END, Protocol.make(Protocol.VOTE_END));
    }

    private void sendVoteRequest(VoteState.Pending request, String message) {
        voteState.begin(request);
        roomStatus.setText("투표 요청 응답을 기다리는 중입니다…");
        updateControls();
        sendMessage(message); // 실패하면 기존 cleanup이 연결과 투표 상태를 함께 초기화한다.
    }

    private void receiveVote(String type, String message) {
        if (!loggedIn || currentRoom.isEmpty()) return;
        try {
            if (Protocol.VOTE.equals(type)) voteState.receiveVote(message, nickname);
            else if (Protocol.VOTED.equals(type)) voteState.receiveVoted(message);
            else {
                String[] fields = Protocol.parse(message, 2);
                if (fields.length < 2) return;
                voteState.fail(fields[1]);
            }
            if (!roomRequestPending) roomStatus.setText(voteState.notice.isEmpty() ? " " : voteState.notice);
            updateControls();
        } catch (IllegalArgumentException | ArithmeticException ex) {
            roomStatus.setText("투표 응답 형식을 확인할 수 없습니다.");
        }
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
                    connectionLost("서버 연결이 끊겼습니다. 다시 접속하세요.");
                });
            }
        }, "chat-receiver");
        receiver.setDaemon(true);
        receiver.start();
    }

    // 수신 Thread가 invokeLater로 넘겼으므로 이 메서드는 EDT에서 실행된다.
    private void handleServerMessage(String message, LocalDateTime receivedAt) {
        String type = Protocol.typeOf(message);
        if (Protocol.VOTE.equals(type) || Protocol.VOTED.equals(type) || Protocol.VOTE_FAIL.equals(type)) {
            receiveVote(type, message);
            return;
        }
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
                    chatView.timeline.append(new MessageBubble(fields[1], fields[2],
                            nickname.equals(fields[1]), null, receivedAt));
                    conversation.add(receivedAt, currentRoom, fields[1], fields[2]);
                }
                break;
            case Protocol.EMOJI:
                if (loggedIn && !currentRoom.isEmpty() && fields.length == 3) {
                    chatView.timeline.append(new MessageBubble(fields[1],
                            "[이모티콘: " + fields[2] + "]", nickname.equals(fields[1]),
                            emojiImages.get(fields[2]), receivedAt));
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
                if (!loggedIn) return;
                // v0.5 종료 안내는 곧 지워질 대화창 대신 연결 종료 후 로그인 화면에 한 번 표시한다.
                if (SERVER_SHUTDOWN.equals(fields[1])) shutdownAnnounced = true;
                else appendText("[안내] " + fields[1]);
                break;
            case Protocol.ROOM_JOINED:
                if (!loggedIn) return;
                // 서버가 이동을 승인한 뒤에만 이전 방 대화를 지우고 현재 방을 바꾼다.
                if (!currentRoom.equals(fields[1])) {
                    voteState.reset();
                    chatView.reset();
                    conversation.clear();
                    messageField.setText("");
                }
                boolean navigate = roomRequestPending;
                memberModel.clear();
                currentRoom = fields[1];
                roomRequestPending = false;
                roomLabel.setText(currentRoom);
                roomLabel.setToolTipText(currentRoom);
                roomsView.setSession(nickname, currentRoom);
                chatView.membersButton.setText("참여자 확인 중");
                if (membersDialog != null) membersDialog.setVisible(false);
                roomStatus.setText(" ");
                updateControls();
                if (navigate) showConversation();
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
        chatView.timeline.append(new MessageBubble("", text, false, null, null));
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
        chatView.membersButton.setText("참여자 " + memberModel.size() + "명");
        if (membersDialog != null) membersDialog.setTitle(currentRoom + " · 참여자 " + memberModel.size() + "명");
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
            connectionLost("전송 실패: 서버 연결이 끊겼습니다. 다시 접속하세요.");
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
        if (chatView != null) {
            chatView.emojiToggle.setEnabled(ready);
            chatView.membersButton.setEnabled(ready);
            createVoteButton.setEnabled(ready && voteState.canCreate());
            chatView.renderVote(voteState, nickname, ready);
        }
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
        if (selected == null) return;
        if (selected.name.equals(currentRoom)) { showConversation(); return; }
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

    private void connectionLost(String fallback) {
        String reason = shutdownAnnounced ? SERVER_SHUTDOWN : fallback;
        cleanup(false);
        showLoginPanel();
        loginStatus.setText(reason);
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
        shutdownAnnounced = false;
        nickname = "";
        currentRoom = "";
        roomRequestPending = false;
        voteState.reset();
        roomModel.clear();
        memberModel.clear();
        conversation.clear();
        if (membersDialog != null) { membersDialog.dispose(); membersDialog = null; }
        roomNameField.setText("");
        messageField.setText("");
        chatView.reset();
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
            disconnect();
        } else {
            connectToServer();
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> { UiTheme.install(); new ChatClient().setVisible(true); });
    }
}
