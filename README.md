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

방마다 투표를 하나씩 진행하며 닉네임당 한 표를 받습니다. 만든 사람이 직접 끝내거나 방을 떠나면 그때까지의 표로 종료됩니다.
방 이동, 로비로 나가기, 접속 종료와 연결 끊김 모두 해당합니다. 다른 참여자가 나가면 투표는 계속됩니다.
종료 후 누구나 새 투표를 만들 수 있습니다. 일반 방은 비면 삭제되고 로비는 유지됩니다.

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
| `jaejae.server` | `ChatServer`(접속 받기 · 종료) · `ClientHandler`(사용자별 읽기 스레드 + 보내기 스레드) · `RoomManager`(접속자 · 방 목록 · 투표 처리) · `Room`(방 하나, 참여자) · `Vote`(방의 투표) | 양재웅 |
| `jaejae.client` | 로그인·채팅·방 화면, 수신 스레드 | 오재우 |

메시지 형식은 [docs/PROTOCOL.md](docs/PROTOCOL.md) 에 있습니다. 서버와 클라이언트는 이 약속만 보고 각자 개발합니다.

### 실행

Eclipse 에서 `ChatServer` 를 실행(기본 포트 30000)한 뒤 클라이언트를 여러 개 실행합니다. 터미널에서는:

```bash
javac -encoding UTF-8 -d bin $(find src -name "*.java")
cp -R src/jaejae/client/images bin/jaejae/client/    # PNG 리소스도 클래스패스로 복사
java -cp bin jaejae.server.ChatServer 30000          # 서버
java -cp bin jaejae.client.ChatClient                # 클라이언트 (여러 개 실행)
```

서버를 끌 때는 서버 콘솔(Eclipse Console 창 또는 터미널)에 `quit` 를 입력합니다. 접속한 사람에게 종료 안내를 보낸 뒤 연결을 닫고 끝납니다.
다른 컴퓨터에서 접속할 때는 서버 컴퓨터의 IP(Windows `ipconfig`, macOS 시스템 설정 > 네트워크)를 클라이언트 로그인 화면에 입력하고, 방화벽에서 Java 수신을 허용합니다.
서버 로그의 `새 접속 (IP)` 로 어느 컴퓨터에서 들어왔는지 볼 수 있습니다.

Windows PowerShell에서는 다음과 같이 컴파일하고 리소스를 복사합니다.

```powershell
javac -encoding UTF-8 -d bin (Get-ChildItem src -Recurse -Filter *.java).FullName
Copy-Item -Recurse -Force src/jaejae/client/images bin/jaejae/client/
java -cp bin jaejae.server.ChatServer 30000
# 별도 터미널에서 실행
java -cp bin jaejae.client.ChatClient
```

Eclipse에서는 프로젝트 Refresh(F5) 후 Build Automatically 또는 Project → Clean으로
`src/jaejae/client/images/emoji/`의 PNG가 출력 폴더 `bin`에 복사되도록 합니다.
이미지가 누락되면 이름 텍스트로 대체되며 채팅은 계속 사용할 수 있습니다.

**현재 방 대화 저장**은 현재 방에 입장한 이후 받은 채팅·이모티콘을 버튼을 누른 시점까지
UTF-8 텍스트로 저장합니다. 시간은 클라이언트의 로컬 수신 시각이며 방·보낸 사람도 함께 기록합니다.
방 이동이 승인되거나 접속이 종료되면 현재 기록이 초기화되므로 필요한 대화는 이동 전에 저장하세요.

## 시연 순서

1. 서버 한 대와 클라이언트 네 개를 실행합니다. 서로 다른 닉네임으로 로그인하면 로비에 입장하고 방 목록이 열립니다.
2. 세 명은 같은 방에, 한 명은 다른 방에 들어갑니다. 채팅과 이모티콘이 같은 방에만 전달되는지 봅니다.
3. 오른쪽 위 메뉴에서 투표를 만듭니다. 한 명은 목록으로 돌아가고 나머지는 투표합니다. 목록에서 현재 방을 다시 열어 대화와 집계를 확인합니다.
4. 참여자 한 명이 현재 대화를 저장합니다. 일반 채팅과 이모티콘만 기록됩니다. 생성자가 메뉴에서 **로비로 나가기**를 선택하면 남은 사람에게 안내와 최종 결과가 표시됩니다.
5. 생성자가 재입장해 종료 결과를 확인한 뒤 다른 참여자가 새 투표를 만듭니다. 서버 콘솔에서 `quit`를 입력해 로그인 화면의 안내를 확인하고 서버를 다시 켜서 접속합니다.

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
└── docs/
    ├── proposal.pdf        제안서
    ├── PROTOCOL.md         서버↔클라이언트 메시지 명세
    └── CREDITS.md          외부 자료 출처
```
