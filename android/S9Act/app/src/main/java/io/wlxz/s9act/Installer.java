package io.wlxz.s9act;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 激活语义：打包 → 闸门 → 下发 → 回读校验。
 *
 * 语义逐条对齐桌面侧 s9direct.py / mlprores.py 与 dist_web/_app.js：
 *  - 打包去重：同一地址跨模块只保留最后一次出现的值，位置取首次出现；
 *  - 写序不变量：S9_MENU（切两个菜单指针）必须整包最后；
 *  - 派发器写序：代码 → CTL → 4K gate → hook 最后；
 *  - 校验：把所有 eq/ed 折成 qword 地址 → (want, mask)，逐个 dq 比对；
 *  - eq 没有 ACK，写完必须回读；回读不符不自动重写。
 */
public final class Installer {

    public static final int RECONNECT_TRIES = 6;

    private static final long EQ_WAIT_MS = 151;
    private static final long ED_WAIT_MS = 120;
    private static final long RECONNECT_SLEEP_MS = 1200;
    private static final int WRITE_WAIT_MS = 500;
    private static final int READ_WAIT_MS = 1200;

    private static final Pattern DQ = Pattern.compile(
            "([0-9A-Fa-f]{16}):\\s*([0-9A-Fa-f]{16})\\s+([0-9A-Fa-f]{16})");

    public interface Progress {
        void log(String line);

        void progress(int done, int total);

        boolean cancelled();
    }

    public static final class Mismatch {
        public final long va;
        public final long got;
        public final long want;
        public final long mask;

        Mismatch(long va, long got, long want, long mask) {
            this.va = va;
            this.got = got;
            this.want = want;
            this.mask = mask;
        }
    }

    public static final class Conflict {
        public final long va;
        public final List<String> mods = new ArrayList<>();
        public final List<String> vals = new ArrayList<>();

        Conflict(long va) { this.va = va; }
    }

    public static final class Status {
        public long hook;
        public long q4k;
        public final long[] ctl = new long[4];
        public long hookStock;
        public long q4kStock;
        public long hookPatched;
        public long q4kPatched;
        public boolean hookInstalled;
        public boolean q4kPatchedOn;
        public boolean ctlMagic;
    }

    private final Payload p;
    private final ShellProvider provider;
    private Shell sh;

    public Installer(Payload p, ShellProvider provider) {
        this.p = p;
        this.provider = provider;
    }

    public synchronized Shell shell() { return sh; }

    /** 接管一个已打开的 Shell（自检 / 调试用）。 */
    public synchronized void adopt(Shell s) { sh = s; }

