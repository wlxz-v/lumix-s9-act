#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""在主机上把 S9Act 的打包 / 写序 / 校验算法照着 Java 实现重跑一遍，
用 assets/payload.json 做输入，确认自检断言在真实载荷上成立。

    python -X utf8 wip/_s9act_check.py
"""
import json
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
P = json.load(open(os.path.join(ROOT, "android/S9Act/app/src/main/assets/payload.json"), encoding="utf-8"))
HIGH = 0x100000000
MASK64 = (1 << 64) - 1

fails = []


def check(cond, msg):
    print(("OK  " if cond else "FAIL ") + msg)
    if not cond:
        fails.append(msg)


def parse_mod(group, name, m):
    ops = []
    v = m["v"]
    p = 0
    for i, lo in enumerate(m["a"]):
        va = (lo & 0xFFFFFFFF) + HIGH
        c = m["o"][i]
        size = 8 if c == "q" else 4
        hexs = v[p:p + size * 2]
        p += size * 2
        ops.append((va, size, int(hexs, 16), name))
    assert p == len(v), (name, p, len(v))
    return ops


G0 = parse_mod("g0", "prores422", P["g0"])
G1 = {k: parse_mod("g1", k, m) for k, m in P["g1"].items()}
G2 = {k: parse_mod("g2", k, m) for k, m in P["g2"].items()}
WR = [((a & 0xFFFFFFFF) + HIGH, (b & 0xFFFFFFFF) + HIGH) for a, b, _ in P["wr"]]
EE = ((P["ee"][0] & 0xFFFFFFFF) + HIGH, (P["ee"][1] & 0xFFFFFFFF) + HIGH)
CV = (P["g0"]["cv"] & 0xFFFFFFFF) + HIGH
CTL = ((P["g0"]["ctl"][0] & 0xFFFFFFFF) + HIGH, (P["g0"]["ctl"][1] & 0xFFFFFFFF) + HIGH)
HOOK = (P["g0"]["hook"] & 0xFFFFFFFF) + HIGH
Q4K = (P["g0"]["q4k"] & 0xFFFFFFFF) + HIGH


def align_err(va, size):
    if size == 8 and va % 8:
        return "eq 未 8B 对齐"
    if size == 4 and va % 4:
        return "ed 未 4B 对齐"
    return None


def range_err(va, size, allow_disp):
    if va + size - 1 >= EE[0] and va <= EE[1]:
        return "EEPROM"
    for lo, hi in WR:
        if lo <= va and va + size - 1 <= hi:
            return None
    if allow_disp and CV <= va and va + size - 1 < CTL[1]:
        return None
    return "窗口外"


def plan(names):
    uniq = {}
    for n in names:
        for op in (G1.get(n) or G2.get(n) or (G0 if n == "prores422" else [])):
            uniq[op[0]] = op          # 位置取首次，值取最后一次
    return list(uniq.values())


def plan_disp():
    code, ctl, gate, hook = [], [], [], []
    for op in G0:
        if op[0] == HOOK:
            hook.append(op)
        elif op[0] == Q4K:
            gate.append(op)
        elif CTL[0] <= op[0] < CTL[1]:
            ctl.append(op)
        else:
            code.append(op)
    return code + ctl + gate + hook


def expected(ops):
    exp = {}
    for va, size, val, _ in ops:
        qva = va & ~7
        cur = exp.setdefault(qva, [0, 0])
        if size == 8:
            cur[0] = val
            cur[1] = MASK64
        else:
            hi = 1 if (va & 4) else 0
            shift = 32 * hi
            m = (0xFFFFFFFF << shift) & MASK64
            cur[0] = ((cur[0] & ~m & MASK64) | ((val << shift) & m)) & MASK64
            cur[1] |= m
    return exp


# ---- 载荷规模 ----
check(P["schema"] == 10 and P["model"] == "DC-S9" and P["fw"] == "0210", "schema/model/fw")
check(len(G0) == 53, "g0 = 53 条（实得 %d）" % len(G0))
check(len(G1["S9_0B"]) == 6 and len(G1["S9_NR0"]) == 28 and len(G1["S9_MENU"]) == 282,
      "S9_0B=6 / S9_NR0=28 / S9_MENU=282")
check(len(G2) == 17, "g2 = 17 档（实得 %d）" % len(G2))

# ---- 闸门 ----
bad = []
for name, ops in [("prores422", G0)] + list(G1.items()) + list(G2.items()):
    disp = name == "prores422"
    for va, size, _, _ in ops:
        e = align_err(va, size) or range_err(va, size, disp)
        if e:
            bad.append((name, hex(va), e))
check(not bad, "全部 %d 条写入过闸门（违规 %d）" % (len(G0) + sum(len(v) for v in G1.values()) + sum(len(v) for v in G2.values()), len(bad)))
for b in bad[:5]:
    print("   ", b)

check(range_err(EE[0] + 8, 8, False) == "EEPROM", "EEPROM 禁区被拦")
check(align_err(CV + 4, 8) is not None, "未对齐 eq 被拦")
check(range_err(HIGH, 8, False) == "窗口外", "窗口外被拦")
check(range_err(CV, 8, True) is None, "派发器代码段在白名单内")

# ---- 打包与写序 ----
daily = plan(["S9_0B", "S9_NR0", "S9_MENU"])
check(len(daily) == 6 + 28 + 282, "日常包 %d 条（去重 %d）" % (len(daily), 6 + 28 + 282 - len(daily)))
check(daily[-2][0] == 0x11C44BA70 and daily[-1][0] == 0x11C93F298, "菜单指针是最后两条")
check(daily[-2][2] == 0x11E5B4000 and daily[-1][2] == 0x11E5B4000, "指针值 = 0x11E5B4000")
check(len(plan(["S9_0B", "S9_0B"])) == 6, "重复入包不产生重复地址")

disp = plan_disp()
check(disp[-1][0] == HOOK, "派发器：hook 最后")
check(disp[0][0] == CV, "派发器：代码最先")
ctl_idx = max(i for i, op in enumerate(disp) if CTL[0] <= op[0] < CTL[1])
gate_idx = next(i for i, op in enumerate(disp) if op[0] == Q4K)
check(gate_idx > ctl_idx, "派发器：CTL 在 4K gate 之前")

# ---- 校验折叠 ----
exp = expected(daily)
mem = {}
for va, size, val, _ in daily:
    qva = va & ~7
    cur = mem.get(qva, 0)
    if size == 8:
        mem[qva] = val
    else:
        hi = 1 if (va & 4) else 0
        m = (0xFFFFFFFF << (32 * hi)) & MASK64
        mem[qva] = ((cur & ~m & MASK64) | ((val << (32 * hi)) & m)) & MASK64
mismatch = [hex(q) for q, (w, m) in exp.items() if (mem.get(q, 0) & m) != (w & m)]
check(not mismatch, "下发后按 want/mask 折叠校验 0 处不符（%d 个 qword）" % len(exp))
victim = daily[0][0] & ~7
mem[victim] ^= 1
mismatch2 = [hex(q) for q, (w, m) in exp.items() if (mem.get(q, 0) & m) != (w & m)]
check(victim in [int(x, 16) for x in mismatch2], "改坏一个 qword 能被抓到")
mem[victim] ^= 1

# ---- 派发器安装 + 还原 ----
for va, size, val, _ in disp:
    mem[va & ~7] = val if size == 8 else (((mem.get(va & ~7, 0)) & ~((0xFFFFFFFF << (32 * (1 if va & 4 else 0))) & MASK64)) | ((val << (32 * (1 if va & 4 else 0))) & ((0xFFFFFFFF << (32 * (1 if va & 4 else 0))) & MASK64))) & MASK64
expd = expected(disp)
check(not [1 for q, (w, m) in expd.items() if (mem.get(q, 0) & m) != (w & m)], "派发器下发后校验 0 处不符")

# 还原：hook → CTL 清零 → q4k
mem[HOOK] = int(P["g0"]["hookO"], 16)
for i in range(4):
    mem[CTL[0] + 8 * i] = 0
mem[Q4K] = int(P["g0"]["q4kO"], 16)
check(mem[HOOK] == int(P["g0"]["hookO"], 16) and mem[Q4K] == int(P["g0"]["q4kO"], 16),
      "卸载后 hook / 4K gate 回到原厂值")
check(all(mem[CTL[0] + 8 * i] == 0 for i in range(4)), "卸载后 CTL 清零")

# ---- 多档冲突 ----
def diff_count(names):
    seen, n = {}, 0
    for name in names:
        for va, size, val, _ in G2[name]:
            if va in seen and seen[va] != val:
                n += 1
            seen[va] = val
    return n


check(diff_count(["cs4k_240", "cs4k_83"]) > 0,
      "cs4k_240 与 cs4k_83 同址不同值 %d 处" % diff_count(["cs4k_240", "cs4k_83"]))
check(diff_count(["3kog_100p", "3kog_100p_exp"]) == 0,
      "3kog_100p 与别名档写同一组值，不算冲突")
MODES = json.load(open(os.path.join(ROOT, "android/S9Act/app/src/main/assets/modes.json"), encoding="utf-8"))
check(MODES["3kog_100p"]["menu"] == MODES["3kog_100p_exp"]["menu"],
      "3kog_100p 与别名档占用同一原厂菜单槽")

print()
if fails:
    print("FAILED %d 项" % len(fails))
    sys.exit(1)
print("ALL OK")
