package jaejae.client;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import jaejae.common.Protocol;

/** 클래스패스 PNG를 한 번만 읽는다. 누락·손상된 이미지는 텍스트로 대체한다. */
final class EmojiImages {
    private final Map<String, ImageIcon> icons = new HashMap<>();

    EmojiImages() {
        for (String name : Protocol.EMOJIS) {
            URL resource = EmojiImages.class.getResource("/jaejae/client/images/emoji/" + name + ".png");
            if (resource == null) continue;
            try {
                BufferedImage image = ImageIO.read(resource);
                if (image != null) icons.put(name, new ImageIcon(image, name));
            } catch (IOException | RuntimeException e) {
                // 해당 버튼은 이름으로, 수신 메시지는 [이모티콘: 이름]으로 표시한다.
            }
        }
    }

    ImageIcon get(String name) {
        return icons.get(name);
    }
}
