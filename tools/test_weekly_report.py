"""weekly_report.py 테스트 — python3 -m unittest tools/test_weekly_report.py"""

import json
import os
import subprocess
import sys
import tempfile
import unittest
from datetime import datetime
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import weekly_report as wr  # noqa: E402

CFG = json.loads((Path(__file__).parent / "report_config.json").read_text(encoding="utf-8"))
ME = next(m for m in CFG["members"] if m["id"] == "yjw")
MATE = {"id": "ojw", "name": "오재우", "student_id": "2291114", "emails": ["mate@example.com"], "names": []}

SERVER_V1 = """public class ChatServer {
    public static void main(String[] args) {
        System.out.println("start");
    }
}
"""
SERVER_V2 = """public class ChatServer {
    public static void main(String[] args) {
        System.out.println("start");
    }

    private void broadcast(String room, String msg) {
        for (UserService u : users) {
            if (u.room.equals(room)) {
                u.send(msg);
            }
        }
    }
}
"""


class WeekWindowTest(unittest.TestCase):
    def test_first_week_starts_after_proposal(self):
        since, until = wr.week_window(CFG, 10)
        self.assertEqual(since, datetime(2026, 11, 5))
        self.assertEqual(until, datetime(2026, 11, 12))

    def test_weeks_do_not_overlap(self):
        self.assertEqual(wr.week_window(CFG, 10)[1], wr.week_window(CFG, 11)[0])
        self.assertEqual(wr.week_window(CFG, 13), (datetime(2026, 11, 26), datetime(2026, 12, 3)))

    def test_current_week(self):
        self.assertEqual(wr.current_week(CFG, datetime(2026, 11, 11, 23, 59)), 10)
        self.assertEqual(wr.current_week(CFG, datetime(2026, 11, 12, 0, 0)), 11)


class RepoTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.repo = Path(self.tmp.name)
        self.run_git("init", "-q", "-b", "main")

    def tearDown(self):
        self.tmp.cleanup()

    def run_git(self, *args, env=None):
        subprocess.run(["git", *args], cwd=self.repo, check=True, capture_output=True,
                       env={**os.environ, **(env or {})})

    def commit(self, path, text, msg, when, email, name="tester"):
        f = self.repo / path
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(text, encoding="utf-8")
        self.run_git("add", path)
        stamp = f"{when}+09:00"
        self.run_git("-c", f"user.email={email}", "-c", f"user.name={name}", "commit", "-q", "-m", msg,
                     env={"GIT_AUTHOR_DATE": stamp, "GIT_COMMITTER_DATE": stamp})

    def test_only_my_commits_inside_window(self):
        self.commit("src/ChatServer.java", SERVER_V1, "제안서 전 커밋", "2026-11-04T10:00:00", ME["emails"][0])
        self.commit("src/ChatServer.java", SERVER_V2, "[기능] 방별 브로드캐스트", "2026-11-06T10:00:00", ME["emails"][0])
        self.commit("src/Client.java", "class Client {}\n", "팀원 커밋", "2026-11-07T10:00:00", "mate@example.com")
        self.commit("README.md", "x\n", "11주차 커밋", "2026-11-12T09:00:00", ME["emails"][0])

        since, until = wr.week_window(CFG, 10)
        mine = wr.collect_commits(self.repo, ME, since, until)
        self.assertEqual([c.subject for c in mine], ["[기능] 방별 브로드캐스트"])
        self.assertEqual(mine[0].files, [("src/ChatServer.java", 8, 0)])

        mate = wr.collect_commits(self.repo, MATE, since, until)
        self.assertEqual([c.subject for c in mate], ["팀원 커밋"])

        hunks = wr.collect_java_hunks(self.repo, mine)
        self.assertEqual(wr.changed_symbols(hunks), {"src/ChatServer.java": ["broadcast()"]})
        self.assertEqual(len(wr.pick_excerpts(hunks)), 1)

        snap = wr.snapshot_ref(self.repo, until)
        self.assertEqual(snap, wr.git(self.repo, "rev-parse", "HEAD~1").strip())

    def test_team_files_hidden_from_report_and_zip(self):
        attrs = "/tools export-ignore\n/tools/** export-ignore\n/.gitattributes export-ignore\n"
        self.commit(".gitattributes", attrs, "규칙", "2026-11-05T09:00:00", ME["emails"][0])
        self.commit("tools/x.py", "print()\n", "[문서] 보고서 툴", "2026-11-06T09:00:00", ME["emails"][0])
        self.commit("src/ChatServer.java", SERVER_V1, "[기능] 서버", "2026-11-06T10:00:00", ME["emails"][0])
        since, until = wr.week_window(CFG, 10)
        mine = wr.drop_hidden(self.repo, wr.collect_commits(self.repo, ME, since, until))
        self.assertEqual([c.subject for c in mine], ["[기능] 서버"])

        out = Path(self.tmp.name) / "out.zip"
        names = wr.export_zip(self.repo, wr.snapshot_ref(self.repo, until), out)
        inner = sorted(n.split("/", 1)[1] for n in names)
        self.assertEqual(inner, ["src/ChatServer.java"])   # tools/, .gitattributes, .git 없음

    def test_matches_by_name_when_email_differs(self):
        self.commit("a.txt", "a\n", "다른 PC에서", "2026-11-06T10:00:00", "other@pc.local", name="YJW")
        mine = wr.collect_commits(self.repo, ME, *wr.week_window(CFG, 10))
        self.assertEqual(len(mine), 1)


