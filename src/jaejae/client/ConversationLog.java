package jaejae.client;

import java.awt.Component;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;

/** EDT에서 관리하는 현재 방 수신 기록. 화면의 이미지 문서와 독립적이다. */
final class ConversationLog {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final StringBuilder entries = new StringBuilder();

    void add(LocalDateTime receivedAt, String room, String sender, String body) {
        entries.append('[').append(TIME.format(receivedAt)).append("] [방: ")
                .append(room).append("] ").append(sender).append(": ").append(body).append('\n');
    }

    void clear() {
        entries.setLength(0);
    }

    String snapshot() {
        return "# 현재 방 입장 이후 수신한 채팅·이모티콘\n# 시간: 이 클라이언트의 로컬 수신 시각 (서버 전송 시각 아님)\n"
                + entries;
    }

    void save(Component parent) {
        // 모달 창에서도 수신 이벤트는 처리된다. 버튼을 누른 시점의 기록을 고정한다.
        String text = snapshot();
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("현재 방 대화 저장 (버튼을 누른 시점까지)");
        chooser.setFileFilter(new FileNameExtensionFilter("UTF-8 텍스트 (*.txt)", "txt"));
        chooser.setSelectedFile(new File("chat-" + LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt"));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        Path path = chooser.getSelectedFile().toPath();
        try {
            boolean overwrite = Files.exists(path);
            if (overwrite && JOptionPane.showConfirmDialog(parent,
                    "이미 있는 파일입니다. 덮어쓰시겠습니까?\n" + path,
                    "덮어쓰기 확인", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                    != JOptionPane.YES_OPTION) return;
            write(path, text, overwrite);
            JOptionPane.showMessageDialog(parent, "대화를 저장했습니다.\n" + path,
                    "저장 완료", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException | SecurityException e) {
            JOptionPane.showMessageDialog(parent, "저장하지 못했습니다. 경로와 쓰기 권한을 확인하세요.\n" + e.getMessage(),
                    "저장 실패", JOptionPane.ERROR_MESSAGE);
        }
    }

    static void write(Path path, String text, boolean overwrite) throws IOException {
        // 확인하지 않은 새 파일이 그사이 생기면 CREATE_NEW가 덮어쓰기를 막는다.
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                StandardOpenOption.WRITE, overwrite ? StandardOpenOption.TRUNCATE_EXISTING : StandardOpenOption.CREATE_NEW)) {
            writer.write(text);
        }
    }
}
