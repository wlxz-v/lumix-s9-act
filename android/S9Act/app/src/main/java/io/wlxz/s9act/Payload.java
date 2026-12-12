package io.wlxz.s9act;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 载荷（schema 10）的解析与写窗口判定。
 *
 * 单源真源：assets/payload.json 由 gen_assets.py 从 dist_web/payload.js 解码而来，
 * 地址与补丁字一个字节都不在这里改写。地址在载荷里存 lo32，真实地址 = lo32 + 0x1_0000_0000。
 */
public final class Payload {

    public static final long HIGH = 0x100000000L;

    /** 一条写入：eq（8 字节 qword）或 ed（4 字节 dword）。 */
    public static final class Op {
        public final long va;
        public final int size;
        public final long value;
        public final String module;

        public Op(long va, int size, long value, String module) {
            this.va = va;
            this.size = size;
            this.value = value;
            this.module = module;
        }

        public boolean isQword() { return size == 8; }

        /** 下发给 shell 的那一行（与 mlprores / s9direct 完全同形）。 */
        public String line() {
            return size == 8
                    ? String.format("eq %x %016x", va, value)
                    : String.format("ed %x %08x", va, value);
        }

        @Override
        public String toString() { return line(); }
    }

    public static final class Mod {
        public final String group;
        public final String name;
        public final String title;
        public final String file;
        public final boolean experimental;
        public final List<String> deps = new ArrayList<>();
        public final List<Op> ops = new ArrayList<>();

        Mod(String group, String name, String title, String file, boolean experimental) {
            this.group = group;
            this.name = name;
            this.title = title;
            this.file = file;
            this.experimental = experimental;
        }
    }

    /** g2 模式档的展示元数据（来自 dist_web/_app.js 的 MODE_SPEC）。 */
    public static final class ModeSpec {
        public final String key;
        public final String name;
        public final String out;
        public final String menu;
        public final String note;

        ModeSpec(String key, String name, String out, String menu, String note) {
            this.key = key;
            this.name = name;
            this.out = out;
            this.menu = menu;
            this.note = note;
        }
    }

    public final int schema;
    public final String model;
    public final String fw;
    public final double cps;

    /** 可写窗口 {lo, hi}（闭区间，真实地址）。 */
    public final long[][] wr;
    public final String[] wrNames;

    /** EEPROM 禁区（闭区间），永不写。 */
    public final long eeLo;
    public final long eeHi;

    /** g0：旧派发器 Hook 方案（已下线，仅作实验保留）。 */
    public final Mod g0;
    public final long cv;
    public final long ctlLo;
    public final long ctlHi;
    public final long hook;
    public final long q4k;
    public final long hookO;
    public final long q4kO;
    public final long resMask;
    public final int level;

    public final Map<String, Mod> g1 = new LinkedHashMap<>();
    public final Map<String, Mod> g2 = new LinkedHashMap<>();
    public final Map<String, ModeSpec> modes = new LinkedHashMap<>();

    /** 日常包无损还原用的原厂值条目（顺序即还原顺序，菜单指针最先）。 */
    public static final class StockOp {
        public final long va;
        public final long stock;
        public final long patched;
        public final String module;
        public final String name;

        public StockOp(long va, long stock, long patched, String module, String name) {
            this.va = va;
            this.stock = stock;
            this.patched = patched;
            this.module = module;
            this.name = name;
        }
    }

    public final List<StockOp> stock = new ArrayList<>();

