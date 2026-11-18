#!/usr/bin/env python3
"""주간 보고서 초안 생성기.

그 주에 '내가' 실제로 커밋한 이력과 devlog 메모를 모아 교수님 양식(6개 항목,
docs/REPORT_GUIDE.md)의 보고서 초안을 만든다. 사실(커밋·변경 파일·코드 발췌·devlog)만 채우고,
'왜 그렇게 했는가 / 무엇을 배웠는가' 같은 서술은 ✍️ 자리로 비워 둔다.

    python3 tools/weekly_report.py                 # 이번 주차, git 이메일로 본인 판별
    python3 tools/weekly_report.py --week 11 --member ojw --zip --docx

표준 라이브러리만 사용한다 (Windows 팀원도 Python 3만 있으면 실행 가능).
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from pathlib import Path

KST = "+09:00"
WRITE = "✍️"
MAX_EXCERPTS = 4
MAX_EXCERPT_LINES = 40

METHOD_RE = re.compile(
    r"^\s*(?:(?:public|private|protected|static|final|synchronized|abstract)\s+)*"
    r"[\w<>\[\],.? ]+\s+(\w+)\s*\([^;]*\)\s*(?:throws\s+[\w., ]+)?\s*\{?\s*$"
)
CLASS_RE = re.compile(r"^\s*(?:public\s+|private\s+|protected\s+)?(?:static\s+)?(?:final\s+)?(?:abstract\s+)?"
                      r"(?:class|interface|enum|record)\s+(\w+)")
NOT_METHODS = {"if", "for", "while", "switch", "catch", "synchronized", "return", "new", "else"}
DATE_HEADING_RE = re.compile(r"^##\s+(\d{4}-\d{2}-\d{2})\s*$")
SUB_HEADING_RE = re.compile(r"^###\s+(.+?)\s*$")
IMAGE_RE = re.compile(r"(!\[[^\]]*\]\()([^)\s]+)(\))")
PLAN_WEEK_RE = re.compile(r"^###\s+(\d+)주차\b\s*(.*?)\s*$")
PLAN_SUB_RE = re.compile(r"^####\s+(.+?)\s*$")
PLAN_ITEM_RE = re.compile(r"^- \[([ xX])\]\s+(.+?)\s*$")
PLAN_TOGETHER, PLAN_CHECKS = "함께", "완료 기준"
PLAN_ROLES = ("서버", "클라이언트")
PLAN_ROLE_RE = re.compile(r"^\|\s*(" + "|".join(PLAN_ROLES) + r")\s*\|\s*([^|]*?)\s*\|")


# ── 주차 계산 ──────────────────────────────────────────────────────────────
def week_window(cfg: dict, week: int) -> tuple[datetime, datetime]:
    """N주차 보고 기간 = (N-1주차 마감, N주차 마감]. 겹치지 않게 제출 주기로 자른다."""
    first = cfg["first_week"]
    if week < first:
        raise SystemExit(f"{first}주차 이전은 보고 대상이 아닙니다.")
    first_deadline = datetime.fromisoformat(cfg["first_deadline"])
    until = first_deadline + timedelta(days=7 * (week - first))
    since = datetime.fromisoformat(cfg["first_start"]) if week == first else until - timedelta(days=7)
    return since, until


def current_week(cfg: dict, now: datetime | None = None) -> int:
    """지금 시각이 속한 보고 주차 (마감 전이면 그 주차)."""
    now = now or datetime.now()
    week = cfg["first_week"]
    while week_window(cfg, week)[1] <= now:
        week += 1
    return week


# ── git ────────────────────────────────────────────────────────────────────
def git(repo: Path, *args: str) -> str:
    out = subprocess.run(
        ["git", "-c", "core.quotepath=false", "-c", "i18n.logOutputEncoding=UTF-8", *args],
        cwd=repo, capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    if out.returncode != 0:
        raise RuntimeError(f"git {' '.join(args)} 실패: {out.stderr.strip()}")
    return out.stdout


@dataclass
class Commit:
    hash: str
    date: str
    author: str
    subject: str
    body: str
    files: list[tuple[str, int, int]] = field(default_factory=list)  # (경로, 추가, 삭제)


def author_patterns(member: dict) -> list[str]:
    pats = [re.escape(e) for e in member.get("emails", [])]
    pats += [re.escape(n) for n in member.get("names", [member["name"]])]
    return pats


def collect_commits(repo: Path, member: dict, since: datetime, until: datetime) -> list[Commit]:
    sep, end = "\x1f", "\x1e"
    args = ["log", "--all", "--no-merges", "--numstat", "--date=format:%Y-%m-%d %H:%M",
            f"--since={since.isoformat()}{KST}", f"--until={until.isoformat()}{KST}",
            f"--format={end}%H{sep}%ad{sep}%an <%ae>{sep}%s{sep}%b{sep}"]
    pats = author_patterns(member)
    if not pats:
        return []
    args += [f"--author={p}" for p in pats]
    commits = []
    for chunk in git(repo, *args).split(end)[1:]:
        h, date, author, subject, body, stat = chunk.split(sep, 5)
        c = Commit(h, date, author, subject.strip(), body.strip())
        for line in stat.strip().splitlines():
            parts = line.split("\t")
            if len(parts) == 3:
                add, rm, path = parts
                c.files.append((path, int(add) if add.isdigit() else 0, int(rm) if rm.isdigit() else 0))
        commits.append(c)
    commits.sort(key=lambda c: c.date)
    return commits


def summarize_files(commits: list[Commit]) -> list[dict]:
    agg: dict[str, dict] = {}
    for c in commits:
        for path, add, rm in c.files:
            f = agg.setdefault(path, {"path": path, "added": 0, "removed": 0, "commits": 0})
            f["added"] += add
            f["removed"] += rm
            f["commits"] += 1
    return sorted(agg.values(), key=lambda f: f["added"] + f["removed"], reverse=True)


@dataclass
class Hunk:
    path: str
    commit: str
    header: str
    lines: list[str]

    @property
    def added(self) -> int:
        return sum(1 for l in self.lines if l.startswith("+"))


def collect_java_hunks(repo: Path, commits: list[Commit]) -> list[Hunk]:
    hunks: list[Hunk] = []
    for c in commits:
        diff = git(repo, "show", "--format=", "--unified=2", "--no-color", c.hash, "--", "*.java")
        path, cur = None, None
        for line in diff.splitlines():
            if line.startswith("+++ "):
                path = line[6:] if line.startswith("+++ b/") else None
            elif line.startswith("@@") and path:
                cur = Hunk(path, c.hash[:7], line, [])
                hunks.append(cur)
            elif cur is not None and line[:1] in "+- ":
                cur.lines.append(line)
    return hunks


def changed_symbols(hunks: list[Hunk]) -> dict[str, list[str]]:
    """파일별로 추가·수정된 클래스/메서드 이름."""
    found: dict[str, list[str]] = {}
    for h in hunks:
        for line in h.lines:
            if not line.startswith("+"):
                continue
            code = line[1:]
            m = CLASS_RE.match(code)
            name = f"class {m.group(1)}" if m else None
            if not name:
                m = METHOD_RE.match(code)
                if m and m.group(1) not in NOT_METHODS:
                    name = f"{m.group(1)}()"
            if name and name not in found.setdefault(h.path, []):
                found[h.path].append(name)
    return found


def pick_excerpts(hunks: list[Hunk]) -> list[Hunk]:
    """추가 줄이 많은 hunk부터, 같은 파일은 하나씩만."""
    seen, picked = set(), []
    for h in sorted(hunks, key=lambda h: h.added, reverse=True):
        if h.added < 3 or h.path in seen:
            continue
        seen.add(h.path)
        picked.append(h)
        if len(picked) == MAX_EXCERPTS:
            break
    return picked


def hidden_paths(repo: Path, paths: list[str]) -> set[str]:
    """.gitattributes 에서 export-ignore 인 경로 = 제출본에 넣지 않는 팀 운영 파일."""
    if not paths:
        return set()
    out = subprocess.run(["git", "check-attr", "-z", "--stdin", "export-ignore"], cwd=repo,
                         input="\0".join(paths) + "\0", capture_output=True, text=True, encoding="utf-8")
    parts = out.stdout.split("\0")
    return {parts[i] for i in range(0, len(parts) - 2, 3) if parts[i + 2] == "set"}


def drop_hidden(repo: Path, commits: list[Commit]) -> list[Commit]:
    """팀 운영 파일 변경은 보고서에서 뺀다. 그런 파일만 바꾼 커밋은 커밋 목록에서도 뺀다."""
    hidden = hidden_paths(repo, sorted({f[0] for c in commits for f in c.files}))
    kept = []
    for c in commits:
        files = [f for f in c.files if f[0] not in hidden]
        if files or not c.files:
            kept.append(Commit(c.hash, c.date, c.author, c.subject, c.body, files))
    return kept


def snapshot_ref(repo: Path, until: datetime) -> str | None:
    out = git(repo, "rev-list", "-1", f"--before={until.isoformat()}{KST}", "HEAD").strip()
    return out or None


# ── devlog ─────────────────────────────────────────────────────────────────
def parse_devlog(path: Path, since: datetime, until: datetime) -> dict[str, list[str]]:
    """`## YYYY-MM-DD` 아래 `### 제목` 블록을 기간 내 날짜만 모아 제목별로 합친다."""
    if not path.exists():
        return {}
    sections: dict[str, list[str]] = {}
    in_range, title, day = False, None, None
    text = re.sub(r"<!--.*?-->", "", path.read_text(encoding="utf-8"), flags=re.S)  # 템플릿 주석 제외
    for raw in text.splitlines():
        m = DATE_HEADING_RE.match(raw)
        if m:
            d = datetime.fromisoformat(m.group(1))
            in_range = since.date() <= d.date() and d < until
            day, title = m.group(1), None
            continue
        if not in_range:
            continue
        m = SUB_HEADING_RE.match(raw)
        if m:
            title = m.group(1)
            sections.setdefault(title, []).append(f"<!-- {day} -->")
            continue
        if title and raw.strip():
            sections[title].append(raw.rstrip())
    return sections


def rebase_images(lines: list[str], src_dir: Path, out_dir: Path) -> list[str]:
    def fix(m: re.Match) -> str:
        target = m.group(2)
        if re.match(r"^[a-z]+://", target) or os.path.isabs(target):
            return m.group(0)
        rel = os.path.relpath(src_dir / target, out_dir).replace(os.sep, "/")
        return f"{m.group(1)}{rel}{m.group(3)}"
    return [IMAGE_RE.sub(fix, l) for l in lines]


# ── 계획표 (docs/PLAN.md) ──────────────────────────────────────────────────
def parse_plan(path: Path, week: int) -> dict:
    """`### N주차 ...` 절 아래 `#### 이름` 별 체크박스 항목을 모은다.

    반환: {"title": str, "groups": {그룹: [(완료여부, 내용), ...]}, "roles": {역할: 담당자}}
    — 절이 없으면 빈 dict. 그룹은 `#### 이름` 또는 `#### 서버`/`#### 클라이언트`.
    역할 담당자는 파일 어디든 `| 서버 | 이름 |` 형태의 표 행에서 읽는다 (빈 칸 = 미정).
    들여쓴 하위 항목과 체크박스가 아닌 줄은 무시한다.
    """
    if not path.exists():
        return {}
    lines = path.read_text(encoding="utf-8").splitlines()
    roles = {}
    for raw in lines:
        m = PLAN_ROLE_RE.match(raw)
        if m and m.group(1) not in roles:
            roles[m.group(1)] = m.group(2)
    plan: dict = {}
    cur_week, group = None, None
    for raw in lines:
        m = PLAN_WEEK_RE.match(raw)
        if m:
            cur_week, group = int(m.group(1)), None
            if cur_week == week:
                plan = {"title": m.group(2).lstrip("·—- ").strip(), "groups": {}, "roles": roles}
            continue
        if raw.startswith("## ") or raw.startswith("### "):
            cur_week, group = None, None
            continue
        if cur_week != week:
            continue
        m = PLAN_SUB_RE.match(raw)
        if m:
            group = m.group(1)
            plan["groups"].setdefault(group, [])
            continue
        m = PLAN_ITEM_RE.match(raw)
        if m and group:
            plan["groups"][group].append((m.group(1) != " ", m.group(2)))
    return plan


def member_group(plan: dict, member: dict) -> str | None:
    """본인 항목이 있는 그룹: `#### 이름` 이 있으면 그것, 없으면 담당 표에서 본인 이름이 적힌 역할."""
    if member["name"] in plan.get("groups", {}):
        return member["name"]
    return next((r for r, who in plan.get("roles", {}).items() if who == member["name"]), None)


def plan_items(plan: dict, member: dict, group: str | None = None) -> list[tuple[bool, str]]:
    """본인(또는 지정 그룹)의 항목. 이름은 report_config 의 name 과 같아야 한다."""
    key = group or member_group(plan, member)
    return list(plan.get("groups", {}).get(key, [])) if key else []


def check_list(items: list[tuple[bool, str]]) -> list[str]:
    return [f"- {'✅' if done else '⬜'} {text}" for done, text in items]


# ── 보고서 ─────────────────────────────────────────────────────────────────
DEVLOG_KEYS = {"ai": ["AI", "생성형", "ChatGPT", "Claude", "Gemini"],
               "done": ["한 일", "진행", "구현"], "problem": ["문제", "트러블", "이슈"],
               "learned": ["배운 점", "배운", "새로 안"], "next": ["다음", "계획", "TODO"]}


def devlog_group(sections: dict[str, list[str]]) -> dict[str, list[str]]:
    grouped: dict[str, list[str]] = {k: [] for k in DEVLOG_KEYS}
    grouped["etc"] = []
    for title, lines in sections.items():
        key = next((k for k, words in DEVLOG_KEYS.items() if any(w in title for w in words)), "etc")
        if key == "etc":
            grouped["etc"].append(f"**{title}**")
        grouped[key].extend(lines)
    return grouped


def todo(text: str) -> str:
    return f"> {WRITE} {text}"


def render(cfg: dict, member: dict, week: int, since: datetime, until: datetime,
           commits: list[Commit], files: list[dict], symbols: dict[str, list[str]],
           excerpts: list[Hunk], devlog: dict[str, list[str]],
           plan: dict | None = None, next_plan: dict | None = None) -> str:
    plan, next_plan = plan or {}, next_plan or {}
    mine, together = plan_items(plan, member), plan_items(plan, member, PLAN_TOGETHER)
    checks = plan_items(plan, member, PLAN_CHECKS)
    period = f"{since:%Y-%m-%d %H:%M} ~ {until - timedelta(minutes=1):%Y-%m-%d %H:%M}"
    L: list[str] = []
    w = L.append
    w(f"# {cfg['project']} — {week}주차 주간 보고서\n")
    w(f"<!-- weekly_report.py 자동 생성 초안 · {datetime.now():%Y-%m-%d %H:%M} · "
      f"{WRITE} 표시는 본인이 직접 채울 자리입니다. 제출 전 이 주석과 {WRITE} 표시를 모두 지우세요. -->\n")

    w("## 1. 기본 정보\n")
    w("| 프로젝트 | 팀 | 학번 | 성명 | 주차 | 보고 기간 |")
    w("|---|---|---|---|---|---|")
    w(f"| {cfg['project']} | {cfg['team']} | {member['student_id']} | {member['name']} | {week}주차 | {period} |\n")

    w("## 2. 본인 담당 내용 (이번 주에 구현한 기능)\n")
    goal = cfg.get("schedule", {}).get(str(week))
    if goal:
        w(f"- 제안서상 이번 주 목표: {goal}")
    w(f"- 이번 주 커밋 {len(commits)}개 · 변경 파일 {len(files)}개 · "
      f"+{sum(f['added'] for f in files)} / -{sum(f['removed'] for f in files)} 줄\n")
    if plan:
        w(f"### 계획 대비 진행 ({plan['title'] or f'{week}주차'})\n")
        role = member_group(plan, member)
        label = f"내 담당 ({role})" if role and role != member["name"] else "내 담당"
        w(f"**{label}** — 완료 {sum(d for d, _ in mine)} / {len(mine)}\n")
        L.extend(check_list(mine) or [
            "- (계획표 담당 표에 내 이름이 없습니다 — 서버/클라이언트 담당자 칸을 채우세요)" if not role
            else "- (이번 주 계획표에 내 항목이 없습니다)"])
        w("")
        if together:
            w("**함께 정한 것**\n")
            L.extend(check_list(together))
            w("")
        w(todo("계획과 달라진 점(추가·변경·미완료)이 있으면 이유를 한두 문장으로 적으세요. "
               "체크 상태가 실제와 다르면 PLAN.md 와 이 목록을 함께 고치세요.") + "\n")
    else:
        w(todo(f"docs/PLAN.md 에 '### {week}주차' 절이 없습니다. 이번 주 계획을 직접 적으세요.") + "\n")
    if devlog["done"]:
        w("### 진행한 일 (개발 메모)\n")
        L.extend(devlog["done"])
        w("")
    if files:
        w("### 변경한 코드와 프로젝트 내 위치\n")
        w("| 파일 | 추가 | 삭제 | 커밋 수 | 주요 클래스·메서드 | 프로젝트 내 역할 |")
        w("|---|---:|---:|---:|---|---|")
        for f in files:
            syms = ", ".join(f"`{s}`" for s in symbols.get(f["path"], [])[:6]) or "—"
            w(f"| `{f['path']}` | {f['added']} | {f['removed']} | {f['commits']} | {syms} | {WRITE} |")
        w("")
    else:
        w(todo("이번 기간에 본인 커밋이 없습니다. 진행한 내용(설계·조사·테스트 등)을 직접 적으세요.") + "\n")
    w(todo("이번 주 구현한 기능을 한 줄로 쓰고, 구현·동작·테스트한 내용을 2~4문장으로 요약한 뒤 "
           "위 표의 '프로젝트 내 역할' 칸을 채우세요. 수업 예제(다중 클라이언트 코드)에서 출발한 부분은 "
           "예제에 원래 있던 것과 이번 주 직접 바꾸거나 추가한 것을 구분하세요.") + "\n")

    w("## 3. 전체적인 동작 흐름 (해당 기능에 대한 알고리즘)\n")
    w(todo("2번의 기능이 실행될 때의 순서(알고리즘)를 단계별로 적으세요. 각 단계가 어느 스레드에서 "
           "무엇을 기다리는지도 함께 적으면 4번 코드 설명과 이어집니다. "
           "(예: 클라이언트 입력 → 프로토콜 문자열 생성 → 서버 수신 스레드 → 방 목록 조회 → 같은 방 사용자에게 전송 → 화면 갱신)"))
    w("\n1. \n2. \n3. \n")

    w("## 4. 이해한 핵심 코드 설명 및 실습 결과 (알고리즘을 바탕으로 코딩 및 결과)\n")
    if excerpts:
        w("<!-- 발췌 후보입니다. 핵심이 아닌 것은 지우고, 필요하면 범위를 직접 조정하세요. -->\n")
    for i, h in enumerate(excerpts, 1):
        body = h.lines[:MAX_EXCERPT_LINES]
        code = [l[1:] for l in body if not l.startswith("-")]
        w(f"### 4-{i}. `{h.path}` (커밋 {h.commit})\n")
        w("```java")
        L.extend(code)
        if len(h.lines) > MAX_EXCERPT_LINES:
            w("// ... (생략)")
        w("```\n")
        w(todo("역할: 이 코드는 무엇을 하는가? (3번 흐름의 몇 번 단계를 구현한 코드인가?)") + "\n")
        w(todo("동작 원리: 어떤 순서로, 어떤 스레드에서 실행되는가?") + "\n")
        w(todo("이 방식으로 구현한 이유 (다른 방법과 비교하면?)") + "\n")
        w(todo("생성형 AI의 도움을 받은 코드라면: 받은 코드에서 무엇을 이해했고, 무엇을 왜 고쳤는가? "
               "(해당 없으면 이 줄을 지우세요)") + "\n")
    if not excerpts:
        w(todo("이번 주 핵심 코드를 직접 발췌해 설명하세요.") + "\n")
    w("### 실행 결과\n")
    w(todo("실행 화면 캡처나 서버 로그를 넣고, 어떤 조건으로 실행했는지(클라이언트 수, 입력 순서 등)와 "
           "결과를 어떻게 해석했는지 적으세요. (예: `![서버 로그](../../docs/devlog/img/파일명.png)`)") + "\n")

    w("## 5. 문제 해결 과정 및 새롭게 배운 내용\n")
    if devlog["problem"]:
        w("### 문제 해결 과정 (개발 메모)\n")
        L.extend(devlog["problem"])
        w("")
    w(todo("해결한 문제마다 '수정 전 현상 → 원인(또는 추정 원인) → 시도·수정 내용 → 수정 후 달라진 결과와 그 이유' "
           "순서로 정리하세요. 해결하지 못한 문제는 6번으로 옮깁니다.") + "\n")
    if checks:
        w("### 이번 주 완료 기준 (테스트 시나리오)\n")
        L.extend(check_list(checks))
        w("")
    w(todo("정상 동작이라고 판단한 테스트 조건과 근거(위 완료 기준을 실제로 어떻게 돌렸고 무엇을 봤는지), 그리고 아직 시험해 보지 않은 다른 예외 상황"
           "(예: 접속 중 강제 종료, 동시에 같은 방 입장)을 적으세요.") + "\n")
    if devlog["ai"]:
        w("### 생성형 AI 활용과 이해한 내용\n")
        L.extend(devlog["ai"])
        w("")
    w(todo("생성형 AI의 도움을 받았다면 어떤 문제로 무엇을 물었고, 생성된 코드를 어떻게 이해해 본인 코드로 "
           "만들었는지(그대로 쓰지 않고 바꾼 점) 적으세요. 사용하지 않았다면 이 줄을 지우세요.") + "\n")
    if devlog["learned"]:
        w("### 새롭게 배운 내용\n")
        L.extend(devlog["learned"])
        w("")
    else:
        w(todo("이번 주에 새로 배우거나 이해한 내용을 적으세요.") + "\n")

    w("## 6. 남은 문제와 다음 계획\n")
    left = [t for d, t in mine + together + checks if not d]
    if left:
        w("### 계획 중 끝내지 못한 항목\n")
        L.extend(f"- {t}" for t in left)
        w("")
        w(todo("항목마다 못 끝낸 이유(막힌 지점·추정 원인)와 다음 주 처리 방법을 적으세요. PLAN.md 다음 주 절에 (이월)로 옮기세요.") + "\n")
    nxt_mine = plan_items(next_plan, member)
    if nxt_mine:
        w(f"### 다음 주 내 담당 ({next_plan['title'] or f'{week + 1}주차'})\n")
        L.extend(f"- {t}" for _, t in nxt_mine)
        w("")
    if devlog["next"]:
        L.extend(devlog["next"])
        w("")
    nxt = cfg.get("schedule", {}).get(str(week + 1))
    if nxt:
        w(f"- 제안서상 다음 주 목표: {nxt}\n")
    w(todo("아직 이해하지 못했거나 해결하지 못한 내용을 적으세요. 미해결 문제는 현상 → 추정 원인 → "
           "다음에 시도할 방법 순서로 씁니다.") + "\n")

    if devlog["etc"]:
        w("## (참고) 기타 devlog 메모\n")
        L.extend(devlog["etc"])
        w("")

    w("---\n")
    w("## 부록: 이번 주 커밋 내역\n")
    if commits:
        w("| 날짜 | 커밋 | 메시지 |")
        w("|---|---|---|")
        for c in commits:
            w(f"| {c.date} | `{c.hash[:7]}` | {c.subject.replace('|', '/')} |")
    else:
        w("(없음)")
    return "\n".join(L) + "\n"


# ── 내보내기 ───────────────────────────────────────────────────────────────
def export_docx(md: Path) -> Path | None:
    if not shutil.which("pandoc"):
        print("  · pandoc이 없어 .docx 변환을 건너뜁니다.")
        return None
    out = md.with_suffix(".docx")
    subprocess.run(["pandoc", md.name, "-o", out.name, f"--resource-path=.{os.pathsep}{md.parent}"],
                   cwd=md.parent, check=True)
    return out


def export_pdf(docx: Path) -> Path | None:
    office = shutil.which("soffice") or shutil.which("libreoffice")
    if not office:
        print("  · LibreOffice(soffice)가 없어 PDF 변환을 건너뜁니다. .docx를 Word에서 PDF로 저장하세요.")
        return None
    subprocess.run([office, "--headless", "--convert-to", "pdf", "--outdir", str(docx.parent), str(docx)],
                   check=True, capture_output=True)
    return docx.with_suffix(".pdf")


def export_zip(repo: Path, ref: str, out: Path) -> list[str]:
    """마감 시점 커밋의 파일을 압축한다. .git(커밋 이력)은 들어가지 않고,
    .gitattributes 의 export-ignore 파일(팀 운영 파일)도 뺀다.
    --worktree-attributes: 예전 커밋을 압축해도 지금의 제외 규칙을 적용한다."""
    git(repo, "archive", "--worktree-attributes", "--format=zip",
        f"--prefix={repo.resolve().name}/", "-o", str(out), ref)
    import re
    import zipfile
    with zipfile.ZipFile(out) as z:
        names = [n for n in z.namelist() if not n.endswith("/")]
        prefix = f"{repo.resolve().name}/"
        cp = prefix + ".classpath"
        if cp not in names:
            return names
        entries = {n: z.read(n) for n in z.namelist()}
    # export-ignore 로 뺀 소스 폴더(예: test)가 .classpath 에 남아 있으면 Eclipse 에서 빌드 오류가 나므로 그 줄을 지운다.
    xml = entries[cp].decode("utf-8")

    def keep(m: re.Match) -> bool:
        return any(n.startswith(prefix + m.group(1) + "/") for n in names)

    xml = re.sub(r'[ \t]*<classpathentry kind="src" path="([^"]+)"/>\n',
                 lambda m: m.group(0) if keep(m) else "", xml)
    entries[cp] = xml.encode("utf-8")
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        for n, data in entries.items():
            z.writestr(n, data)
    return names


# ── main ───────────────────────────────────────────────────────────────────
def find_member(cfg: dict, repo: Path, key: str | None) -> dict:
    members = cfg["members"]
    if key:
        for m in members:
            if key in (m["id"], m["name"], m["student_id"]):
                return m
        raise SystemExit(f"--member '{key}' 를 report_config.json 에서 찾을 수 없습니다.")
    email = git(repo, "config", "user.email").strip()
    for m in members:
        if email in m.get("emails", []):
            return m
    raise SystemExit(f"git 이메일 {email!r} 이 report_config.json 에 없습니다. "
                     "본인 항목의 emails 에 추가하거나 --member 를 지정하세요.")


def main(argv: list[str] | None = None) -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    repo = Path(__file__).resolve().parent.parent
    ap = argparse.ArgumentParser(description="git 이력 + devlog 기반 주간 보고서 초안 생성")
    ap.add_argument("--week", type=int, help="보고 주차 (기본: 오늘 기준 자동)")
    ap.add_argument("--member", help="id·이름·학번 중 하나 (기본: git user.email 로 판별)")
    ap.add_argument("--since", help="기간 시작 덮어쓰기 (YYYY-MM-DD[THH:MM])")
    ap.add_argument("--until", help="기간 끝 덮어쓰기 (YYYY-MM-DD[THH:MM], 미포함)")
    ap.add_argument("--zip", action="store_true", help="기간 끝 시점의 프로젝트 압축본 생성")
    ap.add_argument("--docx", action="store_true", help="pandoc 으로 .docx 변환")
    ap.add_argument("--pdf", action="store_true", help=".docx 를 LibreOffice 로 PDF 변환 (--docx 포함)")
    ap.add_argument("--force", action="store_true", help="이미 작성 중인 보고서 .md 를 덮어쓰고 새로 생성")
    ap.add_argument("--which", action="store_true", help="주차와 기간만 출력")
    args = ap.parse_args(argv)

    cfg = json.loads((repo / "tools" / "report_config.json").read_text(encoding="utf-8"))
    week = args.week or current_week(cfg)
    since, until = week_window(cfg, week)
    if args.since:
        since = datetime.fromisoformat(args.since)
    if args.until:
        until = datetime.fromisoformat(args.until)
    if args.which:
        print(f"{week}주차: {since:%Y-%m-%d %H:%M} ~ {until:%Y-%m-%d %H:%M} (미포함)")
        return 0

    member = find_member(cfg, repo, args.member)
    commits = drop_hidden(repo, collect_commits(repo, member, since, until))
    hunks = collect_java_hunks(repo, commits)
    devlog_path = repo / "docs" / "devlog" / f"{member['id']}.md"
    out_dir = repo / "reports" / f"week{week:02d}"
    out_dir.mkdir(parents=True, exist_ok=True)
    sections = {t: rebase_images(ls, devlog_path.parent, out_dir)
                for t, ls in parse_devlog(devlog_path, since, until).items()}
    files = summarize_files(commits)

    plan_path = repo / "docs" / "PLAN.md"
    plan, next_plan = parse_plan(plan_path, week), parse_plan(plan_path, week + 1)
    md = render(cfg, member, week, since, until, commits, files,
                changed_symbols(hunks), pick_excerpts(hunks), devlog_group(sections),
                plan, next_plan)
    base = f"{member['student_id']}_{member['name']}_{week}주차_보고서"
    md_path = out_dir / f"{base}.md"
    kept = md_path.exists() and not args.force
    if not kept:
        md_path.write_text(md, encoding="utf-8")

    facts = {
        "guide": "docs/REPORT_GUIDE.md",
        "week": week, "since": since.isoformat(), "until": until.isoformat(),
        "member": member, "plan": cfg.get("schedule", {}).get(str(week)),
        "commits": [c.__dict__ for c in commits], "files": files,
        "symbols": changed_symbols(hunks), "devlog": sections,
        "plan": plan, "next_plan": next_plan,
    }
    (out_dir / f"{member['id']}_facts.json").write_text(
        json.dumps(facts, ensure_ascii=False, indent=2), encoding="utf-8")

    print(f"{week}주차 · {member['name']} · {since:%m-%d %H:%M} ~ {until:%m-%d %H:%M}")
    print(f"  커밋 {len(commits)}개 · 파일 {len(files)}개 · devlog 항목 {len(sections)}개")
    print(f"  → {md_path.relative_to(repo)}" + ("  (이미 있어 유지 · 새로 만들려면 --force)" if kept else ""))
    if not commits:
        print("  ⚠ 이 기간에 본인 커밋이 없습니다. git user.email 과 report_config.json 을 확인하세요.")

    if args.docx or args.pdf:
        docx = export_docx(md_path)
        if docx:
            print(f"  → {docx.relative_to(repo)}")
            if args.pdf and (pdf := export_pdf(docx)):
                print(f"  → {pdf.relative_to(repo)}")
    if args.zip:
        ref = snapshot_ref(repo, until)
        if ref:
            zpath = out_dir / f"{repo.name}_{week}주차_{member['student_id']}.zip"
            names = export_zip(repo, ref, zpath)
            leaked = hidden_paths(repo, [n.split("/", 1)[1] for n in names])
            print(f"  · 압축본 파일 {len(names)}개 (커밋 이력·팀 운영 파일 제외)")
            if leaked:
                print(f"  ⚠ 제외해야 할 파일이 들어갔습니다: {sorted(leaked)}")
            print(f"  → {zpath.relative_to(repo)} (커밋 {ref[:7]} 시점)")
        else:
            print("  · 기간 끝 이전 커밋이 없어 zip 을 만들지 않았습니다.")
    print(f"\n남은 일: 보고서의 {WRITE} 자리를 채우고 실행 화면을 넣으세요.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
