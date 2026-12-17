package jaejae.client;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class ConversationView extends JPanel {
    final MessageTimeline timeline = new MessageTimeline();
    final JButton membersButton = UiTheme.button("참여자 0명", false);
    final JButton emojiToggle = UiTheme.button("", false);
    final JButton backButton = UiTheme.button("목록", false);
    final JButton menuButton = UiTheme.button("", false);
    private final JPanel emojiPanel;
    final VotePanel votePanel;
    private final JScrollPane voteScroll;
    private final JSplitPane body;

    ConversationView(JLabel roomTitle, JTextField input, JButton send, JButton[] emojis, Runnable back,
                     Runnable members, JButton save, JButton leave, JButton exit, JButton createVote,
                     java.util.function.IntConsumer castVote, Runnable endVote) {
        super(new BorderLayout());
        setBackground(Color.WHITE);
        JPanel header = UiTheme.panel(new BorderLayout(4, 0), Color.WHITE);
        header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.SOFT),
                new EmptyBorder(4, 4, 4, 4)));
        backButton.setIcon(UiTheme.asset("back"));
        backButton.setToolTipText("현재 방을 유지하고 채팅방 목록 보기");
        backButton.addActionListener(e -> back.run());
        header.add(backButton, BorderLayout.WEST);
        roomTitle.setFont(UiTheme.font(16, true)); roomTitle.setHorizontalAlignment(SwingConstants.CENTER);
        roomTitle.setIcon(UiTheme.asset("hashtag"));
        JPanel title = UiTheme.panel(new BorderLayout(), Color.WHITE);
        title.setMinimumSize(new Dimension(0, 0));
        title.add(roomTitle);
        membersButton.setFont(UiTheme.font(12, false));
        membersButton.setBorder(new EmptyBorder(2, 4, 4, 4));
        membersButton.addActionListener(e -> members.run());
        title.add(membersButton, BorderLayout.SOUTH);
        header.add(title);
        menuButton.setIcon(UiTheme.menuIcon()); menuButton.setToolTipText("방 메뉴");
        menuButton.getAccessibleContext().setAccessibleName("방 메뉴");
        JPopupMenu menu = new JPopupMenu();
        menu.setLayout(new GridLayout(4, 1, 0, 4));
        for (JButton action : new JButton[]{createVote, save, leave, exit}) {
            menu.add(action);
            action.addActionListener(e -> menu.setVisible(false));
        }
        menuButton.addActionListener(e -> menu.show(menuButton,
                menuButton.getWidth() - menu.getPreferredSize().width, menuButton.getHeight()));
        header.add(menuButton, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        votePanel = new VotePanel(castVote, endVote);
        voteScroll = new JScrollPane(votePanel);
        UiTheme.scroll(voteScroll); voteScroll.setBorder(null);
        voteScroll.getViewport().setBackground(Color.WHITE);
        voteScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        // 최소 창에서 이모티콘을 펼쳐도 두 스크롤 영역이 모두 남도록 한다.
        voteScroll.setMinimumSize(new Dimension(0, 76));
        timeline.setMinimumSize(new Dimension(0, 64));
        body = new JSplitPane(JSplitPane.VERTICAL_SPLIT, voteScroll, timeline);
        body.setBorder(null); body.setResizeWeight(0.5); body.setContinuousLayout(true);
        voteScroll.setVisible(false); body.setDividerSize(0); body.setDividerLocation(0);
        add(body);
        JPanel footer = UiTheme.panel(new BorderLayout(0, 8), Color.WHITE);
        JPanel composer = UiTheme.panel(new BorderLayout(8, 0), Color.WHITE);
        composer.setBorder(new EmptyBorder(8, 8, 8, 8));
        emojiToggle.setIcon(UiTheme.asset("emoji"));
        emojiToggle.setPreferredSize(new Dimension(42, 42));
        emojiToggle.setToolTipText("이모티콘 선택 패널 열기/닫기");
        emojiToggle.getAccessibleContext().setAccessibleName("이모티콘 선택 패널 열기/닫기");
        composer.add(emojiToggle, BorderLayout.WEST);
        UiTheme.field(input);
        input.getAccessibleContext().setAccessibleName("메시지. Enter로 전송, 최대 500자");
        composer.add(input); composer.add(send, BorderLayout.EAST);
        footer.add(composer, BorderLayout.NORTH);
        emojiPanel = UiTheme.roundedPanel(new BorderLayout(0, 8), UiTheme.KEYBOARD, 27);
        emojiPanel.setBorder(new EmptyBorder(12, 12, 12, 12));
        JLabel label = new JLabel("이모티콘"); label.setForeground(UiTheme.MUTED);
        emojiPanel.add(label, BorderLayout.NORTH);
        JPanel grid = UiTheme.panel(new GridLayout(2, 4, 10, 5), UiTheme.KEYBOARD);
        for (JButton emoji : emojis) {
            emoji.setBackground(UiTheme.KEYBOARD);
            emoji.setPreferredSize(new Dimension(48, 50));
            grid.add(emoji);
        }
        emojiPanel.add(grid); emojiPanel.setVisible(false);
        footer.add(emojiPanel);
        emojiToggle.addActionListener(e -> {
            emojiPanel.setVisible(!emojiPanel.isVisible());
            revalidate(); timeline.restoreView();
        });
        add(footer, BorderLayout.SOUTH);
    }

    void reset() { emojiPanel.setVisible(false); timeline.clearMessages(); }

    void renderVote(VoteState state, String nickname, boolean ready) {
        boolean visible = state.current != null;
        boolean changed = voteScroll.isVisible() != visible;
        votePanel.render(state, nickname, ready);
        voteScroll.setVisible(visible); body.setDividerSize(visible ? 6 : 0);
        if (changed) {
            revalidate();
            SwingUtilities.invokeLater(() -> {
                body.setDividerLocation(voteScroll.isVisible()
                        ? Math.min(votePanel.getPreferredSize().height, body.getHeight() / 2) : 0);
                timeline.restoreView();
            });
        }
    }
}
