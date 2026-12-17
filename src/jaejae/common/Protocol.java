package jaejae.common;

/**
 * 서버와 클라이언트가 주고받는 메시지 약속 (자세한 형식은 docs/PROTOCOL.md).
 *
 * 메시지 하나는 writeUTF 로 보내는 문자열 하나이고 "종류|값1|값2" 모양이다.
 * 채팅 본문처럼 마지막 칸에는 '|' 가 들어가도 되도록, 받는 쪽은 parse(msg, 칸 수)로 칸 수를 정해서 자른다.
 * 닉네임처럼 중간 칸에 들어가는 값에는 '|' 를 쓸 수 없다 (isValidName 으로 검사).
 */
public class Protocol {

    public static final String SEP = "|";
    public static final int DEFAULT_PORT = 30000;
    public static final int MAX_NAME_LENGTH = 12;
    public static final int MAX_ROOM_NAME_LENGTH = 20;
    /**
     * 채팅 본문 최대 글자 수. writeUTF 로 한 번에 보낼 수 있는 65,535바이트보다 훨씬 작게 잡아서
     * 서버가 "CHAT|보낸사람|" 을 붙여 다시 보내도 넘지 않게 한다. (한글 1자 = 3바이트, 500자 = 1,500바이트)
     */
    public static final int MAX_CHAT_LENGTH = 500;
    /** 로그인하면 자동으로 들어가는 방. 지워지지 않고 방 목록에서 항상 첫 번째 */
    public static final String LOBBY = "로비";
    /**
     * 이모티콘 이름 목록. 이미지는 보내지 않고 이름만 보내며, 각 클라이언트가 이름에 맞는 이미지를 띄운다.
     * 목록에 없는 이름은 서버가 거부한다.
     */
    public static final String[] EMOJIS = {"smile", "laugh", "love", "sad", "angry", "surprise", "good", "sleep"};
    public static final int MAX_VOTE_QUESTION_LENGTH = 50;
    public static final int MAX_VOTE_OPTION_LENGTH = 20;
    public static final int MIN_VOTE_OPTIONS = 2;
    public static final int MAX_VOTE_OPTIONS = 5;

    // 클라이언트 -> 서버
    public static final String LOGIN = "LOGIN";             // LOGIN|닉네임
    public static final String CHAT = "CHAT";               // CHAT|본문
    public static final String EXIT = "EXIT";               // EXIT
    public static final String ROOM_CREATE = "ROOM_CREATE"; // ROOM_CREATE|방이름 (만들고 바로 들어감)
    public static final String ROOM_JOIN = "ROOM_JOIN";     // ROOM_JOIN|방이름
    public static final String ROOM_LEAVE = "ROOM_LEAVE";   // ROOM_LEAVE (로비로 돌아감)
    // ROOM_LIST: 클라이언트가 보낼 때는 "ROOM_LIST" 만, 서버가 보낼 때는 아래 형식
    // EMOJI: 클라이언트가 보낼 때는 EMOJI|이모티콘이름, 서버가 보낼 때는 EMOJI|보낸사람|이모티콘이름
    public static final String VOTE_CREATE = "VOTE_CREATE"; // VOTE_CREATE|질문|선택지1|선택지2 ... (2~5개)
    public static final String VOTE_CAST = "VOTE_CAST";     // VOTE_CAST|선택지번호 (1부터)
    public static final String VOTE_END = "VOTE_END";       // VOTE_END (만든 사람만)

    // 서버 -> 클라이언트
    public static final String LOGIN_OK = "LOGIN_OK";       // LOGIN_OK|닉네임
    public static final String LOGIN_FAIL = "LOGIN_FAIL";   // LOGIN_FAIL|이유
    // CHAT|보낸사람|본문 (클라이언트가 보낼 때와 종류 이름은 같고 칸 수가 다름)
    public static final String ENTER = "ENTER";             // ENTER|닉네임
    public static final String LEAVE = "LEAVE";             // LEAVE|닉네임
    public static final String INFO = "INFO";               // INFO|안내문
    public static final String CHAT_FAIL = "CHAT_FAIL";     // CHAT_FAIL|이유
    public static final String ROOM_LIST = "ROOM_LIST";     // ROOM_LIST|이름:인원|이름:인원 (로비가 첫 번째)
    public static final String ROOM_JOINED = "ROOM_JOINED"; // ROOM_JOINED|방이름 (내 방이 바뀜)
    public static final String ROOM_FAIL = "ROOM_FAIL";     // ROOM_FAIL|이유
    public static final String EMOJI = "EMOJI";             // EMOJI|보낸사람|이모티콘이름
    public static final String MEMBERS = "MEMBERS";         // MEMBERS|방이름|닉네임|닉네임 (들어온 순서)
    public static final String VOTE = "VOTE";               // VOTE|상태|만든사람|질문|선택지:표수|선택지:표수
    public static final String VOTE_FAIL = "VOTE_FAIL";     // VOTE_FAIL|이유
    public static final String VOTED = "VOTED";             // VOTED|내가고른번호 (투표한 사람에게만)

