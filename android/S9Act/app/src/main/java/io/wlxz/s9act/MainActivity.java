package io.wlxz.s9act;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * S9 Act —— LUMIX DC-S9（FW 0210）RAM 运行期激活器。
 *
 * 全部 100% 运行期：只写 DRAM，断电（关机扣电池 5 秒）即完全复原。
 * 第 1 步走服务模式 vendor USB（WebView 里没有 WebUSB，只能在 Java 做），
 * 第 2 步走 CDC-ACM 串口，之后是下发与回读校验。
 *
 * UI：三页（注入 / 格式 / 设备）+ 底部共享日志面板 + 标签栏，启动默认停在「设备」页。
 */
public class MainActivity extends Activity {

    private static final String ACTION_USB_PERMISSION = "io.wlxz.s9act.USB_PERMISSION";
    private static final int VID = 0x04DA;
    private static final int PID_SERVICE = 0x2370;
    private static final int PID_CONSOLE = 0xFFFE;
    private static final String VERSION = "2.3.0";

    private UsbManager mgr;
    private Payload payload;
    private Installer installer;
    private String loadError;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat ts = new SimpleDateFormat("HH:mm:ss", Locale.US);

    // ---- UI ----
    private Ui ui;
    private LogPanel logPanel;
    private FrameLayout pageHost;
    private final List<View> pages = new ArrayList<>();
    private final List<TabItem> tabItems = new ArrayList<>();
    private int page = 2;

    private TextView svcStateTv;
    private TextView conStateTv;
    private TextView handleTv;
    private TextView dailyStateTv;
    private IosSwitch swProres;
    private IosSwitch swNr0;
    private IosSwitch swAutoScroll;
    private Button dailyBtn;
    private Button modeInstallBtn;
    private TextView modeBanner;
    private LinearLayout modeList;
    private String modeFilter = "all";
    private final Map<String, ModeRow> modeRows = new LinkedHashMap<>();
    private final Set<String> selModes = new LinkedHashSet<>();

    private final List<Button> buttons = new ArrayList<>();
    private volatile boolean cancel;
    private volatile boolean busy;
    private File logFile;
    private final StringBuilder logBuf = new StringBuilder();

    private static final class ModeRow {
        final String key;
        final View root;
        final CheckView check;
        final String category;

        ModeRow(String key, View root, CheckView check, String category) {
            this.key = key;
            this.root = root;
            this.check = check;
            this.category = category;
        }
    }

    private interface Task {
        void run(Installer.Progress pr) throws Exception;
    }

    private final ShellProvider provider = () -> {
        UsbDevice dev = findDevice(PID_CONSOLE);
        if (dev == null) {
            throw new IOException(L.s("没找到相机控制台（04DA:FFFE）。先做第 1 步，再保持开机拔插 USB 线"));
        }
        if (!mgr.hasPermission(dev)) {
            requestPerm(dev);
            throw new IOException(L.s("未授予 USB 权限，已发起授权请求，请允许后重试"));
        }
        ConsoleLink c = new ConsoleLink(mgr, dev);
        c.open();
        return c;
    };

