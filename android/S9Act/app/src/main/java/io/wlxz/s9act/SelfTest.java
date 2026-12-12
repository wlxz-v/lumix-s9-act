package io.wlxz.s9act;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 离线自检：不碰相机，把载荷、闸门、打包、写序、校验、还原整条链路跑一遍。
 * 串口侧用 FakeShell 顶替，行为与真机一致（不回显命令、每条命令回提示符）。
 */
public final class SelfTest {

    public static final class Result {
        public final List<String> lines = new ArrayList<>();
        public boolean ok = true;

        void check(boolean cond, String msg) {
            lines.add((cond ? "✔ " : "✘ ") + msg);
            if (!cond) ok = false;
        }
    }

    private static final List<String> DAILY = Arrays.asList("S9_0B", "S9_NR0", "S9_MENU");

    public static Result run(Payload p) {
        Result r = new Result();

        // ---- 载荷本身 ----
        r.check(p.schema == 10, L.s("载荷 schema = 10（实得 ") + p.schema + "）");
        r.check("DC-S9".equals(p.model), L.s("机型 = DC-S9"));
        r.check("0210".equals(p.fw), L.s("固件 = 0210"));
        r.check(p.g0.ops.size() == 53, L.s("g0 派发器 53 条（实得 ") + p.g0.ops.size() + "）");
        r.check(p.g1.get("S9_0B").ops.size() == 6, L.s("S9_0B 6 条"));
        r.check(p.g1.get("S9_NR0").ops.size() == 28, L.s("S9_NR0 28 条"));
        r.check(p.g1.get("S9_MENU").ops.size() == 282, L.s("S9_MENU 282 条"));
        r.check(p.g2.size() == 17, L.s("g2 模式 17 档（实得 ") + p.g2.size() + "）");
        r.check(p.modes.size() == p.g2.size(), L.s("每档模式都有展示元数据"));

        // ---- 每条写入的硬闸门 ----
        int bad = 0;
        for (Payload.Mod m : allMods(p)) {
            boolean disp = m == p.g0;
            for (Payload.Op op : m.ops) {
                if (Payload.alignError(op) != null) bad++;
                else if (p.rangeError(op.va, op.size, disp) != null) bad++;
            }
        }
        r.check(bad == 0, L.s("全部 ") + p.totalOps() + L.s(" 条写入通过对齐 / EEPROM / 写窗口闸门（违规 ") + bad + "）");

        // ---- 闸门真的会拦 ----
        Payload.Op eeprom = new Payload.Op(p.eeLo + 8, 8, 0x1122334455667788L, "selftest");
        r.check(p.rangeError(eeprom.va, 8, false) != null, L.s("EEPROM 禁区写入被拦"));
        Payload.Op unaligned = new Payload.Op(p.cv + 4, 8, 0L, "selftest");
        r.check(Payload.alignError(unaligned) != null, L.s("未 8 字节对齐的 eq 被拦"));
        Payload.Op outside = new Payload.Op(0x100000000L, 8, 0L, "selftest");
        r.check(p.rangeError(outside.va, 8, false) != null, L.s("窗口外写入被拦"));

        // ---- 打包 ----
        FakeShell.Mem mem = new FakeShell.Mem();
        mem.put(p.hook, p.hookO);
        mem.put(p.q4k, p.q4kO);
        Installer inst = new Installer(p, () -> new FakeShell(mem));

        List<Payload.Op> daily = inst.plan(DAILY);
        r.check(daily.size() == 6 + 28 + 282, L.s("日常包合并后 ") + daily.size() + L.s(" 条（去重 ")
                + (6 + 28 + 282 - daily.size()) + L.s(" 条）"));
        Payload.Op n1 = daily.get(daily.size() - 2);
        Payload.Op n2 = daily.get(daily.size() - 1);
        r.check(n1.va == 0x11C44BA70L && n2.va == 0x11C93F298L,
                L.s("菜单指针是整包最后两条（0x11C44BA70 / 0x11C93F298）"));
        r.check(n1.value == 0x11E5B4000L && n2.value == 0x11E5B4000L, L.s("两个指针都指向 0x11E5B4000"));

        List<Payload.Op> twice = inst.plan(Arrays.asList("S9_0B", "S9_0B"));
        r.check(twice.size() == 6, L.s("同一模块重复入包不产生重复地址"));

        List<Payload.Op> disp = inst.planDispatcher();
        r.check(disp.get(disp.size() - 1).va == p.hook, L.s("派发器写序：hook 在最后"));
        r.check(disp.get(0).va == p.cv, L.s("派发器写序：代码在最先"));
        int ctlEnd = -1;
        int gateAt = -1;
        for (int i = 0; i < disp.size(); i++) {
            if (disp.get(i).va >= p.ctlLo && disp.get(i).va < p.ctlHi) ctlEnd = i;
            if (disp.get(i).va == p.q4k) gateAt = i;
        }
        r.check(ctlEnd >= 0 && gateAt > ctlEnd, L.s("派发器写序：CTL 在 4K gate 之前"));

        // ---- 下发 + 校验（假 shell）----
        try {
            inst.adopt(new FakeShell(mem));
            inst.validate(daily, false);
            inst.push(daily, null);
            List<Installer.Mismatch> mm = inst.verify(daily, null);
            r.check(mm.isEmpty(), L.s("日常包下发后回读校验 0 处不符"));
            if (!mm.isEmpty()) {
                r.lines.add(L.s("   第一处 @0x") + Long.toHexString(mm.get(0).va)
                        + " got=" + String.format("%016x", mm.get(0).got)
                        + " want=" + String.format("%016x", mm.get(0).want));
            }

            // 故意改坏一个 qword，校验必须抓到
            long victim = daily.get(0).va & ~7L;
            long saved = mem.get(victim);
            mem.put(victim, saved ^ 0x1L);
            List<Installer.Mismatch> mm2 = inst.verify(daily, null);
            r.check(!mm2.isEmpty() && mm2.get(0).va == victim, L.s("校验能抓到被改坏的 qword"));
            mem.put(victim, saved);

            // 派发器装 + 卸
            inst.push(disp, null);
            List<Installer.Mismatch> mm3 = inst.verify(disp, null);
            r.check(mm3.isEmpty(), L.s("派发器下发后回读校验 0 处不符"));
            inst.restoreDispatcher(null);
            r.check(mem.get(p.hook) == p.hookO, L.s("卸载后 hook 回到原厂值"));
            r.check(mem.get(p.q4k) == p.q4kO, L.s("卸载后 4K gate 回到原厂值"));
            boolean ctlZero = true;
            for (int i = 0; i < 4; i++) if (mem.get(p.ctlLo + 8L * i) != 0L) ctlZero = false;
            r.check(ctlZero, L.s("卸载后 CTL 块清零"));
        } catch (IOException e) {
            r.check(false, L.s("下发 / 校验链路异常：") + e);
        }

        // ---- 链路死：必须中止而不是盲写 ----
        try {
            FakeShell dead = new FakeShell(new FakeShell.Mem());
            dead.kill();
            Installer inst2 = new Installer(p, () -> dead);
            inst2.adopt(dead);
            inst2.push(daily, null);
            r.check(false, L.s("链路无回传时应当中止，却继续下发了"));
        } catch (IOException e) {
            r.check(e.getMessage() != null && e.getMessage().contains(L.s("无回传")),
                    L.s("链路无回传时中止（") + e.getMessage() + "）");
        }

        // ---- 多档合并的冲突识别 ----
        List<String> two = Arrays.asList("cs4k_240", "cs4k_83");
        List<Installer.Conflict> conf = Installer.conflicts(p, two);
        r.check(!conf.isEmpty(), L.s("cs4k_240 与 cs4k_83 被识别为同址不同值（") + conf.size() + L.s(" 处）"));
        List<String> aliasPair = Arrays.asList("3kog_100p", "3kog_100p_exp");
        r.check(Installer.conflicts(p, aliasPair).isEmpty(),
                L.s("3kog_100p 与别名档写的是同一组值，不算冲突"));
        r.check(!Installer.slotClash(p, aliasPair).isEmpty(),
                L.s("3kog_100p 与别名档占用同一原厂菜单槽"));

        return r;
    }

    private static List<Payload.Mod> allMods(Payload p) {
        List<Payload.Mod> out = new ArrayList<>();
        out.add(p.g0);
        out.addAll(p.g1.values());
        out.addAll(p.g2.values());
        return out;
    }
}