    public synchronized void close() {
        if (sh != null) {
            try {
                sh.close();
            } catch (Throwable ignored) { }
            sh = null;
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------ 连接 ---

    /** 开串口 + 身份闸门（DC-S9 + FW 0210）。失败会重连重试。 */
    public void ensure(Progress pr) throws IOException {
        if (sh != null && sh.isOpen()) return;
        IOException last = null;
        for (int i = 0; i < RECONNECT_TRIES; i++) {
            try {
                sh = provider.open();
                String v = sh.cmd("version", 1500);
                if (!v.contains("DC-S9")) throw new IOException(L.s("机型不是 DC-S9：") + oneLine(v));
                if (!v.contains("0210")) throw new IOException(L.s("固件不是 0210：") + oneLine(v));
                if (pr != null) pr.log(L.s("身份校验通过：") + oneLine(v));
                if (pr != null) pr.log(L.s("链路：") + sh.describe());
                return;
            } catch (IOException e) {
                last = e;
                close();
                if (pr != null) {
                    pr.log(L.s("打开串口失败（") + (i + 1) + "/" + RECONNECT_TRIES + "）：" + e.getMessage());
                }
                sleep(RECONNECT_SLEEP_MS);
            }
        }
        throw last != null ? last : new IOException(L.s("无法打开串口"));
    }

    private static String oneLine(String s) {
        String t = s.replace("\r", " ").replace("\n", " ").replace("\u001b[0m", "").trim();
        while (t.contains("  ")) t = t.replace("  ", " ");
        return t;
    }

    // -------------------------------------------------------------- dq ---

    /** 一次 dq 拿两个 qword：被寻址的（q0）与下一个（q1）。无回传返回 null。 */
    public long[] dqPair(long va) throws IOException {
        long a = va & ~7L;
        String resp = sh.cmd("dq " + Long.toHexString(a), READ_WAIT_MS);
        Matcher m = DQ.matcher(resp);
        if (!m.find()) return null;
        return new long[]{
                Long.parseUnsignedLong(m.group(2), 16),
                Long.parseUnsignedLong(m.group(3), 16)
        };
    }

    public long dqQword(long va) throws IOException {
        long[] r = dqPair(va);
        if (r == null) throw new IOException(L.s("dq 无回传 @0x") + Long.toHexString(va));
        return r[0];
    }

    private void requireAlive(long va, Progress pr) throws IOException {
        long a = va & ~7L;
        long[] r = dqPair(a);
        if (r == null) {
            sleep(400);
            r = dqPair(a);
        }
        if (r == null) {
            throw new IOException(L.s("串口无回传（dq 0x") + Long.toHexString(a)
                    + L.s("）—— 相机终端没就绪，已中止，不盲写"));
        }
        if (pr != null) {
            pr.log(L.s("串口回传正常（dq 0x") + Long.toHexString(a) + " = " + String.format("%016x", r[0]) + "）");
        }
    }

    // ------------------------------------------------------------ 打包 ---

    /** 按给定模块顺序打包；同一地址只留最后一次的值，位置取首次出现。 */
    public List<Payload.Op> plan(List<String> moduleNames) {
        LinkedHashMap<Long, Payload.Op> uniq = new LinkedHashMap<>();
        for (String name : moduleNames) {
            Payload.Mod m = p.module(name);
            if (m == null) throw new IllegalArgumentException(L.s("未知模块 ") + name);
            for (Payload.Op op : m.ops) uniq.put(op.va, op);
        }
        return new ArrayList<>(uniq.values());
    }

    /** 旧派发器方案：代码 → CTL → 4K gate → hook（hook 必须最后）。 */
    public List<Payload.Op> planDispatcher() {
        List<Payload.Op> code = new ArrayList<>();
        List<Payload.Op> ctl = new ArrayList<>();
        List<Payload.Op> gate = new ArrayList<>();
        List<Payload.Op> hook = new ArrayList<>();
        for (Payload.Op op : p.g0.ops) {
            if (op.va == p.hook) hook.add(op);
            else if (op.va == p.q4k) gate.add(op);
            else if (op.va >= p.ctlLo && op.va < p.ctlHi) ctl.add(op);
            else code.add(op);
        }
        List<Payload.Op> out = new ArrayList<>();
        out.addAll(code);
        out.addAll(ctl);
        out.addAll(gate);
        out.addAll(hook);
        return out;
    }

    /** 每条写入前的硬闸门：对齐 + EEPROM 禁区 + 可写窗口。 */
    public void validate(List<Payload.Op> ops, boolean allowDispatcher) {
        for (Payload.Op op : ops) {
            String e = Payload.alignError(op);
            if (e != null) {
                throw new IllegalArgumentException(op.module + " @0x" + Long.toHexString(op.va) + " " + e);
            }
            e = p.rangeError(op.va, op.size, allowDispatcher);
            if (e != null) {
                throw new IllegalArgumentException(op.module + " @0x" + Long.toHexString(op.va) + " " + e);
            }
        }
    }

    /** 多档合并的同址不同值（以后勾选者为准）。 */
    public static List<Conflict> conflicts(Payload p, List<String> names) {
        Map<Long, Conflict> conf = new LinkedHashMap<>();
        Map<Long, Payload.Op> seen = new LinkedHashMap<>();
        for (String name : names) {
            Payload.Mod m = p.module(name);
            if (m == null) continue;
            for (Payload.Op op : m.ops) {
                Payload.Op prev = seen.get(op.va);
                if (prev != null && prev.value != op.value) {
                    Conflict c = conf.get(op.va);
                    if (c == null) {
                        c = new Conflict(op.va);
                        c.mods.add(prev.module);
                        c.vals.add(String.format("%016x", prev.value));
                        conf.put(op.va, c);
                    }
                    c.mods.add(name);
                    c.vals.add(String.format("%016x", op.value));
                }
                seen.put(op.va, op);
            }
        }
        return new ArrayList<>(conf.values());
    }

    /** 同一原厂菜单槽被多档占用（只有最后下发的那档生效）。 */
    public static List<String> slotClash(Payload p, List<String> names) {
        Map<String, List<String>> bySlot = new LinkedHashMap<>();
        for (String name : names) {
            Payload.ModeSpec sp = p.modes.get(name);
            String slot = sp != null ? sp.menu : L.s("（未标注）");
            if (!bySlot.containsKey(slot)) bySlot.put(slot, new ArrayList<String>());
            bySlot.get(slot).add(sp != null ? sp.name : name);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : bySlot.entrySet()) {
            if (e.getValue().size() > 1) {
                out.add(e.getKey() + " ← " + android.text.TextUtils.join(" / ", e.getValue()));
            }
        }
        return out;
    }

    // ------------------------------------------------------------ 下发 ---

    public void push(List<Payload.Op> ops, Progress pr) throws IOException {
        if (ops.isEmpty()) throw new IOException(L.s("没有可下发的写入"));
        requireAlive(ops.get(0).va, pr);
        int total = ops.size();
        String curMod = null;
        long modFirstVa = 0;
        for (int i = 0; i < total; i++) {
            if (pr != null && pr.cancelled()) throw new IOException(L.s("已取消"));
            Payload.Op op = ops.get(i);
            if (!op.module.equals(curMod)) {
                if (curMod != null) probeModule(modFirstVa, curMod, pr);
                curMod = op.module;
                modFirstVa = op.va;
                if (pr != null) pr.log("—— " + curMod + L.s(" 开始（") + countOf(ops, curMod) + L.s(" 条）"));
            }
            send(op, pr);
            if (pr != null) pr.progress(i + 1, total);
        }
        if (curMod != null) probeModule(modFirstVa, curMod, pr);
    }

    private static int countOf(List<Payload.Op> ops, String mod) {
        int n = 0;
        for (Payload.Op op : ops) if (op.module.equals(mod)) n++;
        return n;
    }

    private void send(Payload.Op op, Progress pr) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt <= RECONNECT_TRIES; attempt++) {
            try {
                ensure(pr);
                sh.cmd(op.line(), WRITE_WAIT_MS);
                sleep(op.size == 8 ? EQ_WAIT_MS : ED_WAIT_MS);
                return;
            } catch (IOException e) {
                last = e;
                if (pr != null) {
                    pr.log(L.s("写 0x") + Long.toHexString(op.va) + L.s(" 失败（") + (attempt + 1) + "）："
                            + e.getMessage() + L.s(" —— 关句柄重连"));
                }
                close();
                sleep(RECONNECT_SLEEP_MS);
            }
        }
        throw last != null ? last : new IOException(L.s("写入失败"));
    }

