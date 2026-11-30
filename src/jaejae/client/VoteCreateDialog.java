package jaejae.client;

import java.awt.*;
import java.util.ArrayList;
import javax.swing.*;

/** 생성 요청만 준비한다. 실제 생성 성공은 서버의 VOTE를 받은 뒤 표시한다. */
final class VoteCreateDialog extends JDialog {
    private final JTextField question = new UiTheme.Input();
    private final java.util.List<JTextField> options = new ArrayList<>();
    private final JPanel rows = UiTheme.panel(new GridLayout(0, 1, 0, 6), Color.WHITE);
    private final JButton add = UiTheme.button("선택지 추가", false);
    private final JButton remove = UiTheme.button("마지막 삭제", false);
    private final JTextArea error = VotePanel.text("");
    private String result;

    private VoteCreateDialog(JFrame owner) {
        super(owner, "투표 만들기", true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel form = UiTheme.panel(new BorderLayout(8, 12), Color.WHITE);
        form.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel heading = UiTheme.panel(new BorderLayout(0, 6), Color.WHITE);
        heading.add(new JLabel("질문 (1~50자)"), BorderLayout.NORTH);
        UiTheme.field(question); question.getAccessibleContext().setAccessibleName("투표 질문");
        heading.add(question); form.add(heading, BorderLayout.NORTH);
        JPanel choices = UiTheme.panel(new BorderLayout(0, 8), Color.WHITE);
        choices.add(new JLabel("선택지 2~5개 (각 1~20자)"), BorderLayout.NORTH);
        choices.add(rows);
        JPanel actions = UiTheme.panel(new GridLayout(1, 2, 6, 0), Color.WHITE);
        actions.add(add); actions.add(remove); choices.add(actions, BorderLayout.SOUTH);
        form.add(choices);
        add.addActionListener(e -> addOption());
        remove.addActionListener(e -> {
            if (options.size() > 2) { rows.remove(options.remove(options.size() - 1)); refresh(); }
        });
        addOption(); addOption();
        JScrollPane scroll = new JScrollPane(form); UiTheme.scroll(scroll); scroll.setBorder(null);
        add(scroll);
        JPanel footer = UiTheme.panel(new BorderLayout(0, 6), Color.WHITE);
        footer.setBorder(BorderFactory.createEmptyBorder(8, 12, 12, 12));
        footer.add(error, BorderLayout.NORTH);
        JButton submit = UiTheme.button("만들기", true), cancel = UiTheme.button("취소", false);
        JPanel buttons = UiTheme.panel(new GridLayout(1, 2, 8, 0), Color.WHITE);
        buttons.add(cancel); buttons.add(submit); footer.add(buttons);
        add(footer, BorderLayout.SOUTH);
        cancel.addActionListener(e -> dispose());
        submit.addActionListener(e -> {
            try {
                result = VoteState.createMessage(question.getText(), options.stream().map(JTextField::getText).toList());
                dispose();
            } catch (IllegalArgumentException ex) { error.setText(ex.getMessage()); }
        });
        getRootPane().setDefaultButton(submit);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(Math.min(400, owner.getWidth()), Math.min(560, owner.getHeight()));
        setLocationRelativeTo(owner);
    }

    private void addOption() {
        if (options.size() >= 5) return;
        JTextField field = new UiTheme.Input(); UiTheme.field(field);
        field.getAccessibleContext().setAccessibleName("선택지 " + (options.size() + 1));
        field.setToolTipText("선택지 " + (options.size() + 1));
        options.add(field); rows.add(field); refresh();
    }

    private void refresh() {
        add.setEnabled(options.size() < 5); remove.setEnabled(options.size() > 2);
        rows.revalidate(); rows.repaint();
    }

    static String showDialog(JFrame owner) {
        VoteCreateDialog dialog = new VoteCreateDialog(owner);
        dialog.setVisible(true);
        return dialog.result;
    }
}
