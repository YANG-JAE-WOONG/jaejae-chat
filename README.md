# jaejae-chat — 채팅방·투표 채팅 프로그램

한성대학교 2026-2학기 **네트워크프로그래밍** 텀프로젝트 · 팀 **재재** (16조)

여러 사용자가 채팅방을 만들어 대화하고, 투표로 의견을 모을 수 있는 채팅 프로그램입니다.
Java 소켓(TCP)으로 여러 사용자가 동시에 접속하고, 화면은 Swing으로 구성합니다.
회원가입이나 DB 없이 닉네임만으로 이용합니다.

| 팀원 | 학번 | GitHub |
|---|---|---|
| 양재웅 | 2191051 | [@YANG-JAE-WOONG](https://github.com/YANG-JAE-WOONG) |
| 오재우 | 2291114 | [@slowsololow](https://github.com/slowsololow) |

## 주요 기능과 우선순위

제안서([docs/proposal.pdf](docs/proposal.pdf)) 기준입니다. 진행하면서 바뀔 수 있습니다.

| 순위 | 기능 | 내용 |
|---|---|---|
| 1 | 실시간 채팅 | 닉네임으로 접속해 같은 방 사용자들과 메시지를 주고받음 |
| 2 | 채팅방 | 여러 방을 만들고 입장·퇴장. 대화는 방별로 분리 |
| 3 | 이모티콘 | 미리 준비한 이미지 이모티콘을 골라 보내고 대화창에 표시 |
| 4 | 투표 | 질문·선택지 등록 → 방 참여자가 한 항목 선택 → 집계 결과 공유 |
| 5 | 참여자 목록 | 현재 방 접속자 표시, 입장·퇴장 알림 |
| 6 | 대화 저장 | 대화 내용을 텍스트 파일로 저장 |

투표 규칙: 방마다 한 번에 하나만 진행 · 사용자당 한 표 · 만든 사람이 종료.
챗봇 등 추가 기능은 진행 상황을 보고 결정합니다.

## 구조

```
Server ──(사용자별 스레드)── 채팅방 · 투표 상태 관리
   ▲ TCP (Socket / ServerSocket)
   ▼
Client (Swing) ── 메시지 입력 · 이모티콘 · 투표 참여 · 대화 저장
```

| 패키지 | 내용 | 담당 |
|---|---|---|
| `jaejae.common` | `Protocol` — 메시지 종류 상수, 만들기·자르기 | 함께 |
| `jaejae.server` | `ChatServer`(접속 받기 · 접속자 목록) · `ClientHandler`(사용자별 스레드) | 양재웅 |
| `jaejae.client` | 로그인·채팅 화면, 수신 스레드 | 오재우 |
| `test/jaejae.test` | `TestClient`(콘솔 클라이언트) · `ServerScenarioTest`(서버 자동 시나리오 테스트) | 양재웅 |

메시지 형식은 [docs/PROTOCOL.md](docs/PROTOCOL.md) 에 있습니다. 서버와 클라이언트는 이 약속만 보고 각자 개발합니다.
클라이언트 개발 지침과 서버 연동 체크리스트는 [docs/CLIENT_GUIDE.md](docs/CLIENT_GUIDE.md) 에 있습니다.

### 실행

Eclipse 에서 `ChatServer` 를 실행(기본 포트 30000)한 뒤 클라이언트를 여러 개 실행합니다. 터미널에서는:

```bash
javac -encoding UTF-8 -d bin $(find src test -name "*.java")
java -cp bin jaejae.server.ChatServer 30000          # 서버
java -cp bin jaejae.test.TestClient 재웅              # 콘솔 클라이언트 (여러 창에서)
java -cp bin jaejae.test.ServerScenarioTest          # 서버 자동 테스트 (통과/실패 출력)
```

## 개발 환경

| 항목 | 값 |
|---|---|
| 언어 | Java — **JDK 21 (LTS)** (수업 지정) |
| IDE | Eclipse IDE for Developers |
| 문자 인코딩 | **UTF-8** (소스 파일 + 소켓 스트림 모두) |
| 외부 라이브러리 | 없음 |

### 처음 받을 때

```bash
git clone https://github.com/YANG-JAE-WOONG/jaejae-chat.git   # 저장 경로에 한글·공백 넣지 않기
```

Eclipse → **File › Import › Existing Projects into Workspace** 로 엽니다.

> **Windows 팀원 필수 설정**: Eclipse 기본 인코딩이 MS949라서 한글 주석과 채팅이 깨집니다.
> `Window › Preferences › General › Workspace › Text file encoding` 을 **UTF-8** 로 바꾸세요.
> 소켓 스트림도 항상 인코딩을 명시합니다: `new InputStreamReader(in, StandardCharsets.UTF_8)`.

## 디렉토리

```
jaejae-chat/
├── README.md
├── src/                    소스 (jaejae.common · jaejae.server · jaejae.client)
├── test/                   서버 확인용 콘솔 클라이언트 · 시나리오 테스트
└── docs/
    ├── proposal.pdf        제안서
    ├── PROTOCOL.md         서버↔클라이언트 메시지 명세
    ├── CLIENT_GUIDE.md     클라이언트 개발 지침 · 연동 체크리스트
    └── CREDITS.md          외부 자료 출처
```
