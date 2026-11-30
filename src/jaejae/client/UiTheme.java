package jaejae.client;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Figma light theme tokens. Korean text uses the Windows system font. */
final class UiTheme {
    static final Color BLUE = new Color(0x0087FD);
    static final Color TEXT = new Color(0x171717);
    static final Color MUTED = new Color(0x5C5C5C);
    static final Color SOFT = new Color(0xEBEBEB);
    static final Color WEAK = new Color(0xF7F7F7);
    static final Color KEYBOARD = new Color(0xE6E9ED);
    static final Color QUOTE = new Color(0xECF4F7);
    static final Color[] AVATARS = {new Color(0x986ECD), new Color(0x3E99B6),
            new Color(0x0087FD), new Color(0xB16D49), new Color(0x598744)};

    static Font font(int size, boolean bold) {
        return new Font("Malgun Gothic", bold ? Font.BOLD : Font.PLAIN, size);
    }

    static void install() {
        for (Object key : UIManager.getDefaults().keySet().toArray()) {
            if (key.toString().endsWith(".font")) UIManager.put(key, font(14, false));
        }
        UIManager.put("Panel.background", Color.WHITE);
        UIManager.put("Label.foreground", TEXT);
    }

    static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    static ImageIcon asset(String name) {
        var url = UiTheme.class.getResource("/jaejae/client/images/ui/" + name + ".png");
        return url == null ? null : new ImageIcon(url);
    }

    static JButton button(String text, boolean primary) {
        JButton b = new JButton(text) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                quality(g);
                g.setColor(!isEnabled() ? SOFT : primary ? BLUE
                        : getModel().isRollover() || getModel().isPressed() ? SOFT : getBackground());
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 24, 24);
                if (isFocusOwner()) {
                    g.setColor(BLUE);
                    g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 22, 22);
                }
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setBorder(new EmptyBorder(9, 12, 9, 12));
        b.setFocusPainted(false);
        b.setBackground(Color.WHITE);
        b.setForeground(primary ? Color.WHITE : BLUE);
        b.setFont(font(14, false));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setMinimumSize(new Dimension(42, 42));
        return b;
    }

    static void field(JTextField field) {
        field.setFont(font(16, false));
        field.setForeground(TEXT);
        field.setBackground(WEAK);
        field.setBorder(new EmptyBorder(10, 12, 10, 12));
        field.setMinimumSize(new Dimension(20, 42));
    }

    static final class Input extends JTextField {
        Input() { this(""); }
        Input(String text) { super(text); setOpaque(false); }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create(); quality(g);
            g.setColor(getBackground()); g.fillRoundRect(0, 0, getWidth(), getHeight(), 28, 28);
            g.setColor(isFocusOwner() ? BLUE : SOFT);
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 28, 28);
            g.dispose(); super.paintComponent(graphics);
        }
    }

    static JPanel roundedPanel(LayoutManager layout, Color color, int radius) {
        JPanel panel = new JPanel(layout) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create(); quality(g);
                g.setColor(color); g.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius); g.dispose();
            }
        };
        panel.setOpaque(false); return panel;
    }

    static void scroll(JScrollPane scroll) {
        JScrollBar bar = scroll.getVerticalScrollBar();
        bar.setPreferredSize(new Dimension(8, 0));
        bar.setUI(new javax.swing.plaf.basic.BasicScrollBarUI() {
            @Override protected void configureScrollBarColors() { thumbColor = new Color(0xD1D1D1); trackColor = Color.WHITE; }
            @Override protected JButton createDecreaseButton(int orientation) { return emptyButton(); }
            @Override protected JButton createIncreaseButton(int orientation) { return emptyButton(); }
            private JButton emptyButton() {
                JButton button = new JButton(); button.setPreferredSize(new Dimension()); return button;
            }
            @Override protected void paintThumb(Graphics graphics, JComponent component, Rectangle bounds) {
                Graphics2D g = (Graphics2D) graphics.create(); quality(g); g.setColor(thumbColor);
                g.fillRoundRect(bounds.x + 1, bounds.y, bounds.width - 2, bounds.height, 6, 6); g.dispose();
            }
        });
    }

    static Icon menuIcon() {
        return new Icon() {
            public int getIconWidth() { return 24; }
            public int getIconHeight() { return 24; }
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create(); quality(g); g.setColor(BLUE);
                for (int i = 0; i < 3; i++) g.fillOval(x + 2 + i * 8, y + 10, 4, 4);
                g.dispose();
            }
        };
    }

    static JPanel panel(LayoutManager layout, Color color) {
        JPanel p = new JPanel(layout);
        p.setBackground(color);
        return p;
    }

    static Color avatarColor(String name) { return AVATARS[Math.floorMod(name.hashCode(), AVATARS.length)]; }

    static String fit(String text, FontMetrics fm, int width) {
        if (fm.stringWidth(text) <= width) return text;
        while (!text.isEmpty() && fm.stringWidth(text + "…") > width) {
            text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        }
        return text + "…";
    }
}
