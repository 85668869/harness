#!/usr/bin/env python3
"""需求执行看板生成器（零依赖）。

扫描 requirements/*/state.data（引擎持久化的管道格式），生成自包含 dashboard.html：
按生命周期分列的看板 + 每个需求的流转时间线 + 返工/门禁/状态徽章。
用法：python3 tools/dashboard.py   → 产出 产研能效系统/dashboard.html
"""
import html
import glob
import os
from datetime import datetime

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# 生命周期 → 看板列
COLUMNS = [
    ("需求 / 澄清", {"REQUIREMENT_RECEIVED", "CLARIFYING", "CLARIFIED"}),
    ("方案 / 拆解", {"DESIGNING", "DESIGN_REVIEW_PASSED", "TASK_SPLITTING", "STORY_READY"}),
    ("编码", {"CODING", "CODE_REVIEW_PASSED"}),
    ("测试", {"TESTING", "TEST_PASSED", "TEST_SKIPPED"}),
    ("评测", {"EVALUATING", "EVAL_PASSED"}),
    ("部署 / 完成", {"DEPLOYING", "COMPLETED"}),
]

STATUS_LABEL = {
    "COMPLETED": ("已完成", "ok"),
    "IN_PROGRESS": ("进行中", "run"),
    "AWAITING_HUMAN": ("待人工确认", "wait"),
    "ABORTED": ("已中止", "abort"),
}


def parse_state(path):
    r = {"transitions": [], "retryCount": 0, "status": None}
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line:
                continue
            p = line.split("|")
            k = p[0]
            if k == "transition" and len(p) >= 6:
                r["transitions"].append(
                    {"from": p[1], "to": p[2], "at": p[3], "reason": p[4], "by": p[5]})
            elif k == "retryCount":
                r["retryCount"] = int(p[1]) if p[1].isdigit() else 0
            elif len(p) >= 2:
                r[k] = p[1]
    # 引擎写的 state.data 没有 status 行 → 按当前状态推断
    if not r.get("status"):
        r["status"] = "COMPLETED" if r.get("current") == "COMPLETED" else "IN_PROGRESS"
    return r


def column_of(state):
    for i, (_, states) in enumerate(COLUMNS):
        if state in states:
            return i
    return 0


def esc(s):
    return html.escape(str(s))


def card_html(r):
    label, cls = STATUS_LABEL.get(r.get("status", ""), (r.get("status", ""), "run"))
    retry = r.get("retryCount", 0)
    retry_badge = f'<span class="badge retry">返工 {retry}</span>' if retry else ""
    rows = ""
    for t in r["transitions"][-6:]:
        rework = "rw" if "rework" in t["reason"] or "ABORTED" in t["reason"] else ""
        rows += (f'<li class="{rework}"><span class="tt">{esc(t["at"][11:16])}</span>'
                 f'<span class="tf">{esc(t["from"])}→{esc(t["to"])}</span>'
                 f'<span class="tr">{esc(t["reason"])}</span></li>')
    return f"""
    <div class="card">
      <div class="card-h">
        <span class="rid">#{esc(r.get('id','?'))}</span>
        <span class="rname">{esc(r.get('name','(未命名)'))}</span>
        <span class="badge lvl">{esc(r.get('level',''))}</span>
      </div>
      <div class="card-s">
        <span class="badge state">{esc(r.get('current',''))}</span>
        <span class="badge st-{cls}">{esc(label)}</span>
        {retry_badge}
      </div>
      <ul class="tl">{rows}</ul>
    </div>"""


