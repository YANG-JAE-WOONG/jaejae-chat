package jaejae.client;

import java.awt.*;
import java.awt.font.*;
import java.text.AttributedString;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import javax.swing.ImageIcon;

/** Measured text layout handles Korean, explicit newlines and long unbroken words. */
final class MessageBubble {
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    final String sender, body;
    final boolean mine, notice;
    private final ImageIcon emoji;
    private final String time;
    private final List<TextLayout> lines = new ArrayList<>();
    private int measuredWidth = -1, bubbleWidth, height;

    MessageBubble(String sender, String body, boolean mine, ImageIcon emoji, LocalDateTime at) {
        this.sender = sender; this.body = body; this.mine = mine; this.emoji = emoji;
        notice = at == null; time = at == null ? "" : TIME.format(at);
    }

    int measure(int width) {
        if (width == measuredWidth) return height;
        measuredWidth = width;
        int available = Math.max(40, Math.min(420, width - (notice ? 40 : 76)));
        lines.clear();
        float widest = 0;
        if (emoji == null) {
            for (String paragraph : body.split("\n", -1)) {
                AttributedString text = new AttributedString(paragraph.isEmpty() ? " " : paragraph);
                text.addAttribute(TextAttribute.FONT, UiTheme.font(notice ? 12 : 14, false));
                LineBreakMeasurer measurer = new LineBreakMeasurer(text.getIterator(), FRC);
                while (measurer.getPosition() < text.getIterator().getEndIndex()) {
                    TextLayout line = measurer.nextLayout(available);
                    lines.add(line); widest = Math.max(widest, line.getAdvance());
                }
            }
        } else widest = emoji.getIconWidth();
        if (!notice) widest = Math.max(widest, Math.min(available,
                (float) UiTheme.font(13, true).getStringBounds(sender, FRC).getWidth() + 48));
        bubbleWidth = Math.min(available + 24, Math.max(64, (int) Math.ceil(widest) + 24));
        height = notice ? lines.size() * 18 + 20 : (emoji == null ? lines.size() * 22 : emoji.getIconHeight() + 8) + 60;
        return height;
    }

    void paint(Graphics2D g, int width, int y) {
        measure(width);
        int x = notice ? (width - bubbleWidth) / 2 : mine ? width - bubbleWidth - 12 : 12;
        g.setColor(notice ? UiTheme.WEAK : mine ? UiTheme.QUOTE : UiTheme.WEAK);
        g.fillRoundRect(x, y + 4, bubbleWidth, height - 12, notice ? 22 : 16, notice ? 22 : 16);
        if (!notice) {
            Polygon tail = mine ? new Polygon(new int[]{x + bubbleWidth - 8, x + bubbleWidth + 3, x + bubbleWidth - 2},
                    new int[]{y + height - 24, y + height - 8, y + height - 10}, 3)
                    : new Polygon(new int[]{x + 8, x - 3, x + 2},
                    new int[]{y + height - 24, y + height - 8, y + height - 10}, 3);
            g.fillPolygon(tail);
            g.setFont(UiTheme.font(13, true));
            g.setColor(mine ? UiTheme.BLUE : UiTheme.avatarColor(sender));
            g.drawString(UiTheme.fit(sender, g.getFontMetrics(), bubbleWidth - 24), x + 12, y + 23);
        }
        int textY = y + (notice ? 20 : 45);
        g.setColor(notice ? UiTheme.MUTED : UiTheme.TEXT);
        if (emoji != null) emoji.paintIcon(null, g, x + 12, y + 32);
        else for (TextLayout line : lines) { line.draw(g, x + 12, textY); textY += notice ? 18 : 22; }
        if (!notice) {
            g.setFont(UiTheme.font(11, false)); g.setColor(UiTheme.MUTED);
            g.drawString(time, x + bubbleWidth - 12 - g.getFontMetrics().stringWidth(time), y + height - 18);
        }
    }
}
