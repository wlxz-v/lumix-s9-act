import subprocess, re, sys, time, io
ADB = "D:/DSH/android-sdk/platform-tools/adb.exe"
DEV = "emulator-5554"
PKG = "io.wlxz.s9act"

def sh(*args):
    return subprocess.run([ADB, "-s", DEV] + list(args), capture_output=True)

def dump():
    sh("shell", "uiautomator", "dump", "/sdcard/w.xml")
    out = sh("exec-out", "cat", "/sdcard/w.xml").stdout.decode("utf-8", "replace")
    io.open("wip/_w.xml", "w", encoding="utf-8").write(out)
    nodes = []
    for m in re.finditer(r"<node[^>]*>", out):
        t = m.group(0)
        txt = re.search(r'text="([^"]*)"', t)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', t)
        cls = re.search(r'class="([^"]*)"', t)
        if txt and txt.group(1) and b:
            x1, y1, x2, y2 = map(int, b.groups())
            nodes.append((txt.group(1), (x1 + x2) // 2, (y1 + y2) // 2, cls.group(1).split(".")[-1] if cls else "?"))
    return nodes

def show():
    for t, x, y, c in dump():
        print("%-14s %-44s @%d,%d" % (c, t[:44], x, y))

def tap_text(sub):
    for attempt in range(8):
        nodes = dump()
        hit = [n for n in nodes if sub in n[0]]
        if hit:
            t, x, y, c = hit[0]
            print("TAP", repr(t), x, y)
            sh("shell", "input", "tap", str(x), str(y))
            return True
        print("not found (try %d), scrolling" % attempt)
        sh("shell", "input", "swipe", "360", "1000", "360", "400", "300")
        time.sleep(0.6)
    print("FAILED to find", sub)
    return False

def log():
    out = sh("exec-out", "cat", "/sdcard/Android/data/%s/files/s9act.log" % PKG).stdout.decode("utf-8", "replace")
    print(out if out.strip() else "(log empty or unreadable)")

mode = sys.argv[1] if len(sys.argv) > 1 else "show"
if mode == "show":
    show()
elif mode == "tap":
    tap_text(sys.argv[2])
elif mode == "log":
    log()
elif mode == "scroll":
    sh("shell", "input", "swipe", "360", "1000", "360", "400", "300")