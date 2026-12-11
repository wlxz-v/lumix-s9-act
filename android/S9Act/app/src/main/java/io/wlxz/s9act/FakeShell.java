package io.wlxz.s9act;

import java.util.HashMap;
import java.util.Map;

/**
 * 内存里的假 shell，用来做离线自检：把 Installer 的下发 / 校验 / 还原整条链路
 * 在没有相机的情况下跑一遍。
 *
 * 行为刻意对齐真机：shell 不回显命令（echo 也没有输出），每条命令回一个提示符
 * "\u001b[0m>"，dq 一行给两个 qword（被寻址的 + 下一个）。
 */
public final class FakeShell implements Shell {

    public static final class Mem {
        final Map<Long, Long> map = new HashMap<>();

        public long get(long va) { return map.getOrDefault(va & ~7L, 0L); }

        public void put(long va, long qword) { map.put(va & ~7L, qword); }
    }

    private final Mem mem;
    private boolean open = true;
    private boolean dead;

    public FakeShell(Mem mem) { this.mem = mem; }

    public Mem mem() { return mem; }

    /** 让 shell 彻底不回话（模拟链路死）。 */
    public void kill() { dead = true; }

    @Override
    public String cmd(String text, int waitMs) {
        if (dead) return "";
        String s = text.trim();
        if (s.isEmpty()) return "\u001b[0m>";
        if (s.startsWith("version")) {
            return "Version: 0210 / Date: 0825 / Time: 0314 / Name: 138c / "
                    + "Modelname: DC-S9 / FirmModelname: S9___\r\n\u001b[0m>";
        }
        if (s.startsWith("echo")) return "\u001b[0m>";
        if (s.startsWith("dq ")) {
            long va = Long.parseUnsignedLong(s.substring(3).trim(), 16) & ~7L;
            return String.format("%016x:%016x %016x\r\n\u001b[0m>", va, mem.get(va), mem.get(va + 8));
        }
        if (s.startsWith("eq ")) {
            String[] t = s.substring(3).trim().split("\\s+");
            long va = Long.parseUnsignedLong(t[0], 16);
            long q = Long.parseUnsignedLong(t[1], 16);
            mem.put(va, q);
            return "\u001b[0m>";
        }
        if (s.startsWith("ed ")) {
            String[] t = s.substring(3).trim().split("\\s+");
            long va = Long.parseUnsignedLong(t[0], 16);
            long d = Long.parseUnsignedLong(t[1], 16);
            long base = va & ~7L;
            long cur = mem.get(base);
            boolean hi = (va & 4L) != 0;
            long m = 0xFFFFFFFFL << (hi ? 32 : 0);
            long nv = (cur & ~m) | ((d << (hi ? 32 : 0)) & m);
            mem.put(base, nv);
            return "\u001b[0m>";
        }
        return "\u001b[0m>";
    }

    @Override public void close() { open = false; }

    @Override public boolean isOpen() { return open; }

    @Override public String describe() { return "FakeShell"; }
}
