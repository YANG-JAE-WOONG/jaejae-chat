#!/usr/bin/env python3
"""docs/PLAN.md → 팀원에게 보내기 좋은 A4 PDF (reports/재재_주차별_개발계획.pdf).

    python3 tools/plan_pdf.py

pandoc 으로 Markdown 을 HTML 로 바꾸고, Chrome(headless)으로 PDF 를 인쇄한다.
- 맨 위 안내 인용문(보고서 툴용 메모)은 빼고, 접힌 'AI에게 줄 작업 설명'은 펼친 상태로 인쇄한다.
- 1쪽: 한눈에 보기 + AI 사용 규칙, 그 뒤로 주차마다 새 쪽.
필요: pandoc, Google Chrome(또는 Chromium). 표준 라이브러리만 사용.
"""

from __future__ import annotations

import re
import shutil
import subprocess
import sys
import tempfile
from datetime import date
from pathlib import Path

CHROME_CANDIDATES = [
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
    r"C:\Program Files\Google\Chrome\Application\chrome.exe",
    r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe",
    "google-chrome", "chromium", "chromium-browser",
]

CSS = """
@page { size: A4; margin: 14mm 13mm 16mm; }
:root {
  --ink: #1b2230; --muted: #5d6677; --line: #d9dee6; --soft: #f3f5f8;
  --server: #1f5fbf; --server-soft: #e8effb; --client: #b5530f; --client-soft: #fbefe5;
  --together: #3c4658; --ok: #2c7a4b; --alert: #b4232f;
}
* { box-sizing: border-box; }
html { -webkit-print-color-adjust: exact; print-color-adjust: exact; }
body { margin: 0; color: var(--ink); font: 10.2pt/1.6 "IBM Plex Sans KR", "Apple SD Gothic Neo", "Malgun Gothic", sans-serif; }
code, pre { font-family: "IBM Plex Mono", ui-monospace, Menlo, Consolas, monospace; }
.cover { display: flex; justify-content: space-between; align-items: flex-end; gap: 12px;
  border-bottom: 2px solid var(--ink); padding-bottom: 8px; margin-bottom: 14px; }
.cover .eyebrow { font-size: 8.5pt; color: var(--muted); letter-spacing: .04em; }
.cover h1 { margin: 2px 0 0; font-size: 19pt; line-height: 1.25; }
.cover .who { text-align: right; font-size: 9pt; white-space: nowrap; }
.tag { display: inline-block; border-radius: 99px; padding: 1px 9px; font-weight: 600; margin-left: 4px; }
.tag.s { background: var(--server-soft); color: var(--server); }
.tag.c { background: var(--client-soft); color: var(--client); }
h2 { font-size: 13pt; margin: 18px 0 8px; padding-bottom: 3px; border-bottom: 1px solid var(--line); }
h3 { font-size: 13.5pt; margin: 0 0 4px; break-before: page; padding: 8px 12px; background: var(--ink); color: #fff; border-radius: 6px; }
h4 { font-size: 10.5pt; margin: 12px 0 4px; }
h4.s { color: var(--server); } h4.c { color: var(--client); } h4.t { color: var(--together); } h4.d { color: var(--ok); }
p { margin: 4px 0 8px; }
ul, ol { margin: 4px 0 8px; padding-left: 1.3em; }
li { margin: 2px 0; }
ul.task-list, ul:has(> li > input[type=checkbox]) { list-style: none; padding-left: .2em; }
input[type=checkbox] { width: 11px; height: 11px; margin: 0 6px 0 0; vertical-align: -1px; accent-color: var(--ok); }
table { width: 100%; border-collapse: collapse; margin: 6px 0 10px; font-size: 9.2pt; break-inside: avoid; }
th, td { border: 1px solid var(--line); padding: 5px 7px; text-align: left; vertical-align: top; }
th { background: var(--soft); font-weight: 600; }
td:first-child, th:first-child { white-space: nowrap; }
.keep-next { break-after: avoid; break-before: page; }
strong { font-weight: 700; }
code { font-size: 8.8pt; background: var(--soft); padding: 0 3px; border-radius: 3px; }
pre { white-space: pre-wrap; word-break: break-all; font-size: 8.2pt; line-height: 1.5; background: var(--soft);
  border: 1px solid var(--line); border-radius: 6px; padding: 9px 11px; break-inside: avoid; }
pre code { background: none; padding: 0; }
blockquote { margin: 6px 0; padding: 6px 12px; border-left: 3px solid var(--alert); background: #fdf1f1; }
details { display: block; margin-top: 14px; border: 1px solid var(--client); border-radius: 8px; padding: 0 12px 6px;
  background: linear-gradient(var(--client-soft), var(--client-soft)) top / 100% 30px no-repeat; }
summary { display: block; list-style: none; font-weight: 700; color: var(--client); height: 30px; line-height: 30px; margin: 0 -12px 6px; padding: 0 12px; }
summary::-webkit-details-marker { display: none; }
.week-note { color: var(--muted); }
.ref { margin-top: 14px; border: 1px solid var(--line); border-left: 3px solid var(--together); border-radius: 6px;
  padding: 8px 12px 4px; background: var(--soft); break-inside: avoid; font-size: 9.6pt; }
.ref-t { font-weight: 700; color: var(--together); margin-bottom: 2px; }
.ref ul { margin: 2px 0 4px; }
a { color: inherit; text-decoration: none; }
"""

