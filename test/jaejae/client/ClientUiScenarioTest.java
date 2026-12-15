package jaejae.client;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Real Swing + UTF socket regression checks; run on a desktop (not headless). */
public final class ClientUiScenarioTest {
    private static ChatClient client;
    private static int checks;
    private static <T> T edt(Callable<T> task) throws Exception {
        FutureTask<T> future = new FutureTask<>(task);
        SwingUtilities.invokeAndWait(future); return future.get();
    }
    private static void flush() throws Exception { edt(() -> null); edt(() -> null); }
    private static Object field(String name) throws Exception {
        Field field = ChatClient.class.getDeclaredField(name); field.setAccessible(true); return field.get(client);
    }
    private static void call(String name) throws Exception {
        Method m = ChatClient.class.getDeclaredMethod(name); m.setAccessible(true); m.invoke(client);
    }
    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        System.out.println("PASS " + description); checks++;
    }
    private static void receive(String message) throws Exception {
        Method m = ChatClient.class.getDeclaredMethod("handleServerMessage", String.class, LocalDateTime.class);
        m.setAccessible(true); m.invoke(client, message, LocalDateTime.of(2026, 11, 30, 14, 30));
    }
    private static ConversationView view() throws Exception { return (ConversationView) field("chatView"); }
    private static String log() throws Exception { return ((ConversationLog) field("conversation")).snapshot(); }
    private static int messageCount() throws Exception {
        Field f = MessageTimeline.class.getDeclaredField("messages"); f.setAccessible(true);
        return ((java.util.List<?>) f.get(view().timeline)).size();
    }
    private static void capture(String filename) throws Exception {
        client.validate();
        Container content = client.getContentPane();
        BufferedImage image = new BufferedImage(content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics(); content.paint(g); g.dispose();
        ImageIO.write(image, "png", Path.of("out", "ui-check", filename + ".png").toFile());
    }
    private static void waitFor(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!edt(condition)) {
            if (System.nanoTime() > deadline) throw new AssertionError("Timed out awaiting client state");
            Thread.sleep(20);
        }
        flush();
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("out", "ui-check"));
        try (ServerSocket server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(5000);
            edt(() -> {
                UiTheme.install(); client = new ChatClient(); client.setVisible(true);
                Rectangle work = client.getGraphicsConfiguration().getBounds();
                Insets margin = Toolkit.getDefaultToolkit().getScreenInsets(client.getGraphicsConfiguration());
                work = new Rectangle(work.x + margin.left, work.y + margin.top,
                        work.width - margin.left - margin.right, work.height - margin.top - margin.bottom);
                check(work.contains(client.getBounds()), "initial window fits monitor work area");
                for (String asset : new String[]{"back", "hashtag", "emoji"}) {
                    ImageIcon icon = UiTheme.asset(asset);
                    check(icon != null && icon.getIconWidth() > 0 && icon.getIconHeight() > 0,
                            "bundled Figma icon loads: " + asset);
                }
                capture("01-login");
                for (String invalid : new String[]{"  ", "재|우", "가".repeat(13)}) {
                    ((JTextField) field("nameField")).setText(invalid);
                    call("connectToServer");
                    check(field("socket") == null && ((JLabel) field("loginStatus")).getText().contains("닉네임"),
                            "invalid nickname rejected before connecting");
                }
                ((JTextField) field("nameField")).setText("재우");
                ((JTextField) field("portField")).setText("" + server.getLocalPort());
                call("connectToServer"); return null;
            });
            try (Socket peer = server.accept()) {
                peer.setSoTimeout(700);
                DataInputStream input = new DataInputStream(peer.getInputStream());
                DataOutputStream output = new DataOutputStream(peer.getOutputStream());
                check(input.readUTF().equals("LOGIN|재우"), "login uses writeUTF and configured endpoint");
                output.writeUTF("LOGIN_OK|재우"); output.writeUTF("ROOM_JOINED|로비");
                output.writeUTF("ROOM_LIST|로비:2|디자인 이야기:3|긴 방 이름도 잘 표시되는 방:1");
                output.writeUTF("MEMBERS|로비|재우|민지"); output.flush();
                waitFor(() -> field("currentRoom").equals("로비"));
                edt(() -> {
                    check(((RoomListView) field("roomsView")).isShowing(), "login opens room list");
                    check(!((JButton) field("leaveRoomButton")).isEnabled(), "lobby leave disabled");
                    capture("02-rooms");
                    ((JList<?>) field("roomList")).setSelectedIndex(0); call("joinRoom");
                    check(view().isShowing(), "current room selection opens conversation"); return null;
                });
                try { input.readUTF(); throw new AssertionError("unnecessary join"); }
                catch (SocketTimeoutException expected) { check(true, "current room selection sends no request"); }
                edt(() -> { ((JTextField) field("messageField")).setText("안녕하세요!"); call("sendChat");
                    check(!log().contains("안녕하세요!"), "no optimistic duplicate message"); return null; });
                check(input.readUTF().equals("CHAT|안녕하세요!"), "chat request unchanged");
                output.writeUTF("CHAT|재우|안녕하세요!"); output.writeUTF("CHAT|민지|화면을 바꿔도 대화는 그대로 이어져요.");
                output.writeUTF("EMOJI|민지|smile"); output.flush();
                waitFor(() -> log().contains("[이모티콘: smile]"));
                edt(() -> {
                    check(log().split("안녕하세요!", -1).length == 2, "own echo displayed/logged once");
                    check(messageCount() == 3, "two chats and one emoji produce exactly three bubbles");
                    call("showRooms"); return null;
                });
                output.writeUTF("CHAT|민지|목록을 보는 동안 도착한 메시지"); output.flush();
                waitFor(() -> log().contains("목록을 보는 동안"));
                edt(() -> {
                    check(field("currentRoom").equals("로비"), "back keeps room and socket");
                    ((JList<?>) field("roomList")).setSelectedIndex(0); call("joinRoom");
                    check(log().contains("목록을 보는 동안"), "background receipt retained on reopening");
                    view().emojiToggle.doClick(); return null;
                }); flush();
                edt(() -> { capture("03-conversation-emoji"); ((JButton[]) field("emojiButtons"))[0].doClick(); return null; });
                check(input.readUTF().equals("EMOJI|smile"), "original emoji identifier sent");
                edt(() -> {
                    String before = log();
                    receive("MEMBERS|다른 방|잘못된 참여자");
                    check(((DefaultListModel<?>) field("memberModel")).size() == 2, "foreign MEMBERS ignored");
                    call("showRooms"); ((JList<?>) field("roomList")).setSelectedIndex(1); call("joinRoom");
                    check((Boolean) field("loggedIn"), "connection remains active");
                    check(!view().isShowing(), "wait for approval before screen transition");
                    call("joinRoom"); call("sendChat");
                    check(!((JButton) field("sendButton")).isEnabled(), "pending move blocks sending");
                    check(before.equals(log()), "pending move retains history"); return null;
                });
                check(input.readUTF().equals("ROOM_JOIN|디자인 이야기"), "selected room request");
                try { input.readUTF(); throw new AssertionError("duplicate pending request"); }
                catch (SocketTimeoutException expected) { check(true, "pending duplicate blocked"); }
                output.writeUTF("ROOM_FAIL|입장할 수 없는 방입니다."); output.flush();
                waitFor(() -> !(Boolean) field("roomRequestPending"));
                edt(() -> {
                    check(field("currentRoom").equals("로비") && log().contains("목록을 보는 동안"), "rejection retains room and log");
                    check(((DefaultListModel<?>) field("memberModel")).size() == 2, "rejection retains members");
                    check(((JButton) field("sendButton")).isEnabled(), "rejection restores controls");
                    call("joinRoom"); return null;
                }); input.readUTF();
                output.writeUTF("ROOM_JOINED|디자인 이야기"); output.writeUTF("MEMBERS|디자인 이야기|재우|민지|수진"); output.flush();
                waitFor(() -> field("currentRoom").equals("디자인 이야기"));
                edt(() -> {
                    check(view().isShowing() && !log().contains("안녕하세요!"), "approval switches screen and clears previous history");
                    check(((DefaultListModel<?>) field("memberModel")).size() == 3, "matching MEMBERS fully replaces list");
                    for (String invalid : new String[]{"  ", "방:이름", "방|이름", "가".repeat(100)}) {
                        ((JTextField) field("roomNameField")).setText(invalid);
                        call("createRoom");
                        check(!(Boolean) field("roomRequestPending") && ((JLabel) field("roomStatus")).getText().contains("방 이름"),
                                "invalid room stays local");
                    }
                    ((JTextField) field("messageField")).setText("   "); call("sendChat");
                    ((JTextField) field("messageField")).setText("가".repeat(501)); call("sendChat"); return null;
                });
                try { input.readUTF(); throw new AssertionError("501-char request sent"); }
                catch (SocketTimeoutException expected) { check(true, "blank and overlong chat blocked"); }
                edt(() -> {
                    ((JTextField) field("messageField")).setText("가".repeat(500));
                    ((JTextField) field("messageField")).postActionEvent(); return null;
                });
                check(input.readUTF().equals("CHAT|" + "가".repeat(500)), "Enter sends exactly 500 characters");
                edt(() -> {
                    ((JTextField) field("roomNameField")).setText("새로운 방"); call("createRoom"); return null;
                });
                check(input.readUTF().equals("ROOM_CREATE|새로운 방"), "room creation request preserved");
                output.writeUTF("ROOM_JOINED|새로운 방"); output.writeUTF("MEMBERS|새로운 방|재우"); output.flush();
                waitFor(() -> field("currentRoom").equals("새로운 방"));
                edt(() -> { check(view().isShowing(), "creation approval opens new room"); call("leaveRoom"); return null; });
                check(input.readUTF().equals("ROOM_LEAVE"), "explicit lobby menu sends ROOM_LEAVE");
                output.writeUTF("ROOM_JOINED|로비"); output.writeUTF("MEMBERS|로비|재우|민지"); output.flush();
                waitFor(() -> field("currentRoom").equals("로비"));
                edt(() -> {
                    check(!((JButton) field("leaveRoomButton")).isEnabled(), "returned lobby disables leave");
                    view().emojiToggle.doClick(); return null;
                }); flush();
                edt(() -> {
                    for (int i = 0; i < 24; i++) receive("CHAT|민지|" + i + "번째 대화입니다. " + "긴메시지줄바꿈".repeat(10));
                    return null;
                }); flush();
                edt(() -> {
                    JScrollBar bar = view().timeline.getVerticalScrollBar();
                    check(bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 24, "new messages follow at bottom");
                    bar.setValue(80); return null;
                });
                edt(() -> { receive("CHAT|재우|과거 대화를 읽는 동안 새 메시지"); return null; }); flush();
                edt(() -> {
                    check(view().timeline.getVerticalScrollBar().getValue() == 80, "reading history preserves scroll position");
                    capture("04-long-message");
                    client.setSize(340, 480); return null;
                }); flush();
                edt(() -> {
                    capture("05-compact");
                    JTextField message = (JTextField) field("messageField");
                    check(message.isShowing() && message.getWidth() > 40, "compact composer retains usable width");
                    Rectangle bounds = SwingUtilities.convertRectangle(message.getParent(), message.getBounds(), client.getContentPane());
                    check(bounds.y + bounds.height <= client.getContentPane().getHeight(), "compact input stays inside window");
                    check(((JButton) field("sendButton")).getWidth() >= 42, "compact send button visible");
                    check(((JButton[]) field("emojiButtons"))[7].isShowing(), "compact emoji panel keeps all eight choices");
                    view().menuButton.doClick();
                    check(((JButton) field("saveButton")).isShowing(), "room menu exposes save action");
                    MenuSelectionManager.defaultManager().clearSelectedPath();
                    Path path = Path.of("out/ui-check/conversation.txt");
                    ConversationLog.write(path, log(), Files.exists(path));
                    check(Files.readString(path, StandardCharsets.UTF_8).equals(log()), "UTF-8 save exact current-room snapshot");
                    call("showMembers");
                    check(((JDialog) field("membersDialog")).isShowing(), "members dialog opens");
                    call("disconnect");
                    check(log().indexOf("번째") < 0 && field("currentRoom").equals(""), "disconnect clears all room history");
                    check(((DefaultListModel<?>) field("memberModel")).isEmpty(), "disconnect clears members");
                    call("connectToServer"); return null;
                });
                check(input.readUTF().equals("EXIT"), "disconnect sends EXIT");
            }
            try (Socket peer = server.accept()) {
                DataInputStream input = new DataInputStream(peer.getInputStream());
                DataOutputStream output = new DataOutputStream(peer.getOutputStream());
                check(input.readUTF().equals("LOGIN|재우"), "reconnect opens fresh socket");
                output.writeUTF("LOGIN_OK|재우"); output.writeUTF("ROOM_JOINED|로비"); output.flush();
                waitFor(() -> field("currentRoom").equals("로비"));
                check(edt(() -> (Boolean) field("loggedIn")), "old receiver close does not tear down reconnect");
            }
            waitFor(() -> !(Boolean) field("loggedIn"));
            check(edt(() -> ((JButton) field("connectButton")).isEnabled()), "server disconnect permits reconnect");
            waitFor(() -> ((JLabel) field("loginStatus")).getText().contains("다시 접속"));
            for (String reason : new String[]{"이미 사용 중인 닉네임입니다.", "서버가 종료 중입니다."}) {
                edt(() -> { call("connectToServer"); return null; });
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(3000);
                    new DataInputStream(peer.getInputStream()).readUTF();
                    new DataOutputStream(peer.getOutputStream()).writeUTF("LOGIN_FAIL|" + reason);
                }
                waitFor(() -> field("socket") == null);
                check(edt(() -> ((JLabel) field("loginStatus")).getText().equals(reason)),
                        "login rejection survives EOF: " + reason);
            }
            String shutdown = "서버가 종료되어 연결이 끊어집니다.";
            for (boolean announced : new boolean[]{true, false}) {
                edt(() -> { call("connectToServer"); return null; });
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(3000);
                    new DataInputStream(peer.getInputStream()).readUTF();
                    DataOutputStream output = new DataOutputStream(peer.getOutputStream());
                    output.writeUTF("LOGIN_OK|재우");
                    output.writeUTF("ROOM_JOINED|로비");
                    if (announced) output.writeUTF("INFO|" + shutdown);
                    output.writeUTF("CHAT|재우|확인");
                    waitFor(() -> log().contains("확인"));
                    check(edt(() -> messageCount() == 1), "no duplicate shutdown bubble");
                }
                waitFor(() -> field("socket") == null);
                String expected = announced ? shutdown : "서버 연결이 끊겼습니다. 다시 접속하세요.";
                check(edt(() -> ((JLabel) field("loginStatus")).getText().equals(expected)),
                        "shutdown notice scoped to current socket: " + announced);
            }
        } finally {
            if (client != null) edt(() -> { call("disconnect"); client.dispose(); return null; });
        }
        System.out.println("PASS " + checks + " UI/socket checks");
    }
}
