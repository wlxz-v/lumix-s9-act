import subprocess, re, io, sys, html
ADB = "D:/DSH/android-sdk/platform-tools/adb.exe"
DEV = "emulator-5554"

def sh(*a):
    return subprocess.run([ADB, "-s", DEV] + list(a), capture_output=True)

sh("shell", "uiautomator", "dump", "/sdcard/w.xml")
xml = sh("exec-out", "cat", "/sdcard/w.xml").stdout.decode("utf-8", "replace")
io.open("wip/_w.xml", "w", encoding="utf-8").write(xml)
best = None
for m in re.finditer(r"<node[^>]*>", xml):
    t = m.group(0)
    if 'class="android.widget.TextView"' not in t:
        continue
    txt = re.search(r'text="([^"]*)"', t)
    if not txt:
        continue
    s = html.unescape(txt.group(1))
    if "载荷 OK" in s or "▶" in s or "✔" in s or "✘" in s:
        if best is None or len(s) > len(best):
            best = s
if best is None:
    print("(no log textview found)")
else:
    print(best)

# 按钮状态：自检是否仍在跑
for m in re.finditer(r"<node[^>]*>", xml):
    t = m.group(0)
    if "离线自检" in t or "取消当前任务" in t:
        name = re.search(r'text="([^"]*)"', t).group(1)
        en = re.search(r'enabled="([^"]*)"', t).group(1)
        print("BTN %-16s enabled=%s" % (name, en))