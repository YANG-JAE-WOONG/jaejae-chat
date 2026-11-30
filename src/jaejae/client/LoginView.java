package jaejae.client;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class LoginView extends JPanel {
    LoginView(JTextField name, JTextField host, JTextField port, JButton connect, JLabel status) {
        super(new BorderLayout());
        setBackground(UiTheme.SOFT);
        JPanel form = UiTheme.panel(new GridBagLayout(), Color.WHITE);
        form.setBorder(new EmptyBorder(32, 24, 32, 24));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 12, 0);
        JLabel title = new JLabel("재재 채팅");
        title.setFont(UiTheme.font(26, true));
        form.add(title, c);
        JLabel subtitle = new JLabel("대화를 시작하세요");
        subtitle.setForeground(UiTheme.MUTED);
        c.gridy = 1; form.add(subtitle, c);
        JTextField[] fields = {name, host, port};
        String[] labels = {"닉네임", "서버 주소", "포트"};
        for (int i = 0; i < fields.length; i++) {
            JLabel label = new JLabel(labels[i]);
            label.setLabelFor(fields[i]);
            c.gridy = 2 + i * 2; form.add(label, c);
            UiTheme.field(fields[i]);
            fields[i].getAccessibleContext().setAccessibleName(labels[i]);
            c.gridy++; form.add(fields[i], c);
        }
        c.gridy = 8; c.insets = new Insets(12, 0, 12, 0); form.add(connect, c);
        status.setFont(UiTheme.font(12, false));
        status.setForeground(UiTheme.MUTED);
        // A wrapping status mirrors the existing label, including connection errors.
        JTextArea help = new JTextArea(status.getText());
        help.setEditable(false); help.setFocusable(false); help.setLineWrap(true); help.setWrapStyleWord(true);
        help.setFont(UiTheme.font(12, false)); help.setForeground(UiTheme.MUTED);
        help.setRows(3);
        status.addPropertyChangeListener("text", e -> help.setText(status.getText()));
        c.gridy = 9; form.add(help, c);
        JPanel body = UiTheme.panel(new BorderLayout(), UiTheme.SOFT);
        body.setBorder(new EmptyBorder(24, 16, 24, 16));
        body.add(form, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(body);
        UiTheme.scroll(scroll);
        scroll.setBorder(null);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        add(scroll);
    }
}