    private void probeModule(long va, String mod, Progress pr) throws IOException {
        long[] r = dqPair(va);
        if (r == null) {
            sleep(400);
            r = dqPair(va);
        }
        if (r == null) {
            throw new IOException(L.s("模块 ") + mod + L.s(" 写完后 dq 无回传（@0x") + Long.toHexString(va)
                    + L.s("），链路已断，立即停止"));
        }
        if (pr != null) {
            pr.log("—— " + mod + L.s(" 结束，链路存活（dq 0x") + Long.toHexString(va & ~7L)
                    + " = " + String.format("%016x", r[0]) + "）");
        }
    }

    // ------------------------------------------------------------ 校验 ---

    /** 把所有 eq/ed 折成 qword 地址 → {want, mask}；同址多次写后者覆盖。 */
    public Map<Long, long[]> expected(List<Payload.Op> ops) {
        LinkedHashMap<Long, long[]> map = new LinkedHashMap<>();
        for (Payload.Op op : ops) {
            long qva = op.va & ~7L;
            long[] cur = map.get(qva);
            if (cur == null) {
                cur = new long[]{0L, 0L};
                map.put(qva, cur);
            }
            if (op.size == 8) {
                cur[0] = op.value;
                cur[1] = -1L;
            } else {
                boolean hi = (op.va & 4L) != 0;
                int shift = hi ? 32 : 0;
                long m = 0xFFFFFFFFL << shift;
                cur[0] = (cur[0] & ~m) | ((op.value << shift) & m);
                cur[1] |= m;
            }
        }
        return map;
    }