FONTS = ('<link rel="stylesheet" href="https://fonts.googleapis.com/css2?'
         'family=IBM+Plex+Mono:wght@400;500&family=IBM+Plex+Sans+KR:wght@400;600;700&display=swap">')


def find_chrome() -> str | None:
    for c in CHROME_CANDIDATES:
        if Path(c).exists() or shutil.which(c):
            return shutil.which(c) or c
    return None


def strip_intro(md: str) -> str:
    """첫 `## ` 제목 전까지의 인용문(보고서 툴·체크박스 안내)과 맨 위 `# ` 제목은 PDF 에서 뺀다."""
    head, sep, rest = md.partition("\n## ")
    head = "\n".join(l for l in head.splitlines() if not l.startswith(">") and not l.startswith("# "))
    return head + sep + rest


def postprocess(html: str, roles: dict[str, str]) -> str:
    html = html.replace("<details>", "<details open>")
    html = re.sub(r"<summary>\s*▶\s*", "<summary>", html)
    labels = {"서버": ("s", f"서버 · {roles.get('서버', '')}"), "클라이언트": ("c", f"클라이언트 · {roles.get('클라이언트', '')}"),
              "함께": ("t", "함께"), "완료 기준": ("d", "완료 기준 (같이 실행해서 확인)")}
    for name, (cls, text) in labels.items():
        html = re.sub(rf"<h4([^>]*)>{name}</h4>", rf'<h4 class="{cls}"\1>{text.rstrip(" ·")}</h4>', html)
    # 역할·담당자 표(2열짜리)는 머리말에 이미 있으므로 뺀다
    html = re.sub(r"<table>\s*<thead>\s*<tr[^>]*>\s*<th>역할</th>.*?</table>", "", html, count=1, flags=re.S)
    # '공통 틀' 설명은 틀(코드 블록)과 같은 쪽에, '주차별 계획' 제목은 주차마다 머리띠가 있으니 뺀다
    html = re.sub(r"<p><strong>공통 틀</strong>", '<p class="keep-next"><strong>공통 틀</strong>', html, count=1)
    html = re.sub(r"<h2[^>]*>주차별 계획</h2>", "", html, count=1)
    # '참고할 곳' 문단 + 목록을 상자로 묶는다
    html = re.sub(r"<p><strong>참고할 곳</strong></p>\s*(<ul>.*?</ul>)",
                  r'<div class="ref"><div class="ref-t">참고할 곳</div>\1</div>', html, flags=re.S)
    # 주차 제목 바로 아래 한 줄 설명을 회색으로
    html = re.sub(r"(</h3>\s*)<p>", r'\1<p class="week-note">', html)
    return html


def main() -> int:
    repo = Path(__file__).resolve().parent.parent
    src = repo / "docs" / "PLAN.md"
    out_dir = repo / "reports"
    out_dir.mkdir(exist_ok=True)
    out = out_dir / "재재_주차별_개발계획.pdf"

    if not shutil.which("pandoc"):
        print("pandoc 이 필요합니다."); return 1
    chrome = find_chrome()
    if not chrome:
        print("Google Chrome 이 필요합니다."); return 1

    md = src.read_text(encoding="utf-8")
    roles = dict(re.findall(r"^\|\s*(서버|클라이언트)\s*\|\s*([^|]*?)\s*\|", md, flags=re.M))
    body = subprocess.run(["pandoc", "-f", "gfm", "-t", "html5"], input=strip_intro(md),
                          capture_output=True, text=True, encoding="utf-8", check=True).stdout
    body = postprocess(body, roles)
    cover = f"""<header class="cover">
  <div><div class="eyebrow">네트워크프로그래밍 텀프로젝트 · 팀 재재 (16조) · {date.today():%Y-%m-%d} 기준</div>
  <h1 class="title">채팅방 · 이모티콘 · 투표 채팅<br>주차별 개발 계획</h1></div>
  <div class="who"><span class="tag s">서버 · {roles.get('서버', '')}</span><span class="tag c">클라이언트 · {roles.get('클라이언트', '')}</span></div>
</header>"""
    page = (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>재재 주차별 개발 계획</title>'
            f'{FONTS}<style>{CSS}</style></head><body>{cover}{body}</body></html>')

    with tempfile.TemporaryDirectory() as tmp:
        html_path = Path(tmp) / "plan.html"
        html_path.write_text(page, encoding="utf-8")
        subprocess.run([chrome, "--headless=new", "--disable-gpu", "--no-pdf-header-footer",
                        "--virtual-time-budget=10000", f"--print-to-pdf={out}", html_path.as_uri()],
                       capture_output=True, check=True)
    print(f"→ {out.relative_to(repo)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
