package io.wlxz.s9act;

import java.io.IOException;

/** 每次重连都重新走一遍「找设备 → 开句柄」，重连后必须回传新句柄。 */
public interface ShellProvider {
    Shell open() throws IOException;
}
