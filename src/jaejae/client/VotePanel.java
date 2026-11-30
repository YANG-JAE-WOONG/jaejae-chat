package jaejae.client;

import java.awt.*;
import java.util.function.IntConsumer;
import javax.swing.*;

/** 대화 기록과 별개인 현재 투표 한 개. 긴 질문/선택지는 줄바꿈하고 전체 영역은 스크롤한다. */
final class VotePanel extends JPanel implements Scrollable {
    private final JTextArea heading = text("");
    private final JTextArea status = text("");
    private final JPanel choices = UiTheme.panel(new GridLayout(0, 1, 0, 4), Color.WHITE);
    final JButton cast = UiTheme.button("투표하기", true);
    final JButton end = UiTheme.button("투표 끝내기", false);
    private ButtonGroup group = new ButtonGroup();
    private long generation = -1;
    private int selected;

    VotePanel(IntConsumer onCast, Runnable onEnd) {
        super(new BorderLayout(0, 8));
        setBackground(Color.WHITE);
        setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        heading.setFont(UiTheme.font(14, true));
        add(heading, BorderLayout.NORTH); add(choices);
        JPanel footer = UiTheme.panel(new BorderLayout(0, 6), Color.WHITE);
        footer.add(status, BorderLayout.NORTH);
        JPanel buttons = UiTheme.panel(new GridLayout(1, 2, 6, 0), Color.WHITE);
        buttons.add(cast); buttons.add(end); footer.add(buttons);
        add(footer, BorderLayout.SOUTH);
        cast.addActionListener(e -> onCast.accept(selected)); end.addActionListener(e -> onEnd.run());
    }

    static JTextArea text(String value) {
        JTextArea text = new JTextArea(value);
        text.setLineWrap(true); text.setWrapStyleWord(true); text.setEditable(false);
        text.setFocusable(false); text.setOpaque(false); text.setFont(UiTheme.font(12, false));
        text.setForeground(UiTheme.TEXT);
        return text;
    }

    void render(VoteState state, String nickname, boolean ready) {
        if (generation != state.generation) { selected = 0; generation = state.generation; }
        if (state.myChoice > 0) selected = state.myChoice;
        choices.removeAll(); group = new ButtonGroup();
        VoteState.Snapshot vote = state.current;
        if (vote == null) return;
        heading.setText(vote.question() + "\n" + vote.creator() + " · " + (vote.open() ? "진행 중" : "종료 · 최종 결과")
                + " · 총 " + vote.total() + "표");
        boolean choose = ready && state.canCast();
        for (int i = 0; i < vote.options().size(); i++) {
            int number = i + 1;
            JPanel row = UiTheme.panel(new BorderLayout(6, 0), Color.WHITE);
            JRadioButton radio = new JRadioButton(Integer.toString(number));
            radio.setOpaque(false); radio.setFont(UiTheme.font(13, false));
            radio.setSelected(selected == number); radio.setEnabled(choose); group.add(radio);
            String label = vote.options().get(i) + " · " + vote.counts().get(i) + "표"
                    + (state.myChoice == number ? " · 내 선택" : "");
            radio.getAccessibleContext().setAccessibleName(label);
            radio.addActionListener(e -> { selected = number; cast.setEnabled(choose); });
            row.add(radio, BorderLayout.WEST); row.add(text(label)); choices.add(row);
        }
        status.setText(!state.notice.isEmpty() ? state.notice : state.myChoice > 0
                ? "내 선택: " + state.myChoice + "번 · 투표 완료" : vote.open() ? "한 가지를 선택하세요." : "투표가 종료되었습니다.");
        cast.setEnabled(choose && selected > 0);
        end.setEnabled(ready && state.canEnd(nickname));
        revalidate(); repaint();
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(360, 220); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) { return 24; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) { return Math.max(24, r.height - 24); }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return false; }
}