    /** VOTE 메시지의 상태 칸 */
    public static final String VOTE_OPEN = "OPEN";
    public static final String VOTE_CLOSED = "CLOSED";

    /** ROOM_LIST 한 칸 안에서 방 이름과 인원을 나누는 문자 */
    public static final String ROOM_COUNT_SEP = ":";

    /** 값이 없는 메시지를 만든다. 예) make("ROOM_LIST") -> "ROOM_LIST" */
    public static String make(String type) {
        return type;
    }

    /** 종류와 값 하나로 메시지를 만든다. 예) make("LOGIN", "재웅") -> "LOGIN|재웅" */
    public static String make(String type, String value) {
        return type + SEP + value;
    }

    /** 종류와 값 두 개로 메시지를 만든다. 예) make("CHAT", "재웅", "안녕") -> "CHAT|재웅|안녕" */
    public static String make(String type, String value1, String value2) {
        return type + SEP + value1 + SEP + value2;
    }

    /**
     * 메시지를 최대 parts 칸으로 자른다. 마지막 칸에는 남은 문자열이 '|' 까지 그대로 들어간다.
     * 예) parse("CHAT|재웅|a|b", 3) -> ["CHAT", "재웅", "a|b"]
     * split 은 '|' 를 특수문자로 보기 때문에 "\\|" 로 적어야 글자 '|' 로 자른다.
     */
    public static String[] parse(String msg, int parts) {
        return msg.split("\\|", parts);
    }

    /** 메시지의 종류(첫 칸)만 꺼낸다. */
    public static String typeOf(String msg) {
        return parse(msg, 2)[0];
    }

    /** 닉네임 규칙: 앞뒤 공백을 뺀 길이가 1~12자, '|' 없음. */
    public static boolean isValidName(String name) {
        if (name == null) {
            return false;
        }
        String s = name.trim();
        return !s.isEmpty() && s.length() <= MAX_NAME_LENGTH && !name.contains(SEP);
    }

    /** 방 이름 규칙: 앞뒤 공백을 뺀 길이가 1~20자, '|' ':' 없음. 이미 있는 이름인지는 서버가 검사한다. */
    public static boolean isValidRoomName(String name) {
        if (name == null) {
            return false;
        }
        String s = name.trim();
        return !s.isEmpty() && s.length() <= MAX_ROOM_NAME_LENGTH
                && !name.contains(SEP) && !name.contains(ROOM_COUNT_SEP);
    }

    /** 목록(EMOJIS)에 있는 이모티콘 이름인지 */
    public static boolean isValidEmoji(String name) {
        for (String e : EMOJIS) {
            if (e.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** 투표 질문 규칙: 앞뒤 공백을 뺀 길이가 1~50자. ('|' 는 메시지를 자를 때 이미 나뉘므로 들어올 수 없다) */
    public static boolean isValidVoteQuestion(String text) {
        if (text == null) {
            return false;
        }
        String s = text.trim();
        return !s.isEmpty() && s.length() <= MAX_VOTE_QUESTION_LENGTH;
    }

    /** 투표 선택지 규칙: 앞뒤 공백을 뺀 길이가 1~20자, ':' 없음 (VOTE 메시지에서 선택지와 표 수를 ':' 로 나누기 때문) */
    public static boolean isValidVoteOption(String text) {
        if (text == null) {
            return false;
        }
        String s = text.trim();
        return !s.isEmpty() && s.length() <= MAX_VOTE_OPTION_LENGTH && !text.contains(ROOM_COUNT_SEP);
    }
}
