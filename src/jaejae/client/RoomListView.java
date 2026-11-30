package jaejae.client;

import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class RoomListView extends JPanel {
    private String currentRoom = "";
    private final JList<ChatClient.RoomItem> list;
    private final JLabel account = new JLabel();

    RoomListView(JList<ChatClient.RoomItem> list, JButton create, JButton refresh,
                 Runnable openRoom, Runnable disconnect) {
        super(new BorderLayout(0, 16));
        this.list = list;
        setBackground(UiTheme.SOFT);
        setBorder(new EmptyBorder(16, 16, 12, 16));
        JPanel header = UiTheme.panel(new BorderLayout(8, 12), UiTheme.SOFT);
        JPanel titleBlock = UiTheme.panel(new GridLayout(2, 1, 0, 4), UiTheme.SOFT);
        JLabel title = new JLabel("재재 채팅"); title.setFont(UiTheme.font(22, true));
        account.setForeground(UiTheme.MUTED);
        titleBlock.add(title); titleBlock.add(account);
        header.add(titleBlock);
        create.setText("＋ 새 방");
        header.add(create, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        list.setBackground(Color.WHITE);
        list.setFixedCellHeight(76);
        list.setCellRenderer((items, value, index, selected, focus) -> new RoomCell(value, selected, focus));
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (!list.isEnabled() || !SwingUtilities.isLeftMouseButton(e)) return;
                int index = list.locationToIndex(e.getPoint());
                if (index >= 0 && list.getCellBounds(index, index).contains(e.getPoint())) openRoom.run();
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "open-room");
        list.getActionMap().put("open-room", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { openRoom.run(); }
        });
        list.getAccessibleContext().setAccessibleName("채팅방 목록. 선택 후 Enter로 입장");
        JPanel content = UiTheme.roundedPanel(new BorderLayout(), Color.WHITE, 28);
        JLabel caption = new JLabel("채팅방"); caption.setFont(UiTheme.font(16, true));
        caption.setBorder(new EmptyBorder(16, 12, 12, 12));
        content.add(caption, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(list); scroll.setBorder(null);
        UiTheme.scroll(scroll);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        content.add(scroll);
        add(content);
        JPanel footer = UiTheme.panel(new BorderLayout(8, 0), UiTheme.SOFT);
        footer.add(refresh, BorderLayout.WEST);
        JButton exit = UiTheme.button("접속 종료", false);
        exit.addActionListener(e -> disconnect.run());
        footer.add(exit, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
    }

    void setSession(String nickname, String room) {
        account.setText(nickname);
        account.setToolTipText(nickname);
        currentRoom = room;
        list.repaint();
    }

    private final class RoomCell extends JComponent {
        private final ChatClient.RoomItem room;
        private final boolean selected, focused;
        RoomCell(ChatClient.RoomItem room, boolean selected, boolean focused) {
            this.room = room; this.selected = selected; this.focused = focused;
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create(); UiTheme.quality(g);
            boolean current = room.name.equals(currentRoom);
            g.setColor(selected ? UiTheme.QUOTE : Color.WHITE); g.fillRect(0, 0, getWidth(), getHeight());
            if (current) { g.setColor(UiTheme.BLUE); g.fillRoundRect(0, 12, 4, 52, 4, 4); }
            g.setColor(UiTheme.avatarColor(room.name)); g.fillOval(12, 14, 48, 48);
            g.setFont(UiTheme.font(20, true)); g.setColor(Color.WHITE);
            String initial = room.name.isEmpty() ? "#" : room.name.substring(0, room.name.offsetByCodePoints(0, 1));
            g.drawString(initial, 36 - g.getFontMetrics().stringWidth(initial) / 2, 46);
            g.setFont(UiTheme.font(16, true)); g.setColor(UiTheme.TEXT);
            g.drawString(UiTheme.fit(room.name, g.getFontMetrics(), Math.max(20, getWidth() - 88)), 72, 33);
            g.setFont(UiTheme.font(13, false)); g.setColor(current ? UiTheme.BLUE : UiTheme.MUTED);
            g.drawString(room.count + "명" + (current ? "  ·  현재 접속한 방" : ""), 72, 55);
            g.setColor(UiTheme.SOFT); g.drawLine(72, 75, getWidth() - 12, 75);
            if (focused) { g.setColor(UiTheme.BLUE); g.drawRect(1, 1, getWidth() - 3, getHeight() - 3); }
            g.dispose();
        }
    }
}