    /** 整段回读校验。返回不符列表；连续 3 次无回传判通道死。 */
    public List<Mismatch> verify(List<Payload.Op> ops, Progress pr) throws IOException {
        Map<Long, long[]> exp = expected(ops);
        List<Long> keys = new ArrayList<>(exp.keySet());
        Collections.sort(keys);
        List<Mismatch> bad = new ArrayList<>();
        int misses = 0;
        int done = 0;
        long prevQva = 0;
        long prevNext = 0;
        boolean prevValid = false;
        for (long qva : keys) {
            if (pr != null && pr.cancelled()) throw new IOException(L.s("已取消"));
            long got;
            if (prevValid && qva == prevQva + 8) {
                got = prevNext;          // 上一条 dq 的第二个 qword
                prevValid = false;       // 用掉后必须重新发 dq
            } else {
                long[] r = dqPair(qva);
                if (r == null) {
                    misses++;
                    if (misses >= 3) throw new IOException(L.s("连续 3 次 dq 无回传，通道已死"));
                    if (pr != null) {
                        pr.log("dq 0x" + Long.toHexString(qva) + L.s(" 无回传（") + misses + "/3）");
                    }
                    prevValid = false;
                    done++;
                    if (pr != null) pr.progress(done, keys.size());
                    continue;
                }
                misses = 0;
                got = r[0];
                prevQva = qva;
                prevNext = r[1];
                prevValid = true;
                sleep(30);
            }
            long[] w = exp.get(qva);
            if ((got & w[1]) != (w[0] & w[1])) {
                bad.add(new Mismatch(qva, got, w[0], w[1]));
            }
            done++;
            if (pr != null) pr.progress(done, keys.size());
        }
        return bad;
    }

    // ------------------------------------------------------------ 状态 ---

    public Status status(Progress pr) throws IOException {
        Status s = new Status();
        s.hook = dqQword(p.hook);
        s.q4k = dqQword(p.q4k);
        for (int i = 0; i < 4; i++) s.ctl[i] = dqQword(p.ctlLo + 8L * i);
        s.hookStock = p.hookO;
        s.q4kStock = p.q4kO;
        Long hp = p.g0Value(p.hook);
        Long qp = p.g0Value(p.q4k);
        Long c0 = p.g0Value(p.ctlLo);
        s.hookPatched = hp != null ? hp : 0L;
        s.q4kPatched = qp != null ? qp : 0L;
        s.hookInstalled = (s.hook == s.hookPatched);
        s.q4kPatchedOn = (s.q4k == s.q4kPatched);
        s.ctlMagic = c0 != null && s.ctl[0] == c0;
        return s;
    }

    // ------------------------------------------------------------ 还原 ---

    /**
     * 旧派发器的双向无损卸载：先摘 hook（停止派发）→ 清 CTL → 还原 4K gate。
     * 每条先 dq，已等于目标值就跳过，否则 eq 写回并立即回读，不符即中止。
     */
    public void restoreDispatcher(Progress pr) throws IOException {
        writeVerify(p.hook, p.hookO, "hook", pr);
        for (int i = 0; i < 4; i++) writeVerify(p.ctlLo + 8L * i, 0L, "ctl[" + i + "]", pr);
        writeVerify(p.q4k, p.q4kO, "q4k", pr);
    }

    private void writeVerify(long va, long want, String tag, Progress pr) throws IOException {
        long got = dqQword(va);
        if (got == want) {
            if (pr != null) pr.log(tag + L.s(" 已是目标值，跳过"));
            return;
        }
        sh.cmd("eq " + Long.toHexString(va) + " " + String.format("%016x", want), WRITE_WAIT_MS);
        sleep(EQ_WAIT_MS);
        long rb = dqQword(va);
        if (rb != want) {
            throw new IOException(tag + L.s(" 还原回读不符：got=") + String.format("%016x", rb)
                    + " want=" + String.format("%016x", want));
        }
        if (pr != null) pr.log(tag + L.s(" 已还原为 ") + String.format("%016x", want));
    }

    // ---------------------------------------------------- 日常包还原 ---

    /** 回读不符属于致命错误：立刻中止，不重试（避免把真问题当成链路抖动）。 */
    private static final class FatalMismatch extends IOException {
        FatalMismatch(String msg) { super(msg); }
    }

    /** 日常包状态分类结果。 */
    public static final class DailyStatus {
        public int stock;
        public int patched;
        public int unknown;
        public final List<String> unknownNames = new ArrayList<>();
        public long ptrA;
        public long ptrB;
        public boolean menuRepointed;
    }

    /** 菜单指针当前是否已指向 scratch 表（模式档下发前的提示用）。 */
    public boolean menuRepointed() throws IOException {
        ensure(null);
        return dqQword(p.menuPtrA()) == p.scratchBase() && dqQword(p.menuPtrB()) == p.scratchBase();
    }

