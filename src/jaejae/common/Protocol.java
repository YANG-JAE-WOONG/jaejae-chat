package jaejae.common;

/**
 * 서버와 클라이언트가 주고받는 메시지 약속 (docs/PROTOCOL.md v0.2 — 11주차 채팅방 추가).
 *
 * 한 메시지 = writeUTF 로 보내는 문자열 하나 = "종류|값1|값2..."
 * 마지막 값(채팅 본문 등)에는 '|' 가 들어가도 되도록, 받는 쪽은 parse(msg, 칸 수)로 개수를 제한해 자른다.
 * 닉네임처럼 중간 칸에 들어가는 값에는 '|' 를 쓸 수 없다 (isValidName 으로 검사).
 */
public final class Protocol {

    public static final String SEP = "|";
    public static final int DEFAULT_PORT = 30000;
    public static final int MAX_NAME_LENGTH = 12;
    public static final int MAX_ROOM_NAME_LENGTH = 20;   // v0.2
    /**
     * 채팅 본문 최대 글자 수 (v0.2). writeUTF 한 번에 보낼 수 있는 65,535바이트보다 한참 작게 잡아,
     * 서버가 "CHAT|보낸사람|" 을 붙여 다시 보내도 한도를 넘지 않게 한다 (한글 1자 = 3바이트 → 500자 = 1,500바이트).
     */
    public static final int MAX_CHAT_LENGTH = 500;
    /** 로그인하면 자동으로 들어가는 방. 지워지지 않고 방 목록의 항상 첫 번째 (v0.2) */
    public static final String LOBBY = "로비";

    // 클라이언트 → 서버
    public static final String LOGIN = "LOGIN";   // LOGIN|닉네임
    public static final String CHAT = "CHAT";     // CHAT|본문
    public static final String EXIT = "EXIT";     // EXIT
    public static final String ROOM_CREATE = "ROOM_CREATE"; // ROOM_CREATE|방이름  (v0.2) 만들고 바로 들어감
    public static final String ROOM_JOIN = "ROOM_JOIN";     // ROOM_JOIN|방이름    (v0.2)
    public static final String ROOM_LEAVE = "ROOM_LEAVE";   // ROOM_LEAVE          (v0.2) 로비로
    // ROOM_LIST (v0.2): 클라이언트 → 서버는 "ROOM_LIST" 만, 서버 → 클라이언트는 아래 형식

    // 서버 → 클라이언트
    public static final String LOGIN_OK = "LOGIN_OK";     // LOGIN_OK|닉네임
    public static final String LOGIN_FAIL = "LOGIN_FAIL"; // LOGIN_FAIL|이유
    // CHAT|보낸사람|본문 (클라이언트 → 서버와 종류 이름은 같고 칸 수가 다름)
    public static final String ENTER = "ENTER";           // ENTER|닉네임
    public static final String LEAVE = "LEAVE";           // LEAVE|닉네임
    public static final String INFO = "INFO";             // INFO|안내문
    public static final String CHAT_FAIL = "CHAT_FAIL";   // CHAT_FAIL|이유               (v0.2)
    public static final String ROOM_LIST = "ROOM_LIST";   // ROOM_LIST|이름:인원|이름:인원 (v0.2) 로비가 첫 번째
    public static final String ROOM_JOINED = "ROOM_JOINED"; // ROOM_JOINED|방이름         (v0.2) 내 현재 방이 바뀜
    public static final String ROOM_FAIL = "ROOM_FAIL";   // ROOM_FAIL|이유               (v0.2)

    /** ROOM_LIST 한 칸 안에서 방 이름과 인원을 나누는 문자 (v0.2) */
    public static final String ROOM_COUNT_SEP = ":";

    private Protocol() {
    }

    /** 종류와 값들을 '|' 로 이어 한 메시지로 만든다. */
    public static String make(String type, String... fields) {
        StringBuilder sb = new StringBuilder(type);
        for (String f : fields) {
            sb.append(SEP).append(f);
        }
        return sb.toString();
    }

    /**
     * 메시지를 최대 parts 칸으로 자른다. 마지막 칸에는 남은 문자열이 '|' 까지 그대로 들어간다.
     * 예) parse("CHAT|재웅|a|b", 3) → ["CHAT", "재웅", "a|b"]
     */
    public static String[] parse(String msg, int parts) {
        return msg.split("\\|", parts);
    }

    /** 메시지의 종류(첫 칸)만 꺼낸다. */
    public static String typeOf(String msg) {
        int i = msg.indexOf(SEP);
        return i < 0 ? msg : msg.substring(0, i);
    }

    /** 닉네임 규칙: 앞뒤 공백 제외 1~12자, '|' 없음. */
    public static boolean isValidName(String name) {
        return name != null
                && !name.isBlank()
                && name.strip().length() <= MAX_NAME_LENGTH
                && !name.contains(SEP);
    }

    /** 방 이름 규칙 (v0.2): 앞뒤 공백 제외 1~20자, '|' ':' 없음. 중복 검사는 서버가 한다. */
    public static boolean isValidRoomName(String name) {
        return name != null
                && !name.isBlank()
                && name.strip().length() <= MAX_ROOM_NAME_LENGTH
                && !name.contains(SEP)
                && !name.contains(ROOM_COUNT_SEP);
    }
}
