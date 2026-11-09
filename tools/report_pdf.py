#!/usr/bin/env python3
"""주간 보고서 .md → 제출용 A4 PDF (같은 폴더, 같은 이름).

    python3 tools/report_pdf.py reports/week10/2191051_양재웅_10주차_보고서.md

pandoc 으로 HTML 을 만들고 Chrome(headless)으로 인쇄한다. HTML 주석은 빠진다.
✍️ 표시가 남아 있으면 경고만 하고 PDF 는 만든다 (미리보기용).
"""

from __future__ import annotations

import re
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from plan_pdf import FONTS, find_chrome  # noqa: E402

CSS = """
@page { size: A4; margin: 16mm 15mm 16mm; }
:root { --ink: #1b2230; --muted: #5d6677; --line: #d4d9e1; --soft: #f3f5f8; }
html { -webkit-print-color-adjust: exact; print-color-adjust: exact; }
body { margin: 0; color: var(--ink); font: 10pt/1.65 "IBM Plex Sans KR", "Apple SD Gothic Neo", "Malgun Gothic", sans-serif; }
code, pre { font-family: "IBM Plex Mono", ui-monospace, Menlo, Consolas, monospace; }
h1 { font-size: 17pt; margin: 0 0 10px; padding-bottom: 6px; border-bottom: 2px solid var(--ink); }
h2 { font-size: 13pt; margin: 22px 0 8px; padding-bottom: 3px; border-bottom: 1px solid var(--line); break-after: avoid; }
h3 { font-size: 11pt; margin: 16px 0 6px; break-after: avoid; }
p { margin: 4px 0 8px; }
ul, ol { margin: 4px 0 8px; padding-left: 1.3em; }
li { margin: 2px 0; }
table { width: 100%; border-collapse: collapse; margin: 6px 0 12px; font-size: 9pt; break-inside: avoid; }
th, td { border: 1px solid var(--line); padding: 5px 7px; text-align: left; vertical-align: top; }
th { background: var(--soft); font-weight: 600; }
code { font-size: 8.6pt; background: var(--soft); padding: 0 3px; border-radius: 3px; }
pre { white-space: pre-wrap; word-break: break-all; font-size: 8.2pt; line-height: 1.45; background: var(--soft);
  border: 1px solid var(--line); border-radius: 5px; padding: 8px 10px; break-inside: avoid; }
pre code { background: none; padding: 0; }
blockquote { margin: 6px 0; padding: 4px 12px; border-left: 3px solid #b4232f; background: #fdf1f1; }
hr { border: 0; border-top: 1px solid var(--line); margin: 18px 0; }
"""


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__)
        return 1
    md_path = Path(sys.argv[1]).resolve()
    chrome = find_chrome()
    if not chrome:
        print("Google Chrome 이 필요합니다.")
        return 1
    md = re.sub(r"<!--.*?-->", "", md_path.read_text(encoding="utf-8"), flags=re.S)
    left = md.count("✍️")
    body = subprocess.run(["pandoc", "-f", "gfm", "-t", "html5"], input=md, capture_output=True,
                          text=True, encoding="utf-8", check=True).stdout
    page = (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{md_path.stem}</title>'
            f'{FONTS}<style>{CSS}</style></head><body>{body}</body></html>')
    out = md_path.with_suffix(".pdf")
    with tempfile.TemporaryDirectory() as tmp:
        html = Path(tmp) / "report.html"
        html.write_text(page, encoding="utf-8")
        subprocess.run([chrome, "--headless=new", "--disable-gpu", "--no-pdf-header-footer",
                        "--virtual-time-budget=10000", f"--print-to-pdf={out}", html.as_uri()],
                       capture_output=True, check=True)
    print(f"→ {out}")
    if left:
        print(f"⚠ ✍️ 표시가 {left}개 남아 있습니다. 채운 뒤 다시 실행하세요.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