class DevlogTest(unittest.TestCase):
    def test_groups_sections_inside_window(self):
        text = """# 양재웅 devlog

<!--
## 2026-11-06
### 한 일
- 템플릿 예시 (주석)
-->

## 2026-11-04
### 한 일
- 제안서 (범위 밖)

## 2026-11-06
### 한 일
- 서버 뼈대
### 문제
- 현상: 한글 깨짐
![캡처](img/w10.png)
### 다음
- 채팅방

## 2026-11-12
### 한 일
- 11주차 (범위 밖)
"""
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "docs" / "devlog" / "yjw.md"
            p.parent.mkdir(parents=True)
            p.write_text(text, encoding="utf-8")
            secs = wr.parse_devlog(p, *wr.week_window(CFG, 10))
            out = Path(d) / "reports" / "week10"
            secs = {t: wr.rebase_images(ls, p.parent, out) for t, ls in secs.items()}
        g = wr.devlog_group(secs)
        self.assertIn("- 서버 뼈대", g["done"])
        self.assertNotIn("- 제안서 (범위 밖)", g["done"])
        self.assertNotIn("- 11주차 (범위 밖)", g["done"])
        self.assertNotIn("- 템플릿 예시 (주석)", g["done"])
        self.assertIn("![캡처](../../docs/devlog/img/w10.png)", g["problem"])
        self.assertIn("- 채팅방", g["next"])


PLAN_MD = """# 계획
## 4. 주차별 계획

### 10주차 · 11/05 ~ 11/11 · 기반

#### 함께
- [x] 프로토콜 형식 결정
#### 양재웅
- [x] 서버 분리
- [ ] 강제 종료 처리
  - [ ] 들여쓴 하위 항목은 무시
#### 오재우
- [ ] 로그인 화면
#### 완료 기준
- [ ] 클라이언트 3개 접속

### 11주차 · 11/12 ~ 11/18 · 채팅방

#### 양재웅
- [ ] 방 관리

## 5. 위험
- [ ] 절 밖 항목은 무시
"""


class PlanTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = Path(self.tmp.name) / "PLAN.md"
        self.path.write_text(PLAN_MD, encoding="utf-8")

    def tearDown(self):
        self.tmp.cleanup()

    def test_parse_week_groups(self):
        plan = wr.parse_plan(self.path, 10)
        self.assertEqual(plan["title"], "11/05 ~ 11/11 · 기반")
        self.assertEqual(wr.plan_items(plan, ME), [(True, "서버 분리"), (False, "강제 종료 처리")])
        self.assertEqual(wr.plan_items(plan, MATE), [(False, "로그인 화면")])
        self.assertEqual(wr.plan_items(plan, ME, wr.PLAN_CHECKS), [(False, "클라이언트 3개 접속")])

    def test_section_ends_at_next_heading(self):
        self.assertEqual(wr.plan_items(wr.parse_plan(self.path, 11), ME), [(False, "방 관리")])
        self.assertEqual(wr.parse_plan(self.path, 12), {})
        self.assertEqual(wr.parse_plan(Path(self.tmp.name) / "없음.md", 10), {})

    def test_role_groups_follow_owner_table(self):
        text = """| 역할 | 담당자 | 맡는 것 |
|---|---|---|
| 서버 | 오재우 | 접속 |
| 클라이언트 |  | 화면 |

### 10주차 · 기반
#### 서버
- [x] 예제 분리
#### 클라이언트
- [ ] 로그인 화면
"""
        self.path.write_text(text, encoding="utf-8")
        plan = wr.parse_plan(self.path, 10)
        self.assertEqual(plan["roles"], {"서버": "오재우", "클라이언트": ""})
        self.assertEqual(wr.plan_items(plan, MATE), [(True, "예제 분리")])
        self.assertEqual(wr.plan_items(plan, ME), [])              # 담당 미정
        since, until = wr.week_window(CFG, 10)
        md = wr.render(CFG, ME, 10, since, until, [], [], {}, [], wr.devlog_group({}), plan, {})
        self.assertIn("담당자 칸을 채우세요", md)
        md = wr.render(CFG, MATE, 10, since, until, [], [], {}, [], wr.devlog_group({}), plan, {})
        self.assertIn("**내 담당 (서버)** — 완료 1 / 1", md)

    def test_render_puts_plan_in_sections_2_5_6(self):
        since, until = wr.week_window(CFG, 10)
        md = wr.render(CFG, ME, 10, since, until, [], [], {}, [], wr.devlog_group({}),
                       wr.parse_plan(self.path, 10), wr.parse_plan(self.path, 11))
        sec2 = md[md.index("## 2."):md.index("## 3.")]
        sec5 = md[md.index("## 5."):md.index("## 6.")]
        sec6 = md[md.index("## 6."):md.index("## 부록")]
        self.assertIn("완료 1 / 2", sec2)
        self.assertIn("✅ 서버 분리", sec2)
        self.assertNotIn("로그인 화면", md)          # 팀원 항목은 넣지 않음
        self.assertIn("⬜ 클라이언트 3개 접속", sec5)
        self.assertIn("- 강제 종료 처리", sec6)
        self.assertIn("- 클라이언트 3개 접속", sec6)
        self.assertIn("- 방 관리", sec6)


if __name__ == "__main__":
    unittest.main()