def main():
    files = sorted(glob.glob(os.path.join(ROOT, "requirements", "*", "state.data")))
    reqs = [parse_state(f) for f in files]

    cols_cards = [[] for _ in COLUMNS]
    for r in reqs:
        cols_cards[column_of(r.get("current", ""))].append(r)

    total = len(reqs)
    done = sum(1 for r in reqs if r.get("status") == "COMPLETED")
    aborted = sum(1 for r in reqs if r.get("status") == "ABORTED")
    waiting = sum(1 for r in reqs if r.get("status") == "AWAITING_HUMAN")
    reworks = sum(r.get("retryCount", 0) for r in reqs)
    gen = datetime.now().strftime("%Y-%m-%d %H:%M")

    columns_html = ""
    for i, (title, _) in enumerate(COLUMNS):
        cards = "".join(card_html(r) for r in cols_cards[i]) or '<div class="empty">—</div>'
        columns_html += f'<div class="col"><div class="col-h">{esc(title)}<span class="cnt">{len(cols_cards[i])}</span></div>{cards}</div>'

    doc = f"""<!doctype html><html lang="zh"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>产研能效系统 · 需求执行看板</title>
<style>
:root {{ --bg:#faf9f5; --fg:#1a1a19; --mut:#6b6a63; --card:#fff; --line:#e5e3da; --accent:#1d9e75; }}
@media (prefers-color-scheme: dark) {{
  :root {{ --bg:#1a1a19; --fg:#ececec; --mut:#9a988f; --card:#242422; --line:#38372f; --accent:#5dcaa5; }}
}}
* {{ box-sizing:border-box; }}
body {{ margin:0; font:14px/1.5 -apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC",sans-serif;
  background:var(--bg); color:var(--fg); padding:20px; }}
h1 {{ font-size:18px; margin:0 0 2px; }}
.sub {{ color:var(--mut); font-size:12px; margin-bottom:16px; }}
.summary {{ display:flex; gap:10px; flex-wrap:wrap; margin-bottom:18px; }}
.stat {{ background:var(--card); border:1px solid var(--line); border-radius:10px; padding:10px 14px; min-width:84px; }}
.stat .n {{ font-size:22px; font-weight:600; }}
.stat .l {{ font-size:11px; color:var(--mut); }}
.board {{ display:grid; grid-template-columns:repeat(6,minmax(200px,1fr)); gap:12px; overflow-x:auto; }}
.col {{ background:transparent; }}
.col-h {{ font-size:12px; font-weight:600; color:var(--mut); padding:4px 2px 8px; display:flex; justify-content:space-between; border-bottom:2px solid var(--line); margin-bottom:10px; }}
.cnt {{ background:var(--line); border-radius:10px; padding:0 7px; }}
.card {{ background:var(--card); border:1px solid var(--line); border-radius:10px; padding:11px; margin-bottom:10px; }}
.card-h {{ display:flex; align-items:baseline; gap:6px; margin-bottom:7px; }}
.rid {{ color:var(--mut); font-size:12px; }}
.rname {{ font-weight:600; flex:1; }}
.card-s {{ display:flex; gap:5px; flex-wrap:wrap; margin-bottom:8px; }}
.badge {{ font-size:11px; padding:1px 7px; border-radius:20px; border:1px solid var(--line); color:var(--mut); }}
.badge.state {{ font-family:ui-monospace,monospace; color:var(--fg); }}
.badge.lvl {{ font-size:10px; }}
.badge.retry {{ color:#993c1d; border-color:#f0997b; }}
.st-ok {{ color:var(--accent); border-color:var(--accent); }}
.st-run {{ color:#185fa5; border-color:#85b7eb; }}
.st-wait {{ color:#854f0b; border-color:#efaf27; }}
.st-abort {{ color:#a32d2d; border-color:#f09595; }}
.tl {{ list-style:none; margin:0; padding:0; border-left:2px solid var(--line); }}
.tl li {{ font-size:11px; padding:2px 0 2px 9px; position:relative; color:var(--mut); }}
.tl li::before {{ content:""; position:absolute; left:-5px; top:8px; width:6px; height:6px; border-radius:50%; background:var(--line); }}
.tl li.rw::before {{ background:#e24b4a; }}
.tt {{ color:var(--fg); font-family:ui-monospace,monospace; margin-right:5px; }}
.tf {{ font-family:ui-monospace,monospace; }}
.tr {{ display:block; padding-left:0; }}
.empty {{ color:var(--line); text-align:center; padding:20px 0; }}
</style></head><body>
<h1>产研能效系统 · 需求执行看板</h1>
<div class="sub">数据源：requirements/*/state.data ｜ 生成时间：{gen} ｜ 运行 <code>python3 tools/dashboard.py</code> 刷新</div>
<div class="summary">
  <div class="stat"><div class="n">{total}</div><div class="l">需求总数</div></div>
  <div class="stat"><div class="n" style="color:var(--accent)">{done}</div><div class="l">已完成</div></div>
  <div class="stat"><div class="n" style="color:#854f0b">{waiting}</div><div class="l">待人工</div></div>
  <div class="stat"><div class="n" style="color:#a32d2d">{aborted}</div><div class="l">已中止</div></div>
  <div class="stat"><div class="n">{reworks}</div><div class="l">累计返工</div></div>
</div>
<div class="board">{columns_html}</div>
</body></html>"""

    out = os.path.join(ROOT, "dashboard.html")
    with open(out, "w", encoding="utf-8") as f:
        f.write(doc)
    print(f"生成: {out}  （{total} 个需求）")


if __name__ == "__main__":
    main()
