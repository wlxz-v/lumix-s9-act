package io.wlxz.s9act;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 第 2 步的 CDC-ACM 串口链路（04DA:FFFE）。
 *
 * 与旧 S9Mod 的关键差别（每一条都对应一个真机踩过的坑）：
 *  - 只认 class 2（comm）+ class 10（data）接口，端点只从 data 接口取；
 *  - SET_LINE_CODING / SET_CONTROL_LINE_STATE 的 wIndex 用 comm 接口号，不是 0；
 *  - 读用 idle 静默判据 + 提示符判据，不等换行（无换行回包不会被扣留）；
 *  - claim / release 成对，close 不传 null。
 */
public final class ConsoleLink implements Shell {

    private static final int CTRL_TIMEOUT = 1500;
    private static final int BULK_TIMEOUT = 2000;
    private static final int READ_CHUNK_TIMEOUT = 200;
    private static final long IDLE_MS = 100;

    private final UsbManager mgr;
    private final UsbDevice dev;
    private UsbDeviceConnection conn;
    private UsbEndpoint epIn;
    private UsbEndpoint epOut;
    private UsbInterface commIface;
    private UsbInterface dataIface;
    private boolean open;

    public ConsoleLink(UsbManager mgr, UsbDevice dev) {
        this.mgr = mgr;
        this.dev = dev;
    }

    public synchronized void open() throws IOException {
        UsbInterface comm = null;
        UsbInterface data = null;
        for (int i = 0; i < dev.getInterfaceCount(); i++) {
            UsbInterface itf = dev.getInterface(i);
            int cls = itf.getInterfaceClass();
            if (cls == UsbConstants.USB_CLASS_CDC_DATA) {
                if (data == null) data = itf;
            } else if (cls == UsbConstants.USB_CLASS_COMM) {
                if (comm == null) comm = itf;
            }
        }
        if (data == null) {
            throw new IOException(L.s("未找到 CDC 数据接口（class 10），设备不是控制台模式"));
        }
        UsbDeviceConnection c = mgr.openDevice(dev);
        if (c == null) {
            throw new IOException(L.s("openDevice 返回 null（USB 权限未授予，或句柄被占用）"));
        }
        conn = c;
        try {
            conn.setInterface(data);
        } catch (Throwable ignored) { }
        if (comm != null) {
            try {
                conn.claimInterface(comm, true);
            } catch (Throwable ignored) { }
        }
        if (!conn.claimInterface(data, true)) {
            conn.close();
            conn = null;
            throw new IOException(L.s("claimInterface(数据接口 id=") + data.getId() + L.s(") 失败"));
        }
        for (int i = 0; i < data.getEndpointCount(); i++) {
            UsbEndpoint ep = data.getEndpoint(i);
            if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (ep.getDirection() == UsbConstants.USB_DIR_IN) {
                if (epIn == null) epIn = ep;
            } else {
                if (epOut == null) epOut = ep;
            }
        }
        if (epIn == null || epOut == null) {
            close();
            throw new IOException(L.s("数据接口上没有成对的 bulk 端点"));
        }
        int wIndex = (comm != null) ? comm.getId() : data.getId();
        setLineCoding(wIndex, 115200);
        setControlLineState(wIndex, 0x03);   // DTR | RTS
        commIface = comm;
        dataIface = data;
        open = true;
        drain();
    }

    private void setLineCoding(int wIndex, int baud) {
        byte[] b = new byte[7];
        b[0] = (byte) (baud & 0xFF);
        b[1] = (byte) ((baud >> 8) & 0xFF);
        b[2] = (byte) ((baud >> 16) & 0xFF);
        b[3] = (byte) ((baud >> 24) & 0xFF);
        b[4] = 0;   // 1 stop bit
        b[5] = 0;   // no parity
        b[6] = 8;   // 8 data bits
        conn.controlTransfer(0x21, 0x20, 0, wIndex, b, b.length, CTRL_TIMEOUT);
    }

    private void setControlLineState(int wIndex, int value) {
        conn.controlTransfer(0x21, 0x22, value, wIndex, null, 0, CTRL_TIMEOUT);
    }

    private void drain() {
        byte[] buf = new byte[512];
        long t0 = System.currentTimeMillis();
        long last = t0;
        boolean any = false;
        while (System.currentTimeMillis() - t0 < 400) {
            int n = conn.bulkTransfer(epIn, buf, buf.length, 100);
            long now = System.currentTimeMillis();
            if (n > 0) {
                any = true;
                last = now;
            } else if (any && now - last >= 150) {
                break;
            }
        }
    }

    private void writeRaw(String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
        int off = 0;
        while (off < b.length) {
            int n = conn.bulkTransfer(epOut, b, off, b.length - off, BULK_TIMEOUT);
            if (n <= 0) throw new IOException(L.s("bulk 写失败（n=") + n + "）");
            off += n;
        }
    }

    @Override
    public synchronized String cmd(String text, int waitMs) throws IOException {
        if (!open || conn == null) throw new IOException(L.s("串口未打开"));
        writeRaw(text + "\r");
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[512];
        long t0 = System.currentTimeMillis();
        long last = t0;
        boolean any = false;
        while (true) {
            int n = conn.bulkTransfer(epIn, buf, buf.length, READ_CHUNK_TIMEOUT);
            long now = System.currentTimeMillis();
            if (n > 0) {
                sb.append(new String(buf, 0, n, StandardCharsets.ISO_8859_1));
                any = true;
                last = now;
                String s = sb.toString();
                if (s.contains("\n>") || s.endsWith(">")) break;
            }
            if (now - t0 > waitMs) break;
            if (any && now - last >= IDLE_MS) break;
        }
        return sb.toString();
    }

    @Override
    public synchronized void close() {
        open = false;
        try {
            if (conn != null && dataIface != null) conn.releaseInterface(dataIface);
        } catch (Throwable ignored) { }
        try {
            if (conn != null && commIface != null) conn.releaseInterface(commIface);
        } catch (Throwable ignored) { }
        try {
            if (conn != null) conn.close();
        } catch (Throwable ignored) { }
        conn = null;
        epIn = null;
        epOut = null;
    }

    @Override
    public boolean isOpen() { return open && conn != null; }

    @Override
    public String describe() {
        return String.format("CDC %04x:%04x iface(comm=%s,data=%s) ep(in=%s,out=%s)",
                dev.getVendorId(), dev.getProductId(),
                commIface == null ? "-" : String.valueOf(commIface.getId()),
                dataIface == null ? "-" : String.valueOf(dataIface.getId()),
                epIn == null ? "-" : String.format("0x%02x", epIn.getAddress()),
                epOut == null ? "-" : String.format("0x%02x", epOut.getAddress()));
    }
}