    private final Installer.Progress progress = new Installer.Progress() {
        @Override
        public void log(String line) {
            MainActivity.this.log(line);
        }

        @Override
        public void progress(int done, int total) {
            main.post(() -> {
                if (logPanel != null) logPanel.setProgress(done, total);
            });
        }

        @Override
        public boolean cancelled() {
            return cancel;
        }
    };

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            String a = intent.getAction();
            if (ACTION_USB_PERMISSION.equals(a)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                log(granted ? L.s("USB 权限已授予") : L.s("USB 权限被拒绝"));
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(a)) {
                log(L.s("插入：") + devName(intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)));
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(a)) {
                log(L.s("拔出：") + devName(intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)));
                if (installer != null) installer.close();
            }
            refreshStatus();
        }
    };

    // ------------------------------------------------------------ 生命周期 ---

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mgr = (UsbManager) getSystemService(Context.USB_SERVICE);
        File dir = getExternalFilesDir(null);
        logFile = new File(dir != null ? dir : getFilesDir(), "s9act.log");
        try {
            payload = Payload.load(this);
        } catch (IOException e) {
            payload = null;
            loadError = e.getMessage();
        }
        buildUi();
        if (payload != null) {
            installer = new Installer(payload, provider);
            log(L.s("载荷 OK：schema ") + payload.schema + " · " + payload.model + " · FW " + payload.fw
                    + L.s(" · 原生 ") + nativeOps() + L.s(" 条 · 模式 ") + payload.g2.size() + L.s(" 档")
                    + L.s(" · 原厂值表 ") + payload.stock.size() + L.s(" 条")
                    + L.s(" · 派发器 ") + payload.g0.ops.size() + L.s(" 条（已下线，仅实验）"));
            log(L.s("日志文件：") + logFile.getAbsolutePath());
        } else {
            log(L.s("✘ 载荷加载失败：") + loadError);
        }
        registerUsb();
        refreshStatus();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(usbReceiver);
        } catch (Throwable ignored) { }
        if (installer != null) installer.close();
        io.shutdownNow();
        super.onDestroy();
    }

    private void registerUsb() {
        IntentFilter f = new IntentFilter();
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        f.addAction(ACTION_USB_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(usbReceiver, f);
        }
    }

    // ------------------------------------------------------------ 设备 ---

    private static String devName(UsbDevice d) {
        if (d == null) return "?";
        return String.format("%04x:%04x", d.getVendorId(), d.getProductId());
    }

    private UsbDevice findDevice(int pid) {
        for (UsbDevice d : mgr.getDeviceList().values()) {
            if (d.getVendorId() == VID && d.getProductId() == pid) return d;
        }
        return null;
    }

    private void requestPerm(UsbDevice dev) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(this, 0, new Intent(ACTION_USB_PERMISSION), flags);
        mgr.requestPermission(dev, pi);
    }

    private void requestAll() {
        for (UsbDevice d : mgr.getDeviceList().values()) {
            if (d.getVendorId() == VID && !mgr.hasPermission(d)) {
                log(L.s("申请 USB 权限：") + devName(d));
                requestPerm(d);
            }
        }
    }

    private void refreshStatus() {
        if (mgr == null) return;
        UsbDevice svc = findDevice(PID_SERVICE);
        UsbDevice con = findDevice(PID_CONSOLE);
        if (svcStateTv != null) svcStateTv.setText(state(svc));
        if (conStateTv != null) conStateTv.setText(state(con));
        if (handleTv != null) {
            boolean open = installer != null && installer.shell() != null && installer.shell().isOpen();
            handleTv.setText(open ? installer.shell().describe() : L.s("未打开"));
        }
    }

    private String state(UsbDevice d) {
        if (d == null) return L.s("未连接");
        return mgr.hasPermission(d) ? L.s("已连接，权限已授予") : L.s("已连接，未授权");
    }

    private int nativeOps() {
        if (payload == null) return 0;
        return payload.g1.get("S9_0B").ops.size()
                + payload.g1.get("S9_NR0").ops.size()
                + payload.g1.get("S9_MENU").ops.size();
    }

    // ------------------------------------------------------------ 任务调度 ---

    private void run(String title, Task t) {
        if (payload == null || installer == null) {
            log(L.s("载荷没加载成功，无法执行"));
            return;
        }
        if (busy) {
            log(L.s("忙：等当前任务结束，或点日志面板的「取消」"));
            return;
        }
        busy = true;
        cancel = false;
        if (logPanel != null) {
            logPanel.setIdle();
            logPanel.setBusy(true);
        }
        refreshButtons();
        log("▶ " + title);
        io.execute(() -> {
            try {
                t.run(progress);
                log("✔ " + title + L.s(" 完成"));
            } catch (Throwable e) {
                log("✘ " + title + L.s(" 失败：") + e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                main.post(() -> {
                    busy = false;
                    if (logPanel != null) logPanel.setBusy(false);
                    refreshButtons();
                    refreshStatus();
                });
            }
        });
    }

    private void refreshButtons() {
        for (Button x : buttons) x.setEnabled(!busy);
        if (dailyBtn != null) dailyBtn.setEnabled(!busy && !dailyModules().isEmpty());
        if (modeInstallBtn != null) modeInstallBtn.setEnabled(!busy && !selModes.isEmpty());
    }

    private void confirm(String title, String msg, String okLabel, final Runnable onOk) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setNegativeButton(L.s("取消"), null)
                .setPositiveButton(okLabel, (d, w) -> onOk.run())
                .show();
    }

    // ------------------------------------------------------------ 任务 ---

    private void taskPhase1() {
        run(L.s("第 1 步：写 9340=1 打开 RAM 串口"), pr -> {
            UsbDevice dev = findDevice(PID_SERVICE);
            if (dev == null) {
                throw new IOException(L.s("没找到服务模式设备（04DA:2370）。相机要先进入服务模式再插线"));
            }
            if (!mgr.hasPermission(dev)) {
                requestPerm(dev);
                throw new IOException(L.s("未授予 USB 权限，已发起授权请求，请允许后重试"));
            }
            ServiceLink sl = new ServiceLink(mgr, dev);
            try {
                sl.open();
                pr.log(L.s("链路：") + sl.describe());
                sl.setSelector(1, pr::log);
            } finally {
                sl.close();
            }
        });
    }

    private void taskConnect() {
        run(L.s("连接串口并校验身份"), pr -> {
            installer.close();
            installer.ensure(pr);
        });
    }

    private void taskStatus() {
        run(L.s("读状态"), pr -> {
            installer.ensure(pr);
            Installer.Status s = installer.status(pr);
            pr.log(String.format("hook @0x%x = %016x  %s", payload.hook, s.hook,
                    s.hookInstalled ? L.s("已打补丁") : (s.hook == s.hookStock ? L.s("原厂") : L.s("未知值"))));
            pr.log(String.format("4K gate @0x%x = %016x  %s", payload.q4k, s.q4k,
                    s.q4kPatchedOn ? L.s("NOP 已生效") : (s.q4k == s.q4kStock ? L.s("原厂") : L.s("未知值"))));
            for (int i = 0; i < 4; i++) {
                pr.log(String.format("CTL[%d] @0x%x = %016x", i, payload.ctlLo + 8L * i, s.ctl[i]));
            }
            pr.log(s.ctlMagic ? L.s("CTL magic = PRO2：派发器已装") : L.s("CTL 未初始化"));
        });
    }

    private void taskInstall(List<String> names, String label) {
        run(L.s("装 ") + label, pr -> {
            installer.ensure(pr);
            List<Payload.Op> ops = installer.plan(names);
            installer.validate(ops, false);
            pr.log(L.s("共 ") + ops.size() + L.s(" 条写入，约 ") + Math.round(ops.size() / payload.cps) + L.s(" 秒"));
            installer.push(ops, pr);
            List<Installer.Mismatch> bad = installer.verify(ops, pr);
            if (!bad.isEmpty()) {
                Installer.Mismatch m = bad.get(0);
                throw new IOException(L.s("回读校验失败 ") + bad.size() + L.s(" 处，第一处 @0x")
                        + Long.toHexString(m.va) + " got=" + String.format("%016x", m.got)
                        + " want=" + String.format("%016x", m.want)
                        + " mask=" + String.format("%016x", m.mask));
            }
            pr.log(L.s("回读校验通过：") + ops.size() + L.s(" 条全部一致"));
            pr.log(L.s("现在在机内切一次「录制文件格式」或 PAL/NTSC，强制 UI 重读菜单表"));
        });
    }

    private List<String> dailyModules() {
        List<String> n = new ArrayList<>();
        if (swProres != null && swProres.isChecked()) {
            n.add("S9_0B");
            n.add("S9_MENU");
        }
        if (swNr0 != null && swNr0.isChecked()) n.add("S9_NR0");
        return n;
    }

    private void taskInstallDaily() {
        List<String> names = dailyModules();
        if (names.isEmpty()) {
            log(L.s("两个开关都关着，没有可注入的内容"));
            return;
        }
        String label = names.size() == 3 ? L.s("日常包（ProRes + 0%NR）")
                : (names.contains("S9_0B") ? L.s("日常包（仅 ProRes）") : L.s("日常包（仅 0%NR）"));
        taskInstall(names, label);
    }

    private void taskStatusDaily() {
        run(L.s("读日常包状态"), pr -> {
            installer.ensure(pr);
            Installer.DailyStatus s = installer.statusDaily(pr);
            pr.log(L.s("原厂 ") + s.stock + L.s(" / 已打补丁 ") + s.patched + L.s(" / 未知 ") + s.unknown
                    + L.s("（共 ") + (s.stock + s.patched + s.unknown) + L.s(" 条）"));
            pr.log(String.format(L.s("菜单指针 A @0x%x = %016x"), payload.menuPtrA(), s.ptrA));
            pr.log(String.format(L.s("菜单指针 B @0x%x = %016x"), payload.menuPtrB(), s.ptrB));
            pr.log(s.menuRepointed ? L.s("菜单指针已指向 scratch 表（日常包已注入）") : L.s("菜单指针为原厂值"));
            for (String u : s.unknownNames) pr.log(L.s("未知值：") + u);
            final String txt = L.s("原厂 ") + s.stock + L.s(" · 已注入 ") + s.patched
                    + (s.unknown > 0 ? L.s(" · 未知 ") + s.unknown : "");
            main.post(() -> {
                if (dailyStateTv != null) dailyStateTv.setText(txt);
            });
        });
    }

    private void taskVerifyDaily() {
        List<String> names = dailyModules();
        if (names.isEmpty()) {
            log(L.s("两个开关都关着，没有可校验的内容"));
            return;
        }
        run(L.s("回读校验（不写入）"), pr -> {
            installer.ensure(pr);
            List<Payload.Op> ops = installer.plan(names);
            pr.log(L.s("校验 ") + ops.size() + L.s(" 条（只读，不写入）"));
            List<Installer.Mismatch> bad = installer.verify(ops, pr);
            if (bad.isEmpty()) {
                pr.log(L.s("全部一致：当前内容与所选开关一致"));
            } else {
                Installer.Mismatch m = bad.get(0);
                pr.log(L.s("不一致 ") + bad.size() + L.s(" 处，第一处 @0x") + Long.toHexString(m.va)
                        + " got=" + String.format("%016x", m.got)
                        + " want=" + String.format("%016x", m.want));
            }
        });
    }

    private void confirmRestoreDaily() {
        if (payload == null || payload.stock.isEmpty()) {
            log(L.s("没有原厂值表（assets/stock.json 缺失），无法还原"));
            return;
        }
        confirm(L.s("无损还原日常包"),
                L.s("将按原厂值表写回 ") + payload.stock.size() + L.s(" 条（菜单指针最先），")
                        + L.s("每条写完立即回读，回读不符立刻中止。\n\n")
                        + L.s("scratch 菜单表 280 条不还原（RAM 区，断电即清）。\n\n确定还原？"),
                L.s("还原"), this::taskRestoreDaily);
    }

    private void taskRestoreDaily() {
        run(L.s("无损还原日常包"), pr -> {
            installer.ensure(pr);
            int n = installer.restoreDaily(pr);
            pr.log(L.s("已写回 ") + n + L.s(" 条原厂值"));
            pr.log(L.s("现在在机内切一次「录制文件格式」或 PAL/NTSC，强制 UI 重读菜单表"));
            main.post(() -> {
                if (dailyStateTv != null) dailyStateTv.setText(L.s("已还原（建议再读一次状态）"));
            });
        });
    }

    private void taskInstallModes() {
        if (payload == null) {
            log(L.s("载荷没加载成功，无法执行"));
            return;
        }
        List<String> names = new ArrayList<>(selModes);
        if (names.isEmpty()) {
            log(L.s("先选至少一档模式"));
            return;
        }
        List<Installer.Conflict> conf = Installer.conflicts(payload, names);
        List<String> slots = Installer.slotClash(payload, names);
        if (conf.isEmpty() && slots.isEmpty()) {
            runInstallModes(names, false, false);
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(L.s("已选 ")).append(names.size()).append(L.s(" 档：\n\n"));
        if (!conf.isEmpty()) {
            sb.append(L.s("· 同址不同值 ")).append(conf.size()).append(L.s(" 处，后选者覆盖先选者\n"));
            int show = Math.min(3, conf.size());
            for (int i = 0; i < show; i++) {
                Installer.Conflict c = conf.get(i);
                sb.append("  @0x").append(Long.toHexString(c.va)).append(" ← ")
                        .append(TextUtils.join(" → ", c.mods)).append('\n');
            }
            if (conf.size() > show) {
                sb.append(L.s("  … 其余 ")).append(conf.size() - show).append(L.s(" 处\n"));
            }
        }
        if (!slots.isEmpty()) {
            sb.append(L.s("· 同一原厂菜单槽被多档占用 ")).append(slots.size()).append(L.s(" 处：\n"));
            for (String s : slots) sb.append("  ").append(s).append('\n');
        }
        sb.append(L.s("\n仍然安装？"));
        confirm(L.s("多档冲突"), sb.toString(), L.s("仍然安装"), () -> runInstallModes(names, true, false));
    }

    private void runInstallModes(final List<String> names, boolean skipConflict, boolean skipMenu) {
        run(L.s("装模式档 ×") + names.size(), pr -> {
            installer.ensure(pr);
            if (!skipMenu && installer.menuRepointed()) {
                main.post(() -> confirm(L.s("日常包已注入"),
                        L.s("菜单指针已指向 scratch 表（0x") + Long.toHexString(payload.scratchBase()) + "）。\n\n"
                                + L.s("模式档改的是原厂表项，可能不显示。\n")
                                + L.s("建议：先断电复原，或先装模式档再装日常包。\n\n仍然安装？"),
                        L.s("仍然安装"), () -> runInstallModes(names, skipConflict, true)));
                throw new IOException(L.s("日常包菜单指针已重定向，已中止（可点「仍然安装」）"));
            }
            for (Installer.Conflict c : Installer.conflicts(payload, names)) {
                pr.log(L.s("同址不同值 @0x") + Long.toHexString(c.va) + " ← "
                        + TextUtils.join(" → ", c.mods) + L.s("（以后者为准）"));
            }
            for (String s : Installer.slotClash(payload, names)) {
                pr.log(L.s("同一原厂菜单槽被多档占用（只有最后下发的那档生效）：") + s);
            }
            List<Payload.Op> ops = installer.plan(names);
            installer.validate(ops, false);
            pr.log(L.s("共 ") + ops.size() + L.s(" 条写入，约 ") + Math.round(ops.size() / payload.cps) + L.s(" 秒"));
            installer.push(ops, pr);
            List<Installer.Mismatch> bad = installer.verify(ops, pr);
            if (!bad.isEmpty()) {
                Installer.Mismatch m = bad.get(0);
                throw new IOException(L.s("回读校验失败 ") + bad.size() + L.s(" 处，第一处 @0x")
                        + Long.toHexString(m.va) + " got=" + String.format("%016x", m.got)
                        + " want=" + String.format("%016x", m.want));
            }
            pr.log(L.s("回读校验通过。切到另一画质档再切回，让机内重新装载该档"));
        });
    }

    private void taskDispatcher() {
        if (payload == null) {
            log(L.s("载荷没加载成功，无法执行"));
            return;
        }
        List<Installer.Conflict> c = Installer.conflicts(payload,
                Arrays.asList(payload.g0.name, "S9_0B"));
        if (!c.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            sb.append(L.s("派发器 g0 与日常包 S9_0B 共享 ")).append(c.size()).append(L.s(" 个地址且值不同：\n"));
            for (Installer.Conflict x : c) {
                sb.append("· @0x").append(Long.toHexString(x.va)).append(" ← ")
                        .append(TextUtils.join(" → ", x.mods)).append('\n');
            }
            sb.append(L.s("\n同时装会互相覆盖。仍然安装派发器？"));
            confirm(L.s("派发器与日常包冲突"), sb.toString(), L.s("仍然安装"), this::runDispatcher);
            return;
        }
        runDispatcher();
    }

    private void runDispatcher() {
        run(L.s("装旧派发器 g0（实验）"), pr -> {
            installer.ensure(pr);
            List<Payload.Op> ops = installer.planDispatcher();
            installer.validate(ops, true);
            pr.log(L.s("共 ") + ops.size() + L.s(" 条（代码 → CTL → 4K gate → hook）"));
            installer.push(ops, pr);
            List<Installer.Mismatch> bad = installer.verify(ops, pr);
            if (!bad.isEmpty()) throw new IOException(L.s("回读校验失败 ") + bad.size() + L.s(" 处"));
            pr.log(L.s("回读校验通过"));
        });
    }

    private void taskRestoreDispatcher() {
        run(L.s("无损卸载派发器"), pr -> {
            installer.ensure(pr);
            installer.restoreDispatcher(pr);
            pr.log(L.s("派发器已卸载：hook / CTL / 4K gate 均回到原厂值"));
        });
    }

    private void taskSelfTest() {
        run(L.s("离线自检（不碰相机）"), pr -> {
            SelfTest.Result r = SelfTest.run(payload);
            for (String l : r.lines) pr.log(l);
            if (!r.ok) throw new IOException(L.s("自检未通过"));
        });
    }

    // ------------------------------------------------------------ 日志 ---

    private void log(String s) {
        final String line = ts.format(new Date()) + "  " + s + "\n";
        synchronized (logBuf) {
            logBuf.append(line);
        }
        appendFile(line);
        main.post(() -> {
            if (logPanel != null) logPanel.append(line);
        });
    }

    private void appendFile(String line) {
        try (FileWriter w = new FileWriter(logFile, true)) {
            w.write(line);
        } catch (IOException ignored) { }
    }

    private void clearLog() {
        synchronized (logBuf) {
            logBuf.setLength(0);
        }
        if (logPanel != null) logPanel.clear();
        log(L.s("日志已清空"));
    }

    private void copyLog() {
        String s;
        synchronized (logBuf) {
            s = logBuf.toString();
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("s9act", s));
            log(L.s("日志已复制（") + s.length() + L.s(" 字符）"));
        }
    }

    // ------------------------------------------------------------ 界面骨架 ---

    private void buildUi() {
        ui = new Ui(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.col(R.color.bg));

        pageHost = new FrameLayout(this);
        root.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        logPanel = new LogPanel(this, ui,
                v -> {
                    cancel = true;
                    log(L.s("请求取消…"));
                },
                v -> clearLog(),
                v -> copyLog());
        root.addView(logPanel.root, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(buildTabBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);

        pages.add(buildInjectPage());
        pages.add(buildFormatPage());
        pages.add(buildDevicePage());
        for (View p : pages) {
            pageHost.addView(p, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        showPage(2);
    }

    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundResource(R.drawable.bg_tabbar);
        String[] names = {L.s("注入"), L.s("格式"), L.s("设备")};
        int[] icons = {R.drawable.ic_tab_inject, R.drawable.ic_tab_format, R.drawable.ic_tab_device};
        for (int i = 0; i < names.length; i++) {
            TabItem item = new TabItem(this, i, icons[i], names[i], this::showPage);
            bar.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabItems.add(item);
        }
        return bar;
    }

    private void showPage(int i) {
        page = i;
        for (int k = 0; k < pages.size(); k++) {
            pages.get(k).setVisibility(k == i ? View.VISIBLE : View.GONE);
        }
        for (int k = 0; k < tabItems.size(); k++) {
            tabItems.get(k).setSelected(k == i);
        }
    }

    private LinearLayout pageContent() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, ui.dp(6), 0, ui.dp(18));
        return l;
    }

    private View scroll(LinearLayout content) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private void register(Button b) {
        buttons.add(b);
    }

    // ------------------------------------------------------------ 第 1 页 · 注入 ---

    private View buildInjectPage() {
        LinearLayout content = pageContent();
        content.addView(ui.largeTitle(L.s("注入")));

        content.addView(ui.sectionTitle(L.s("日常包")));
        LinearLayout card = ui.card();
        swProres = new IosSwitch(this);
        ui.switchRow(card, "ProRes 422 / All-Intra", L.s("S9_0B · 6 条 + 菜单表 282 条"), swProres);
        card.addView(ui.divider());
        swNr0 = new IosSwitch(this);
        ui.switchRow(card, L.s("0% 降噪与锐化"), L.s("S9_NR0 · 28 条"), swNr0);
        card.addView(ui.divider());
        ui.valueRow(card, L.s("菜单表"), L.s("S9_MENU · 随附注入"));
        content.addView(card);
        content.addView(ui.footnote(L.s("两个开关都开 = 316 条；只开 ProRes = 288 条；只开 0%NR = 28 条。")
                + L.s("全部只写 DRAM，断电即复原。")));

        dailyBtn = ui.primary(L.s("注入日常包"), v -> taskInstallDaily());
        ui.addTo(content, dailyBtn, 16, 10, 2);
        register(dailyBtn);

        content.addView(ui.sectionTitle(L.s("状态")));
        LinearLayout sc = ui.card();
        dailyStateTv = ui.valueRow(sc, L.s("日常包"), L.s("未读取"));
        sc.addView(ui.divider());
        ui.valueRow(sc, L.s("原厂值表"),
                payload != null ? payload.stock.size() + L.s(" 条") : "—");
        sc.addView(ui.divider());
        ui.buttonRow(sc,
                ui.secondary(L.s("读取日常包状态"), v -> taskStatusDaily()),
                ui.secondary(L.s("回读校验（不写入）"), v -> taskVerifyDaily()));
        content.addView(sc);

        content.addView(ui.sectionTitle(L.s("还原")));
        LinearLayout rc = ui.card();
        ui.noteIn(rc, L.s("无损还原日常包：按原厂值表写回 ") + (payload != null ? payload.stock.size() : 0)
                + L.s(" 条（菜单指针最先），每条写完立即回读，回读不符立刻中止。")
                + L.s("scratch 菜单表 280 条不还原（RAM 区，断电即清）。"));
        Button rb = ui.danger(L.s("无损还原日常包"), v -> confirmRestoreDaily());
        ui.addTo(rc, rb, 16, 4, 14);
        register(rb);
        content.addView(rc);
        content.addView(ui.footnote(L.s("100% 复原：关机后扣电池 5 秒。")));

        swProres.setChecked(true, false);
        swNr0.setChecked(true, false);
        swProres.setListener((v, on) -> updateDailyButton());
        swNr0.setListener((v, on) -> updateDailyButton());
        updateDailyButton();
        return scroll(content);
    }

    private void updateDailyButton() {
        if (dailyBtn == null) return;
        int n = countOps(dailyModules());
        dailyBtn.setText(n > 0 ? L.s("注入日常包 · ") + n + L.s(" 条") : L.s("注入日常包"));
        refreshButtons();
    }

    private int countOps(List<String> names) {
        if (payload == null) return 0;
        Map<Long, Payload.Op> uniq = new LinkedHashMap<>();
        for (String n : names) {
            Payload.Mod m = payload.module(n);
            if (m == null) continue;
            for (Payload.Op op : m.ops) uniq.put(op.va, op);
        }
        return uniq.size();
    }

    // ------------------------------------------------------------ 第 2 页 · 格式 ---

    private View buildFormatPage() {
        LinearLayout content = pageContent();
        content.addView(ui.largeTitle(L.s("格式")));
        content.addView(ui.footnote(payload != null
                ? payload.g2.size() + L.s(" 档自定义传感器读出模式。档与档之间大量共享地址，")
                + L.s("多选时后选者覆盖先选者，安装前会二次确认。")
                : L.s("载荷未加载。")));

        String[] labels = {L.s("全部"), "2K", "3K", "4K", "6K", L.s("实验")};
        String[] tags = {"all", "2k", "3k", "4k", "6k", "exp"};
        Ui.Segmented seg = ui.segmented(labels, tags, 0, (i, tag) -> {
            modeFilter = tag;
            applyModeFilter();
        });
        ui.addTo(content, seg.root, 16, 8, 8);

        modeList = new LinearLayout(this);
        modeList.setOrientation(LinearLayout.VERTICAL);
        content.addView(modeList);
        buildModeRows();

        // 列表可滚，冲突提示 + 安装按钮吸在日志面板上方，不用滚完 17 张卡才看得到
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(scroll(content), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setBackgroundColor(ui.col(R.color.bg));
        footer.setPadding(0, ui.dp(6), 0, ui.dp(10));

        modeBanner = ui.banner("");
        modeBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams banLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        banLp.setMargins(ui.dp(16), 0, ui.dp(16), ui.dp(6));
        footer.addView(modeBanner, banLp);

        modeInstallBtn = ui.primary(L.s("安装所选 · 0 条"), v -> taskInstallModes());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.setMargins(ui.dp(16), 0, ui.dp(16), 0);
        footer.addView(modeInstallBtn, btnLp);
        register(modeInstallBtn);

        page.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        applyModeFilter();
        updateModeUi();
        return page;
    }

    private static String categoryOf(String key, Payload.Mod m) {
        if (m.experimental) return "exp";
        String k = key.toLowerCase(Locale.US);
        if (k.startsWith("2k")) return "2k";
        if (k.startsWith("3k")) return "3k";
        if (k.startsWith("cs6k") || k.startsWith("6k")) return "6k";
        if (k.contains("4k")) return "4k";
        return "other";
    }

    private void buildModeRows() {
        if (payload == null || modeList == null) return;
        for (Map.Entry<String, Payload.Mod> e : payload.g2.entrySet()) {
            final String key = e.getKey();
            Payload.Mod m = e.getValue();
            Payload.ModeSpec sp = payload.modes.get(key);
            String name = sp != null ? sp.name : key;
            String out = sp != null ? sp.out : "";
            String menu = sp != null ? sp.menu : L.s("（未标注）");
            String note = sp != null ? sp.note : "";

            LinearLayout card = ui.card();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(ui.dp(56));
            row.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            row.setBackgroundResource(R.drawable.bg_row);

            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.addView(ui.text(name, 16, R.color.text_primary));
            if (!out.isEmpty()) left.addView(ui.text(out, 13, R.color.text_secondary));
            left.addView(ui.text(L.s("原厂档位 ") + menu, 13, R.color.text_tertiary));
            if (!note.isEmpty()) left.addView(ui.text(note, 12, R.color.text_tertiary));
            row.addView(left, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            CheckView check = ui.check();
            row.addView(check);
            card.addView(row);
            card.addView(ui.divider());

            LinearLayout foot = new LinearLayout(this);
            foot.setOrientation(LinearLayout.HORIZONTAL);
            foot.setGravity(Gravity.CENTER_VERTICAL);
            foot.setMinimumHeight(ui.dp(36));
            foot.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
            foot.addView(ui.text(m.ops.size() + L.s(" 条"), 13, R.color.text_secondary));
            if (m.experimental) {
                TextView tag = ui.text(L.s("实验"), 12, R.color.warn);
                tag.setPadding(ui.dp(8), 0, 0, 0);
                foot.addView(tag);
            }
            card.addView(foot);

            ui.addTo(modeList, card, 16, 0, 8);

            final ModeRow mr = new ModeRow(key, card, check, categoryOf(key, m));
            row.setOnClickListener(v -> toggleMode(mr));
            check.setOnClickListener(v -> toggleMode(mr));
            modeRows.put(key, mr);
        }
    }

    private boolean visibleUnder(ModeRow r) {
        return "all".equals(modeFilter) || modeFilter.equals(r.category);
    }

    private void applyModeFilter() {
        for (ModeRow r : modeRows.values()) {
            r.root.setVisibility(visibleUnder(r) ? View.VISIBLE : View.GONE);
        }
        updateModeUi();
    }

    private void toggleMode(ModeRow r) {
        if (selModes.contains(r.key)) {
            selModes.remove(r.key);
            ui.setCheck(r.check, false);
        } else {
            selModes.add(r.key);
            ui.setCheck(r.check, true);
        }
        updateModeUi();
    }

    private void updateModeUi() {
        if (payload == null) return;
        List<String> names = new ArrayList<>(selModes);
        int ops = countOps(names);
        if (modeInstallBtn != null) {
            modeInstallBtn.setText(L.s("安装所选 · ") + ops + L.s(" 条"));
        }
        if (modeBanner != null) {
            StringBuilder sb = new StringBuilder();
            if (names.size() >= 2) {
                List<Installer.Conflict> conf = Installer.conflicts(payload, names);
                List<String> slots = Installer.slotClash(payload, names);
                if (!conf.isEmpty()) {
                    sb.append(L.s("⚠ 同址不同值 ")).append(conf.size()).append(L.s(" 处，后选者覆盖先选者"));
                }
                if (!slots.isEmpty()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(L.s("⚠ 同一原厂菜单槽被多档占用 ")).append(slots.size()).append(L.s(" 处"));
                }
            }
            int hidden = 0;
            for (String k : names) {
                ModeRow r = modeRows.get(k);
                if (r != null && !visibleUnder(r)) hidden++;
            }
            if (hidden > 0) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(L.s("· 其中 ")).append(hidden).append(L.s(" 档不在当前筛选里"));
            }
            modeBanner.setText(sb.toString());
            modeBanner.setVisibility(sb.length() > 0 ? View.VISIBLE : View.GONE);
        }
        refreshButtons();
    }

    // ------------------------------------------------------------ 第 3 页 · 设备 ---

    private View buildDevicePage() {
        LinearLayout content = pageContent();
        content.addView(ui.largeTitle(L.s("设备")));

        content.addView(ui.sectionTitle(L.s("阶段 1 · 服务模式 04DA:2370")));
        LinearLayout c1 = ui.card();
        svcStateTv = ui.valueRow(c1, L.s("状态"), L.s("未连接"));
        c1.addView(ui.divider());
        ui.buttonRow(c1,
                ui.secondary(L.s("刷新 / 申请权限"), v -> {
                    requestAll();
                    refreshStatus();
                }),
                ui.primary(L.s("写 9340 = 1"), v -> taskPhase1()));
        content.addView(c1);
        content.addView(ui.footnote(L.s("相机需先进入服务模式再插线。只改 RAM 的 selector，EEPROM 存档必须保持原厂 0。")));

        content.addView(ui.sectionTitle(L.s("阶段 2 · 控制台 04DA:FFFE")));
        LinearLayout c2 = ui.card();
        conStateTv = ui.valueRow(c2, L.s("状态"), L.s("未连接"));
        c2.addView(ui.divider());
        handleTv = ui.valueRow(c2, L.s("串口句柄"), L.s("未打开"));
        c2.addView(ui.divider());
        Button bConnect = ui.primary(L.s("连接并校验身份"), v -> taskConnect());
        Button bStatus = ui.secondary(L.s("读状态"), v -> taskStatus());
        Button bClose = ui.secondary(L.s("断开"), v -> {
            if (installer != null) {
                installer.close();
                log(L.s("已关闭串口句柄"));
                refreshStatus();
            }
        });
        register(bConnect);
        register(bStatus);
        register(bClose);
        ui.buttonRow(c2, bConnect, bStatus, bClose);
        content.addView(c2);
        content.addView(ui.footnote(L.s("第 1 步做完后保持开机，拔插 USB 线，相机重枚举成 CDC 串口（115200 8N1，DTR+RTS）。")));

        content.addView(ui.sectionTitle(L.s("载荷")));
        LinearLayout c3 = ui.card();
        if (payload != null) {
            ui.valueRow(c3, L.s("机型 / 固件"), payload.model + " · FW " + payload.fw);
            c3.addView(ui.divider());
            ui.valueRow(c3, "schema", String.valueOf(payload.schema));
            c3.addView(ui.divider());
            ui.valueRow(c3, L.s("原生条目"), nativeOps() + L.s(" 条"));
            c3.addView(ui.divider());
            ui.valueRow(c3, L.s("模式档"), payload.g2.size() + L.s(" 档"));
            c3.addView(ui.divider());
            ui.valueRow(c3, L.s("原厂值表"), payload.stock.size() + L.s(" 条"));
            c3.addView(ui.divider());
            ui.valueRow(c3, L.s("派发器 g0"), payload.g0.ops.size() + L.s(" 条 · 已下线"));
            c3.addView(ui.divider());
            ui.valueRow(c3, L.s("写入速率"), payload.cps + L.s(" 条/秒"));
        } else {
            ui.noteIn(c3, L.s("载荷加载失败：") + loadError);
        }
        content.addView(c3);

        content.addView(ui.sectionTitle(L.s("实验与诊断")));
        LinearLayout c4 = ui.card();
        Button bDisp = ui.secondary(L.s("装派发器 g0"), v -> taskDispatcher());
        Button bUndisp = ui.secondary(L.s("无损卸载派发器"), v -> taskRestoreDispatcher());
        Button bSelf = ui.secondary(L.s("离线自检（不碰相机）"), v -> taskSelfTest());
        register(bDisp);
        register(bUndisp);
        register(bSelf);
        ui.buttonRow(c4, bDisp, bUndisp);
        ui.buttonRow(c4, bSelf);
        ui.noteIn(c4, L.s("派发器 g0 与日常包 S9_0B 共享 1 个地址（4K gate），值不同则安装前会提示冲突。")
                + L.s("装完必须卸载或断电，否则菜单可能异常。"));
        content.addView(c4);

        content.addView(ui.sectionTitle(L.s("设置")));
        LinearLayout c5 = ui.card();
        swAutoScroll = new IosSwitch(this);
        swAutoScroll.setChecked(true, false);
        swAutoScroll.setListener((v, on) -> {
            if (logPanel != null) logPanel.setAutoScroll(on);
            log(L.s("日志自动滚动：") + (on ? L.s("开") : L.s("关")));
        });
        ui.switchRow(c5, L.s("日志自动滚动"), null, swAutoScroll);
        c5.addView(ui.divider());
        ui.valueRow(c5, L.s("深色模式"), L.s("跟随系统"));
        content.addView(c5);

        content.addView(ui.sectionTitle(L.s("关于")));
        LinearLayout c6 = ui.card();
        ui.valueRow(c6, "S9 Act", VERSION);
        c6.addView(ui.divider());
        ui.valueRow(c6, L.s("支持固件"), L.s("仅 FW 0210"));
        c6.addView(ui.divider());
        ui.valueRow(c6, L.s("运行方式"), L.s("100% RAM · 断电即复原"));
        c6.addView(ui.divider());
        ui.valueRow(c6, L.s("日志文件"), logFile.getAbsolutePath(), 12, 2);
        content.addView(c6);

        return scroll(content);
    }
}
