package jaejae.client;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/** One current-room timeline, retained when navigating to the room list. */
final class MessageTimeline extends JScrollPane {
    private final Canvas canvas = new Canvas();
    private final List<MessageBubble> messages = new ArrayList<>();
    private long revision;
    private boolean updating;
    private boolean follow = true;

    MessageTimeline() {
        setViewportView(canvas);
        setBorder(null); setHorizontalScrollBarPolicy(HORIZONTAL_SCROLLBAR_NEVER);
        UiTheme.scroll(this);
        getVerticalScrollBar().setUnitIncrement(24);
        getVerticalScrollBar().addAdjustmentListener(e -> {
            if (!updating) follow = atBottom();
        });
        getViewport().setBackground(Color.WHITE);
    }

    private boolean atBottom() {
        var bar = getVerticalScrollBar();
        return bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 24;
    }

    void append(MessageBubble message) {
        boolean scroll = follow;
        Point position = getViewport().getViewPosition();
        messages.add(message);
        settle(scroll, position);
    }

    void clearMessages() {
        messages.clear(); follow = true;
        settle(true, new Point());
    }

    void restoreView() { settle(follow, getViewport().getViewPosition()); }

    private void settle(boolean scroll, Point position) {
        long token = ++revision;
        updating = true;
        canvas.revalidate(); canvas.repaint();
        SwingUtilities.invokeLater(() -> {
            if (token != revision) return;
            doLayout();
            Dimension extent = getViewport().getExtentSize();
            int height = canvas.getPreferredSize().height;
            canvas.setSize(Math.max(1, extent.width), Math.max(extent.height, height));
            int bottom = Math.max(0, height - extent.height);
            getViewport().setViewPosition(new Point(0, scroll ? bottom : Math.min(position.y, bottom)));
            follow = scroll;
            updating = false;
        });
    }

    private final class Canvas extends JComponent implements Scrollable {
        Canvas() { setOpaque(true); setBackground(Color.WHITE); }
        @Override public Dimension getPreferredSize() {
            int width = Math.max(160, getViewport().getExtentSize().width);
            int height = 16;
            for (MessageBubble m : messages) height += m.measure(width);
            return new Dimension(width, height);
        }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create(); UiTheme.quality(g);
            g.setColor(Color.WHITE); g.fillRect(0, 0, getWidth(), getHeight());
            if (messages.isEmpty()) {
                g.setFont(UiTheme.font(13, false)); g.setColor(UiTheme.MUTED);
                String text = "이 방에서 대화를 시작해 보세요";
                g.drawString(text, Math.max(12, (getWidth() - g.getFontMetrics().stringWidth(text)) / 2), 48);
            }
            int y = 8;
            Rectangle clip = g.getClipBounds();
            for (MessageBubble m : messages) {
                int height = m.measure(getWidth());
                if (y + height >= clip.y && y <= clip.y + clip.height) m.paint(g, getWidth(), y);
                y += height;
            }
            g.dispose();
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(390, 520); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return Math.max(24, r.height - 24); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