    /** 读日常包 36 处关键地址，分类成 原厂 / 已打补丁 / 未知值。 */
    public DailyStatus statusDaily(Progress pr) throws IOException {
        ensure(pr);
        List<Payload.StockOp> ops = p.stock;
        if (ops.isEmpty()) throw new IOException(L.s("没有原厂值表（assets/stock.json 缺失）"));
        DailyStatus s = new DailyStatus();
        int i = 0;
        for (Payload.StockOp op : ops) {
            if (pr != null && pr.cancelled()) throw new IOException(L.s("已取消"));
            long cur = dqQword(op.va);
            if (cur == op.stock) {
                s.stock++;
            } else if (cur == op.patched) {
                s.patched++;
            } else {
                s.unknown++;
                s.unknownNames.add(op.name + " @0x" + Long.toHexString(op.va)
                        + " = " + String.format("%016x", cur));
            }
            if (pr != null) pr.progress(++i, ops.size());
        }
        s.ptrA = dqQword(p.menuPtrA());
        s.ptrB = dqQword(p.menuPtrB());
        s.menuRepointed = (s.ptrA == p.scratchBase() && s.ptrB == p.scratchBase());
        return s;
    }

    /**
     * 日常包无损还原：按原厂值表顺序（菜单指针最先）逐条写回。
     * 每条先 dq，已等于原厂值就跳过；否则 eq 写回并立即回读，回读不符立刻中止。
     * scratch 菜单表 280 条没有原厂值（RAM 区，不在固件镜像内），不还原。
     */
    public int restoreDaily(Progress pr) throws IOException {
        ensure(pr);
        List<Payload.StockOp> ops = p.stock;
        if (ops.isEmpty()) throw new IOException(L.s("没有原厂值表（assets/stock.json 缺失），无法还原"));
        for (Payload.StockOp s : ops) {
            if (s.va % 8L != 0) {
                throw new IOException(L.s("原厂值表地址未 8 字节对齐 @0x") + Long.toHexString(s.va));
            }
            String e = p.rangeError(s.va, 8, false);
            if (e != null) {
                throw new IOException(L.s("原厂值表地址越界 @0x") + Long.toHexString(s.va) + " " + e);
            }
        }
        requireAlive(ops.get(0).va, pr);
        int restored = 0;
        int skipped = 0;
        for (int i = 0; i < ops.size(); i++) {
            if (pr != null && pr.cancelled()) throw new IOException(L.s("已取消"));
            Payload.StockOp s = ops.get(i);
            long cur = dqQword(s.va);
            if (cur == s.stock) {
                skipped++;
                if (pr != null) pr.log("· " + s.name + L.s(" 已是原厂值，跳过"));
            } else {
                writeStock(s, pr);
                restored++;
            }
            if (pr != null) pr.progress(i + 1, ops.size());
        }
        if (pr != null) {
            pr.log(L.s("还原完成：写回 ") + restored + L.s(" 条，跳过 ") + skipped + L.s(" 条（已是原厂）"));
            pr.log(L.s("scratch 菜单表 280 条不还原（RAM 区，断电即清）"));
        }
        return restored;
    }

    private void writeStock(Payload.StockOp s, Progress pr) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt <= RECONNECT_TRIES; attempt++) {
            try {
                ensure(pr);
                sh.cmd("eq " + Long.toHexString(s.va) + " " + String.format("%016x", s.stock), WRITE_WAIT_MS);
                sleep(EQ_WAIT_MS);
                long rb = dqQword(s.va);
                if (rb != s.stock) {
                    throw new FatalMismatch(s.name + L.s(" 还原回读不符：got=")
                            + String.format("%016x", rb) + " want=" + String.format("%016x", s.stock));
                }
                if (pr != null) pr.log("· " + s.name + " → " + String.format("%016x", s.stock));
                return;
            } catch (FatalMismatch e) {
                throw e;                       // 不符即中止，不重试
            } catch (IOException e) {
                last = e;
                if (pr != null) {
                    pr.log(L.s("还原 ") + s.name + L.s(" 失败（") + (attempt + 1) + "）："
                            + e.getMessage() + L.s(" —— 关句柄重连"));
                }
                close();
                sleep(RECONNECT_SLEEP_MS);
            }
        }
        throw last != null ? last : new IOException(L.s("还原失败：") + s.name);
    }
}
