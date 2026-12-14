#!/usr/bin/env python3
"""ui.py —— 按控件文本/类名精确点击安卓 UI，代替靠猜坐标。

用法：
  ui.py dump                     列出当前页面所有可点/可输入控件：序号 类型 文本 [bounds]
  ui.py tap "保存"               点文本包含"保存"的第 1 个控件中心
  ui.py tapN 2 "从相册"          点匹配的第 N 个
  ui.py edit <序号> <内容>       对第 <序号> 个 EditText 清空并输入
  ui.py ets                      只列 EditText 及其序号和当前文本
环境：需 adb 已在 PATH，设备用 ADB_SERIAL 指定。
"""
import json
import os
import re
import subprocess
import sys
import time

SERIAL = os.environ.get("ADB_SERIAL", "")
ADB = ["adb"] + (["-s", SERIAL] if SERIAL else [])

TMP = "/data/local/tmp/ui.xml"


def dump_xml() -> str:
    subprocess.run(ADB + ["shell", "uiautomator", "dump", TMP],
                   capture_output=True, timeout=60)
    r = subprocess.run(ADB + ["shell", "cat", TMP],
                       capture_output=True, timeout=60)
    return r.stdout.decode("utf-8", "replace")


def nodes():
    s = dump_xml()
    out = []
    for m in re.finditer(r"<node[^>]*>", s):
        n = m.group(0)

        def attr(k):
            mm = re.search(rf'{k}="([^"]*)"', n)
            return mm.group(1) if mm else ""

        b = attr("bounds")
        mb = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", b)
        if not mb:
            continue
        x1, y1, x2, y2 = map(int, mb.groups())
        out.append({
            "cls": attr("class").split(".")[-1],
            "text": attr("text"),
            "desc": attr("content-desc"),
            "clickable": attr("clickable") == "true",
            "cx": (x1 + x2) // 2, "cy": (y1 + y2) // 2,
            "bounds": b,
        })
    return out


def show_all():
    for i, nd in enumerate(nodes()):
        if nd["text"].strip() or nd["cls"] == "EditText" or nd["clickable"]:
            print(f'{i:3d} {nd["cls"]:14s} click={int(nd["clickable"])} '
                  f'text={nd["text"]!r:40s} {nd["bounds"]}')


def show_ets():
    i = 0
    for nd in nodes():
        if nd["cls"] == "EditText":
            print(f'{i}  {nd["text"]!r:30s} {nd["bounds"]}')
            i += 1


def edit_nth(nth: int, content: str):
    ets = [nd for nd in nodes() if nd["cls"] == "EditText"]
    if nth >= len(ets):
        sys.exit(f"只有 {len(ets)} 个输入框，要第 {nth} 个")
    nd = ets[nth]
    subprocess.run(ADB + ["shell", "input", "tap", str(nd["cx"]), str(nd["cy"])])
    time.sleep(0.6)
    # 全选删除：移动到行尾再退格，长度按旧文本估
    subprocess.run(ADB + ["shell", "input", "keyevent", "123"])  # MOVE_END
    old = nd["text"]
    n_del = max(len(old), 1)
    subprocess.run(ADB + ["shell", "input", "keyevent"] +
                   ["67"] * n_del)
    time.sleep(0.4)
    if content:
        subprocess.run(ADB + ["shell", "input", "text", content])
    time.sleep(0.4)
    subprocess.run(ADB + ["shell", "input", "keyevent", "4"])  # 收键盘
    time.sleep(0.8)


def tap_text(needle: str, nth: int = 0, clickable_only=False):
    cands = [nd for nd in nodes()
             if needle in (nd["text"] or "") and (nd["clickable"] or not clickable_only)]
    if not cands:
        sys.exit(f"没找到含 {needle!r} 的控件")
    nd = cands[min(nth, len(cands) - 1)]
    subprocess.run(ADB + ["shell", "input", "tap", str(nd["cx"]), str(nd["cy"])])
    time.sleep(0.8)


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "dump"
    if cmd == "dump":
        show_all()
    elif cmd == "ets":
        show_ets()
    elif cmd == "edit":
        edit_nth(int(sys.argv[2]), sys.argv[3])
    elif cmd == "tap":
        tap_text(sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 0)
    elif cmd == "json":
        print(json.dumps(nodes(), ensure_ascii=False, indent=1))
    else:
        sys.exit("未知命令")
