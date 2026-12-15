package jaejae.client;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import jaejae.server.ChatServer;

/** 실제 팀 서버 + Swing 4개. 상태 경계 검증과 데스크톱 통합 검증; 외부 서비스는 사용하지 않는다. */
public final class ClientVoteScenarioTest {
    private static int checks;
    private static final List<ChatClient> clients = new ArrayList<>();

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks++; System.out.println("PASS " + description);
    }
    private static <T> T edt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task); return task.get();
    }
    private static Object field(Object object, String name) throws Exception {
        Field f = object.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(object);
    }
    private static Object call(Object object, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = object.getClass().getDeclaredMethod(name, types); m.setAccessible(true); return m.invoke(object, args);
    }
    private static void call(ChatClient client, String name) throws Exception { call(client, name, new Class<?>[0]); }
    private static VoteState state(ChatClient client) throws Exception { return (VoteState) field(client, "voteState"); }
    private static void waitFor(Callable<Boolean> condition, String description) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!edt(condition)) {
            if (System.nanoTime() > until) throw new AssertionError("Timed out: " + description);
            Thread.sleep(20);
        }
        edt(() -> null); check(true, description);
    }
    private static ChatClient connect(String name, int port) throws Exception {
        ChatClient client = edt(() -> {
            ChatClient c = new ChatClient(); clients.add(c); c.setVisible(true);
            ((JTextField) field(c, "nameField")).setText(name);
            ((JTextField) field(c, "portField")).setText(Integer.toString(port));
            call(c, "connectToServer"); return c;
        });
        waitFor(() -> field(client, "currentRoom").equals("로비"), name + " login into lobby");
        return client;
    }
    private static void move(ChatClient c, String command, String room) throws Exception {
        edt(() -> { call(c, "requestRoomChange", new Class<?>[]{String.class}, command); return null; });
        waitFor(() -> field(c, "currentRoom").equals(room) && !(Boolean) field(c, "roomRequestPending"), "room approval " + room);
    }
    private static void create(ChatClient c, String question) throws Exception {
        edt(() -> { call(c, "createVote", new Class<?>[]{String.class}, VoteState.createMessage(question, List.of("첫째", "둘째"))); return null; });
        waitFor(() -> state(c).current != null && state(c).current.open() && state(c).current.question().equals(question)
                && state(c).pending == VoteState.Pending.NONE, "create acknowledged: " + question);
    }
    private static void raw(ChatClient c, String message) throws Exception {
        edt(() -> { call(c, "sendMessage", new Class<?>[]{String.class}, message); return null; });
    }
    private static void refused(ChatClient c, String message, String reason) throws Exception {
        edt(() -> { state(c).notice = ""; return null; });
        raw(c, message);
        waitFor(() -> state(c).notice.equals(reason) && state(c).pending == VoteState.Pending.NONE, "server rejects " + message);
    }
    private static void cast(ChatClient c, int number) throws Exception {
        edt(() -> {
            call(c, "castVote", new Class<?>[]{int.class}, number);
            check(state(c).pending == VoteState.Pending.CAST && state(c).myChoice == 0, "wait for VOTED, no optimistic choice");
            call(c, "castVote", new Class<?>[]{int.class}, number);
            return null;
        });
        waitFor(() -> state(c).myChoice == number && state(c).pending == VoteState.Pending.NONE, "VOTED confirms choice " + number);
    }
    private static String status(ChatClient c) throws Exception {
        return ((JLabel) field(c, "loginStatus")).getText();
    }
    private static boolean hasRoom(ChatClient c, String name) throws Exception {
        DefaultListModel<?> rooms = (DefaultListModel<?>) field(c, "roomModel");
        for (int i = 0; i < rooms.size(); i++)
            if (((ChatClient.RoomItem) rooms.get(i)).name.equals(name)) return true;
        return false;
    }
    private static void autoClosed(ChatClient c, String creator, int total, int choice) throws Exception {
        waitFor(() -> {
            VoteState s = state(c);
            ConversationView view = (ConversationView) field(c, "chatView");
            List<?> messages = (List<?>) field(view.timeline, "messages");
            return s.current != null && !s.current.open() && s.current.creator().equals(creator)
                    && s.current.total() == total && s.myChoice == choice && s.canCreate()
                    && messages.stream().map(MessageBubble.class::cast).anyMatch(m -> m.notice
                        && m.body.contains("투표를 만든 " + creator + "님이 나가서 투표가 끝났습니다."));
        }, creator + " departure shows notice and final tally " + total + ", choice " + choice);
        edt(() -> {
            VotePanel p = ((ConversationView) field(c, "chatView")).votePanel;
            check(((JTextArea) field(p, "heading")).getText().contains("최종 결과")
                    && !p.cast.isEnabled() && !p.end.isEnabled()
                    && ((JButton) field(c, "createVoteButton")).isEnabled(), "closed controls allow only creation");
            JPanel rows = (JPanel) field(p, "choices");
            for (int i = 0; i < rows.getComponentCount(); i++) {
                JRadioButton radio = (JRadioButton) ((JPanel) rows.getComponent(i)).getComponent(0);
                check(!radio.isEnabled() && radio.isSelected() == (choice == i + 1), "closed choice " + (i + 1));
            }
            return null;
        });
    }
    private static void expectInvalid(String question, List<String> options) {
        try { VoteState.createMessage(question, options); throw new AssertionError("invalid input accepted"); }
        catch (IllegalArgumentException expected) { check(true, "invalid create input rejected: " + expected.getMessage()); }
    }

    private static void stateScenarios() throws Exception {
        edt(() -> {
            String valid = VoteState.createMessage("  질문  ", List.of(" 가 ", "나"));
            check(valid.equals("VOTE_CREATE|질문|가|나"), "trim and field separators");
            for (String q : List.of("", "  ", "가".repeat(51), "질|문")) expectInvalid(q, List.of("가", "나"));
            for (List<String> options : List.of(List.of("가"), List.of("1", "2", "3", "4", "5", "6"),
                    List.of(" ", "나"), List.of("가", " 가 "), List.of("가:나", "다"), List.of("가|나", "다"),
                    List.of("가".repeat(21), "나"))) expectInvalid("질문", options);
            check(VoteState.createMessage("가".repeat(50), List.of("가".repeat(20), "나", "다", "라", "마")).startsWith("VOTE_CREATE|"),
                    "50/20 character and five option boundaries");
            VoteState s = new VoteState(); s.begin(VoteState.Pending.CREATE);
            check(s.current == null && !s.canCreate(), "creation stays pending without fake card");
            s.receiveVote("VOTE|OPEN|나|질문|가:0|나:0", "나");
            check(s.pending == VoteState.Pending.NONE && !s.canCreate(), "own creation acknowledged");
            s.begin(VoteState.Pending.CAST);
            s.receiveVote("VOTE|OPEN|나|질문|가:1|나:0", "나");
            check(s.myChoice == 0 && s.pending == VoteState.Pending.CAST, "VOTE alone never confirms own vote");
            s.receiveVoted("VOTED|1");
            s.receiveVote("VOTE|OPEN|나|질문|가:1|나:1", "나");
            check(s.myChoice == 1 && !s.canCast(), "other voter's aggregate keeps my choice");
            s.begin(VoteState.Pending.END); s.fail("서버 거부");
            check(s.canEnd("나") && s.myChoice == 1 && s.notice.equals("서버 거부"), "failure releases pending but retains state");
            s.receiveVote("VOTE|CLOSED|나|질문|가:1|나:1", "나");
            check(s.canCreate() && !s.canCast(), "closed permits new creation only");
            s.receiveVote("VOTE|OPEN|나|질문|가:0|나:0", "나");
            check(s.myChoice == 0 && s.canCast(), "identical question/options after CLOSED is a new vote");
            VoteState.Snapshot before = s.current;
            for (String bad : List.of("VOTE|BAD|나|질문|가:0|나:0", "VOTE|OPEN|나|질문|가:x|나:0", "VOTE|OPEN|나|질문|가:-1|나:0")) {
                try { s.receiveVote(bad, "나"); throw new AssertionError("bad response accepted"); }
                catch (IllegalArgumentException expected) { check(s.current == before, "malformed response preserves snapshot"); }
            }
            s.reset(); s.begin(VoteState.Pending.CREATE);
            s.receiveVote("VOTE|OPEN|다른사람|질문|가:0|나:0", "나");
            check(s.pending == VoteState.Pending.CREATE, "competing creation waits for own failure");
            s.fail("이미 진행 중인 투표가 있습니다.");
            check(!s.canCreate() && s.canCast(), "creation failure retains winning vote");
            s.reset(); check(s.current == null && s.myChoice == 0 && s.pending == VoteState.Pending.NONE, "reset clears all vote state");
            return null;
        });
    }

    private static void capture(ChatClient c, String name) throws Exception {
        edt(() -> {
            c.validate(); Container content = c.getContentPane();
            BufferedImage image = new BufferedImage(content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics(); content.paint(g); g.dispose();
            ImageIO.write(image, "png", Path.of("out/vote-check/" + name + ".png").toFile()); return null;
        });
    }

    private interface DialogAction { void run(JDialog dialog) throws Exception; }
    private static void modal(ChatClient owner, String title, String method, DialogAction action) throws Exception {
        edt(() -> {
            java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
            Timer timer = new Timer(50, e -> {
                for (Window window : owner.getOwnedWindows()) {
                    if (window instanceof JDialog dialog && dialog.isShowing() && dialog.getTitle().equals(title)) {
                        ((Timer) e.getSource()).stop();
                        try { action.run(dialog); }
                        catch (Throwable ex) { failure.set(ex); dialog.dispose(); }
                    }
                }
            });
            timer.start();
            try { call(owner, method); }
            finally { timer.stop(); }
            if (failure.get() != null) throw new AssertionError("dialog automation", failure.get());
            return null;
        });
    }
    private static JOptionPane optionPane(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JOptionPane pane) return pane;
            if (child instanceof Container container) {
                JOptionPane pane = optionPane(container); if (pane != null) return pane;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static void createThroughDialog(ChatClient owner) throws Exception {
        modal(owner, "투표 만들기", "promptCreateVote", dialog -> {
            JButton add = (JButton) field(dialog, "add"), remove = (JButton) field(dialog, "remove");
            check(!remove.isEnabled(), "dialog starts with minimum two options");
            add.doClick(); add.doClick(); add.doClick();
            check(!add.isEnabled(), "dialog caps options at five");
            remove.doClick(); remove.doClick(); remove.doClick();
            check(!remove.isEnabled(), "dialog removal stops at two");
            JTextField question = (JTextField) field(dialog, "question");
            List<JTextField> options = (List<JTextField>) field(dialog, "options");
            question.setText("잘못된|질문"); options.get(0).setText("첫째"); options.get(1).setText("둘째");
            dialog.getRootPane().getDefaultButton().doClick();
            check(dialog.isShowing() && !((JTextArea) field(dialog, "error")).getText().isEmpty(), "invalid dialog input stays open with reason");
            check(state(owner).current == null, "invalid dialog does not create a vote");
            question.setText("  점심 메뉴  ");
            dialog.getRootPane().getDefaultButton().doClick();
        });
        waitFor(() -> state(owner).current != null && state(owner).current.question().equals("점심 메뉴"), "dialog request reaches real server");
    }

    private static void requestRaces(ChatClient a, ChatClient b) throws Exception {
        create(a, "경합");
        waitFor(() -> state(b).canCast(), "ready to race cast against departure");
        // 한 EDT 작업 안에서 보내 수신 콜백이 실행되기 전에 요청 대기를 확인한다.
        edt(() -> {
            call(b, "castVote", new Class<?>[]{int.class}, 1);
            call(a, "requestRoomChange", new Class<?>[]{String.class}, "ROOM_CREATE|임시");
            check(state(b).pending == VoteState.Pending.CAST, "cast pending during creator move");
            return null;
        });
        waitFor(() -> field(a, "currentRoom").equals("임시") && hasRoom(b, "임시")
                && state(b).canCreate() && ((JButton) field(b, "createVoteButton")).isEnabled(),
                "cast resolved after automatic close");
        edt(() -> {
            VoteState s = state(b);
            check((s.current.total() == 1 && s.myChoice == 1) || (s.current.total() == 0 && s.myChoice == 0),
                    "only accepted cast counted");
            call(a, "createVote", new Class<?>[]{String.class}, "VOTE_CREATE|이동|가|나");
            check(state(a).pending == VoteState.Pending.CREATE, "creation pending before room change");
            call(a, "requestRoomChange", new Class<?>[]{String.class}, "ROOM_JOIN|투표방");
            return null;
        });
        waitFor(() -> !hasRoom(b, "임시") && hasRoom(b, "로비") && field(a, "currentRoom").equals("투표방")
                && state(a).current != null && state(a).current.question().equals("경합")
                && state(a).canCreate() && state(a).myChoice == 0, "empty room removed, lobby retained, creation cleared");
        create(b, "경합");
        waitFor(() -> state(a).canCast() && state(b).myChoice == 0, "new vote resets racing choice");
        edt(() -> {
            call(b, "endVote");
            check(state(b).pending == VoteState.Pending.END, "end pending before move");
            call(b, "requestRoomChange", new Class<?>[]{String.class}, "ROOM_LEAVE");
            return null;
        });
        waitFor(() -> field(b, "currentRoom").equals("로비") && state(b).current != null
                && state(b).current.question().equals("로비 투표") && state(b).canCreate()
                && state(a).canCreate() && ((JButton) field(b, "createVoteButton")).isEnabled(),
                "end and move release controls in both rooms");
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("out/vote-check"));
        edt(() -> { UiTheme.install(); return null; });
        stateScenarios();
        ChatServer server = new ChatServer(0);
        int port = server.start();
        try {
            ChatClient a = connect("생성자", port), b = connect("참여자", port), c = connect("다른방", port), d = connect("늦은입장", port);
            move(a, "ROOM_CREATE|투표방", "투표방"); move(b, "ROOM_JOIN|투표방", "투표방");
            move(c, "ROOM_CREATE|별도방", "별도방");
            raw(a, "CHAT|방한정"); raw(a, "EMOJI|smile");
            waitFor(() -> ((ConversationLog) field(b, "conversation")).snapshot().contains("[이모티콘: smile]")
                    && ((ConversationLog) field(b, "conversation")).snapshot().contains("방한정"), "room receives chat and emoji");
            raw(c, "CHAT|확인");
            waitFor(() -> ((ConversationLog) field(c, "conversation")).snapshot().contains("확인"), "other room echo");
            edt(() -> {
                String other = ((ConversationLog) field(c, "conversation")).snapshot();
                check(!other.contains("방한정") && !other.contains("smile"), "chat and emoji isolated");
                return null;
            });
            createThroughDialog(a);
            waitFor(() -> state(b).current != null, "same room receives creation");
            edt(() -> { check(state(c).current == null && state(d).current == null, "other room and lobby isolated");
                check(!((JButton) field(b, "createVoteButton")).isEnabled(), "open vote disables creation menu");
                ConversationView v = (ConversationView) field(b, "chatView");
                check(!v.votePanel.end.isEnabled(), "noncreator end disabled"); return null; });
            refused(b, "VOTE_CREATE|중복|가|나", "이미 진행 중인 투표가 있습니다.");
            refused(b, "VOTE_END", "투표를 만든 사람만 끝낼 수 있습니다.");
            refused(b, "VOTE_CAST|0", "없는 선택지입니다.");
            cast(b, 2);
            waitFor(() -> state(a).current.total() == 1, "aggregate reaches creator");
            refused(b, "VOTE_CAST|1", "이미 투표했습니다.");
            edt(() -> { check(state(b).myChoice == 2, "duplicate rejection keeps confirmed selection"); call(b, "showRooms"); return null; });
            cast(a, 1);
            waitFor(() -> state(b).current.total() == 2 && state(b).myChoice == 2, "room list still receives votes");
            edt(() -> { call(b, "showConversation"); check(((ConversationView) field(b, "chatView")).isShowing(), "return to conversation"); return null; });
            move(d, "ROOM_JOIN|투표방", "투표방");
            waitFor(() -> state(d).current != null && state(d).current.total() == 2, "late entry sees OPEN aggregate");
            edt(() -> { call(b, "requestRoomChange", new Class<?>[]{String.class}, "ROOM_JOIN|없는방"); return null; });
            waitFor(() -> !(Boolean) field(b, "roomRequestPending"), "failed room move finishes");
            edt(() -> { check(state(b).myChoice == 2 && state(b).current.total() == 2, "failed move retains vote"); return null; });
            move(b, "ROOM_LEAVE", "로비");
            edt(() -> { check(state(b).current == null && state(b).myChoice == 0, "approved move clears old room vote"); return null; });
            move(b, "ROOM_JOIN|투표방", "투표방");
            waitFor(() -> state(b).myChoice == 2, "reentry restores VOTED");
            edt(() -> { call(b, "disconnect"); check(state(b).current == null, "disconnect clears vote"); return null; });
            waitFor(() -> ((DefaultListModel<?>) field(a, "memberModel")).size() == 2, "server observes disconnect");
            waitFor(() -> state(a).current.open() && state(a).current.total() == 2, "noncreator exit preserves vote");
            edt(() -> { call(b, "connectToServer"); return null; });
            waitFor(() -> field(b, "currentRoom").equals("로비"), "same nickname reconnects");
            move(b, "ROOM_JOIN|투표방", "투표방"); waitFor(() -> state(b).myChoice == 2, "reconnect restores prior choice");
            modal(a, "투표 끝내기", "confirmEndVote", dialog -> optionPane(dialog).setValue(JOptionPane.NO_OPTION));
            edt(() -> { check(state(a).current.open() && state(a).pending == VoteState.Pending.NONE, "cancel ending sends nothing"); return null; });
            modal(a, "투표 끝내기", "confirmEndVote", dialog -> optionPane(dialog).setValue(JOptionPane.YES_OPTION));
            waitFor(() -> !state(b).current.open(), "CLOSED propagated");
            refused(d, "VOTE_CAST|1", "진행 중인 투표가 없습니다.");
            move(c, "ROOM_JOIN|투표방", "투표방");
            waitFor(() -> state(c).current != null && !state(c).current.open() && state(c).current.total() == 2, "late entry sees CLOSED result");
            create(a, "점심 메뉴");
            waitFor(() -> state(b).myChoice == 0 && state(b).current.open() && state(b).current.total() == 0, "same text new vote resets old choice");
            // 여러 연결에서 함께 보내고 각 GUI 수신기가 최종 집계와 본인 선택을 반영하는지 확인한다.
            edt(() -> {
                call(b, "castVote", new Class<?>[]{int.class}, 1);
                call(c, "castVote", new Class<?>[]{int.class}, 2);
                call(d, "castVote", new Class<?>[]{int.class}, 1);
                return null;
            });
            waitFor(() -> state(a).current.total() == 3 && state(a).current.equals(state(b).current)
                    && state(a).current.equals(state(c).current) && state(a).current.equals(state(d).current)
                    && state(b).myChoice == 1 && state(c).myChoice == 2 && state(d).myChoice == 1,
                    "concurrent clients converge with individual choices");
            move(a, "ROOM_LEAVE", "로비");
            autoClosed(b, "생성자", 3, 1);
            autoClosed(c, "생성자", 3, 2);
            refused(b, "VOTE_END", "진행 중인 투표가 없습니다.");
            create(a, "로비 투표");
            edt(() -> { check(state(b).current.question().equals("점심 메뉴"), "independent room votes"); return null; });
            move(a, "ROOM_JOIN|투표방", "투표방");
            waitFor(() -> state(a).current != null && !state(a).current.open() && state(a).current.total() == 3
                    && state(a).current.question().equals("점심 메뉴"), "creator returns to closed vote");
            create(b, "점심 메뉴");
            waitFor(() -> state(a).canCast() && state(b).myChoice == 0 && state(c).canCast()
                    && state(a).current.creator().equals("참여자"), "remaining member creates fresh vote with no stale choice");
            // 실제 투표 버튼: 라디오 2번을 누른 뒤 전송.
            edt(() -> {
                VotePanel panel = ((ConversationView) field(a, "chatView")).votePanel;
                JPanel rows = (JPanel) field(panel, "choices");
                ((JRadioButton) ((JPanel) rows.getComponent(1)).getComponent(0)).doClick();
                panel.cast.doClick(); return null;
            });
            waitFor(() -> state(a).myChoice == 2 && state(b).current.total() == 1, "radio + vote button sends 1-based number");
            raw(a, "CHAT|투표 중에도 채팅"); raw(b, "EMOJI|smile");
            waitFor(() -> ((ConversationLog) field(a, "conversation")).snapshot().contains("[이모티콘: smile]"), "chat and emoji still arrive");
            edt(() -> {
                String log = ((ConversationLog) field(a, "conversation")).snapshot();
                check(log.contains("투표 중에도 채팅") && !log.contains("점심 메뉴") && !log.contains("VOTED"), "conversation log excludes votes");
                Path saved = Path.of("out/vote-check/vote-chat.txt");
                ConversationLog.write(saved, log, Files.exists(saved));
                check(Files.readString(saved).equals(log), "saved UTF-8 log matches current conversation");
                call(a, "showConversation"); return null;
            });
            capture(a, "vote-desktop");
            edt(() -> { a.setSize(340, 480); ((ConversationView) field(a, "chatView")).emojiToggle.doClick(); return null; });
            waitFor(() -> {
                ConversationView view = (ConversationView) field(a, "chatView");
                JScrollPane scroll = (JScrollPane) field(view, "voteScroll");
                return a.getWidth() == 340 && a.getHeight() == 480 && scroll.isShowing()
                        && scroll.getViewport().getHeight() >= 70 && view.timeline.getViewport().getHeight() >= 55
                        && scroll.getVerticalScrollBar().isShowing();
            }, "compact vote and chat both visible and vote scrollable");
            capture(a, "vote-compact");
            edt(() -> {
                JTextField input = (JTextField) field(a, "messageField");
                Rectangle bounds = SwingUtilities.convertRectangle(input.getParent(), input.getBounds(), a.getContentPane());
                check(input.getWidth() > 40 && bounds.y + bounds.height <= a.getContentPane().getHeight(), "compact vote + emoji keeps composer inside window");
                check(((JButton[]) field(a, "emojiButtons"))[7].isShowing(), "compact retains eight emoji choices"); return null;
            });
            // EXIT 없이 송신을 끊고, 서버의 연결 정리와 남은 사용자의 렌더링까지 확인한다.
            edt(() -> { ((java.net.Socket) field(b, "socket")).shutdownOutput(); return null; });
            autoClosed(a, "참여자", 1, 2);
            waitFor(() -> field(b, "socket") == null && status(b).contains("다시 접속"), "abrupt close without INFO");
            edt(() -> { call(b, "connectToServer"); return null; });
            waitFor(() -> field(b, "currentRoom").equals("로비") && state(b).current != null
                    && !state(b).current.open(), "empty lobby retained closed vote after reconnect");
            move(b, "ROOM_JOIN|투표방", "투표방");
            create(d, "정상 종료");
            waitFor(() -> state(a).canCast(), "new vote before normal EXIT");
            edt(() -> { call(d, "disconnect"); return null; });
            autoClosed(a, "늦은입장", 0, 0);
            requestRaces(a, b);
            server.stop();
            waitFor(() -> !(Boolean) field(a, "loggedIn") && !(Boolean) field(b, "loggedIn"), "server shutdown disconnects clients");
            waitFor(() -> status(a).equals("서버가 종료되어 연결이 끊어집니다.") && status(b).equals(status(a))
                    && status(c).equals(status(a)), "shutdown reason retained across screens");
            edt(() -> { check(state(a).current == null && state(b).myChoice == 0
                    && state(a).pending == VoteState.Pending.NONE && !(Boolean) field(a, "roomRequestPending")
                    && ((DefaultListModel<?>) field(a, "memberModel")).isEmpty()
                    && field(a, "currentRoom").equals(""), "server shutdown clears session"); return null; });
            server = new ChatServer(port); server.start();
            edt(() -> { call(a, "connectToServer"); return null; });
            waitFor(() -> field(a, "currentRoom").equals("로비"), "reconnect after server restart");
            edt(() -> { check(state(a).current == null, "restart has no stale vote"); return null; });
            edt(() -> {
                a.setSize(430, 800);
                call(a, "showConversation");
                call(a, "createVote", new Class<?>[]{String.class}, VoteState.createMessage("긴질문".repeat(16),
                        List.of("긴선택지".repeat(4) + "일", "긴선택지".repeat(4) + "이", "긴선택지".repeat(4) + "삼",
                                "긴선택지".repeat(4) + "사", "긴선택지".repeat(4) + "오")));
                return null;
            });
            waitFor(() -> state(a).current != null && state(a).current.options().size() == 5, "five long options and long question");
            capture(a, "vote-long");
            edt(() -> {
                ConversationView view = (ConversationView) field(a, "chatView");
                JScrollPane scroll = (JScrollPane) field(view, "voteScroll");
                scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
                check(view.votePanel.end.isEnabled(), "long vote end action remains enabled and scrollable");
                return null;
            });
            capture(a, "vote-long-bottom");
        } finally {
            for (ChatClient client : clients) edt(() -> { call(client, "disconnect"); client.dispose(); return null; });
            server.stop();
        }
        System.out.println("PASS " + checks + " vote checks");
    }
}