    private Payload(JSONObject d, JSONObject modeJson, JSONObject stockJson) throws Exception {
        this.schema = d.getInt("schema");
        this.model = d.getString("model");
        this.fw = d.getString("fw");
        this.cps = d.getDouble("cps");

        JSONArray wrArr = d.getJSONArray("wr");
        wr = new long[wrArr.length()][2];
        wrNames = new String[wrArr.length()];
        for (int i = 0; i < wrArr.length(); i++) {
            JSONArray r = wrArr.getJSONArray(i);
            wr[i][0] = (r.getLong(0) & 0xFFFFFFFFL) + HIGH;
            wr[i][1] = (r.getLong(1) & 0xFFFFFFFFL) + HIGH;
            wrNames[i] = r.getString(2);
        }

        JSONArray ee = d.getJSONArray("ee");
        eeLo = (ee.getLong(0) & 0xFFFFFFFFL) + HIGH;
        eeHi = (ee.getLong(1) & 0xFFFFFFFFL) + HIGH;

        JSONObject g0j = d.getJSONObject("g0");
        this.g0 = parseMod("g0", "prores422", g0j);
        this.cv = (g0j.getLong("cv") & 0xFFFFFFFFL) + HIGH;
        this.ctlLo = (g0j.getJSONArray("ctl").getLong(0) & 0xFFFFFFFFL) + HIGH;
        this.ctlHi = (g0j.getJSONArray("ctl").getLong(1) & 0xFFFFFFFFL) + HIGH;
        this.hook = (g0j.getLong("hook") & 0xFFFFFFFFL) + HIGH;
        this.q4k = (g0j.getLong("q4k") & 0xFFFFFFFFL) + HIGH;
        this.hookO = Long.parseUnsignedLong(g0j.getString("hookO"), 16);
        this.q4kO = Long.parseUnsignedLong(g0j.getString("q4kO"), 16);
        this.resMask = g0j.getLong("mask") & 0xFFFFFFFFL;
        this.level = g0j.getInt("lv");

        JSONObject g1j = d.getJSONObject("g1");
        for (java.util.Iterator<String> it = g1j.keys(); it.hasNext(); ) {
            String k = it.next();
            g1.put(k, parseMod("g1", k, g1j.getJSONObject(k)));
        }
        JSONObject g2j = d.getJSONObject("g2");
        for (java.util.Iterator<String> it = g2j.keys(); it.hasNext(); ) {
            String k = it.next();
            g2.put(k, parseMod("g2", k, g2j.getJSONObject(k)));
            JSONObject s = modeJson != null ? modeJson.optJSONObject(k) : null;
            modes.put(k, new ModeSpec(
                    k,
                    s != null ? s.optString("n", k) : k,
                    s != null ? s.optString("out", "") : "",
                    s != null ? s.optString("menu", L.s(L.s("（未标注）"))) : L.s(L.s("（未标注）")),
                    s != null ? s.optString("note", "") : ""));
        }

        if (stockJson != null) {
            JSONArray arr = stockJson.optJSONArray("ops");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    long va = (o.getLong("a") & 0xFFFFFFFFL) + HIGH;
                    stock.add(new StockOp(va,
                            Long.parseUnsignedLong(o.getString("s"), 16),
                            Long.parseUnsignedLong(o.getString("p"), 16),
                            o.getString("m"), o.getString("n")));
                }
            }
        }
    }

    private static Mod parseMod(String group, String name, JSONObject m) throws Exception {
        Mod mod = new Mod(group, name,
                m.optString("t", name),
                m.optString("f", ""),
                m.optInt("v2", 0) != 0);
        JSONArray deps = m.optJSONArray("deps");
        if (deps != null) {
            for (int i = 0; i < deps.length(); i++) mod.deps.add(deps.getString(i));
        }
        JSONArray a = m.getJSONArray("a");
        String o = m.getString("o");
        String v = m.getString("v");
        if (o.length() != a.length()) {
            throw new IllegalArgumentException(name + L.s("：a/o 长度不一致"));
        }
        int p = 0;
        for (int i = 0; i < a.length(); i++) {
            long va = (a.getLong(i) & 0xFFFFFFFFL) + HIGH;
            char c = o.charAt(i);
            int size = (c == 'q') ? 8 : (c == 'd' ? 4 : -1);
            if (size < 0) throw new IllegalArgumentException(name + L.s("：未知写入宽度 '") + c + "'");
            int n = size * 2;
            if (p + n > v.length()) throw new IllegalArgumentException(name + L.s("：v 长度不足"));
            String hex = v.substring(p, p + n);
            p += n;
            mod.ops.add(new Op(va, size, Long.parseUnsignedLong(hex, 16), name));
        }
        if (p != v.length()) throw new IllegalArgumentException(name + L.s("：v 有残留 ") + (v.length() - p) + L.s(" 字符"));
        return mod;
    }

    public static Payload load(Context ctx) throws IOException {
        try {
            JSONObject d = new JSONObject(readAsset(ctx, "payload.json"));
            JSONObject m = new JSONObject(readAsset(ctx, "modes.json"));
            JSONObject s = null;
            try {
                s = new JSONObject(readAsset(ctx, "stock.json"));
            } catch (IOException ignored) {
                // 没有原厂值表时照常启动，只是「无损还原日常包」不可用
            }
            return new Payload(d, m, s);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(L.s("载荷解析失败：") + e, e);
        }
    }

    private static String readAsset(Context ctx, String name) throws IOException {
        InputStream in = ctx.getAssets().open(name);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { in.close(); } catch (IOException ignored) { }
        }
    }

    /** S9_MENU 的倒数第二条 = 菜单指针（builder 侧）。 */
    public long menuPtrA() {
        List<Op> o = g1.get("S9_MENU").ops;
        return o.get(o.size() - 2).va;
    }

    /** S9_MENU 的最后一条 = 菜单指针（WL 侧）。 */
    public long menuPtrB() {
        List<Op> o = g1.get("S9_MENU").ops;
        return o.get(o.size() - 1).va;
    }

    /** 菜单指针被改写后的目标：scratch 菜单表基址。 */
    public long scratchBase() {
        List<Op> o = g1.get("S9_MENU").ops;
        return o.get(o.size() - 1).value;
    }

    public Mod module(String name) {
        if (g1.containsKey(name)) return g1.get(name);
        if (g2.containsKey(name)) return g2.get(name);
        if (g0.name.equals(name)) return g0;
        return null;
    }

    /** g0 里某个地址上的补丁值；没有则返回 null。 */
    public Long g0Value(long va) {
        for (Op op : g0.ops) if (op.va == va) return op.value;
        return null;
    }

    /** 对齐闸门：eq 必须 8 字节对齐，ed 必须 4 字节对齐。 */
    public static String alignError(Op op) {
        if (op.size == 8 && (op.va % 8L) != 0) return L.s("eq 地址未 8 字节对齐");
        if (op.size == 4 && (op.va % 4L) != 0) return L.s("ed 地址未 4 字节对齐");
        return null;
    }

    /**
     * 写窗口闸门。返回 null 表示合法，否则返回原因。
     * allowDispatcher 只给旧派发器方案用：它的代码段与 CTL 块落在
     * P06 末尾与 scratch-status 之间的空隙里（0x11E5AA400..0x11E5AA59F），
     * 不在 wr 窗口内，但同样不是 EEPROM。
     */
    public String rangeError(long va, int size, boolean allowDispatcher) {
        if (va + size - 1 >= eeLo && va <= eeHi) return L.s("落进 EEPROM 禁区");
        for (long[] r : wr) {
            if (va >= r[0] && va + size - 1 <= r[1]) return null;
        }
        if (allowDispatcher && va >= cv && va + size - 1 < ctlHi) return null;
        return L.s("不在可写区间");
    }

    public String windowName(long va) {
        for (int i = 0; i < wr.length; i++) {
            if (va >= wr[i][0] && va <= wr[i][1]) return wrNames[i];
        }
        if (va >= cv && va < ctlHi) return "dispatcher-scratch";
        if (va >= eeLo && va <= eeHi) return "EEPROM";
        return L.s("未分配");
    }

    /** 所有模块的写入条数（自检与界面用）。 */
    public int totalOps() {
        int n = g0.ops.size();
        for (Mod m : g1.values()) n += m.ops.size();
        for (Mod m : g2.values()) n += m.ops.size();
        return n;
    }
}
