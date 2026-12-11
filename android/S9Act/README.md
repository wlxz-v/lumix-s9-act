# S9Act · 原生 USB 激活 App（v2.0.0）

把 LUMIX DC-S9（FW 0210）的 **RAM-only 激活能力**做成一个可直接安装的安卓 App：
手机 + OTG 线 + 相机，全程不依赖 WebView / WebUSB / WebSerial。

- package `io.wlxz.s9act` · minSdk 24 · targetSdk 34 · 纯 Java（无第三方依赖）
- 载荷：`dist_web/payload.js` → `gen_assets.py` → `app/src/main/assets/payload.json`
  （sha256 `2f7cf833239f482f2761a13843960f2e6454cf904d62437eb0596ac51a055109`，与源载荷逐字节一致）
- 产物：`app/build/outputs/apk/release/app-release.apk`（约 51 KB，debug keystore 签名，可直接装）

## 为什么重做（旧 android/S9Mod 的结构性缺陷）

旧壳把 `dist_web/index.html` 塞进 WebView，再叠一层 Java USB 桥。审计结论是**不可修**，必须换架构：

| 缺陷 | 后果 |
| --- | --- |
| WebView 内没有 WebUSB | 第 1 步（服务模式写 9340）在手机上根本做不了 |
| `makeNativeSerialTransport.write()` 调 `swrite()`，`swrite()` 在 `port.writable` 为假时又调回 `TRANSPORT.write()` | 写通路无限互递归，任何写入都到不了 Java，表现为"连上了、读回全空" |
| CDC 控制请求 `wIndex` 写死 0 | `SET_CONTROL_LINE_STATE` / `SET_LINE_CODING` 打在错误接口上，DTR/RTS 与波特率全部无效 |
| 端点取"任意接口的第一个 bulk 对" | MSC 接口也有 bulk，可能一个接口都不 claim 却把 `connected=true` |
| 读分帧必须等到 `\n` | 无换行回包被永久扣留（真机 dq 回包就常无换行） |
| DETACHED 只置标志、ATTACHED 不重开 | 拔插一次就彻底掉线 |
| `conn`/`epIn`/`epOut`/`connected` 无同步，`_open` 跑在 UI 线程 | 竞态 + 主线程阻塞 |

S9Act 的做法：**不要 WebView**。两阶段协议、下发器、校验器全部用 Java 重写，UI 只有一层原生控件。

## 架构

```
MainActivity.java   纯代码 UI（ScrollView + 控件）、USB 广播、单线程任务池、日志
  ├─ Payload.java     载荷解析 + 三道闸门（对齐 / EEPROM 禁区 / 写窗口 + 派发器白名单）
  ├─ ServiceLink.java 阶段 1：服务模式 vendor USB（04DA:2370）
  ├─ ConsoleLink.java 阶段 2：CDC-ACM 串口（04DA:FFFE）
  ├─ Installer.java   写序 / 去重 / 活性探针 / 折叠校验 / 断线重连 / 无损卸载
  └─ SelfTest.java    离线自检（FakeShell 顶替串口，不碰相机）
```

### 阶段 1 · 服务模式（ServiceLink）

- 设备 `04DA:2370`，接口 class `0xFF` / subclass `0xA0` / protocol `0xB0`，EP OUT `0x01` / IN `0x81`
- control OUT：`bmRequestType=0x40 bRequest=0x00 wValue=0 wIndex∈{0,1}`；bulk 收包按 `decode_short` 校验
  （16 字节、`[0]=0x08 [1]=0x00 [2]=0xFF [3]=cmd`、`[14]=sum([1:14])&0xFF`、`[15]=0x00`）
- `probe()`：`0x02→0x03` 取 model_id（必须 `DSCD641`）、`0x73→0x74`、`pkt_fw_block(0xA3)`、
  `pkt_config(0x10,live/saved)` + `pkt_config(0x11,saved)`，读 0x2000 块 `0x680` 处的 u16 = selector 9340
- `setSelector(1)` 闸门：model_id = `DSCD641`、saved 0x10/0x11 必须为 0、live 必须为 0（已为 1 则提示拔插）；
  ACK 两取其一（`resp[3]==0x01` 且 `[4:14]` 全零，或 `resp[3]==0x34` 且整包全零）；
  写后重读 live bank 逐字节比对，只允许 `0x680/0x681` 变化，saved 必须逐字节未变
- 写完**保持开机**拔插 USB → 相机重枚举为 CDC-ACM（`04DA:FFFE`）

### 阶段 2 · CDC 串口（ConsoleLink）

- 只认 class 2（comm）+ class 10（data），端点**只从 data 接口取**，`setInterface` + `claimInterface`
- `SET_LINE_CODING`(0x21/0x20) 115200 8N1、`SET_CONTROL_LINE_STATE`(0x21/0x22, 0x03) 的 `wIndex` 用 **comm 接口号**
- 读判据：提示符 `>` **或** idle 100 ms 静默（不等换行，真机 dq 回包常无换行）
- 命令：`dq <addr>`（地址必须 8B 对齐，回一行两个 qword）、`eq <addr> <16hex>`、`ed <addr> <8hex>`、`version`
  行结束 `\r`；**shell 不回显命令**，所以活性探针一律用 `dq`，绝不用 `echo`

### 下发器（Installer）

- `plan(names)`：按地址去重——**位置取首次出现、值取最后一次出现**；`S9_MENU`（切两个菜单指针）必须整包最后
- `validate()`：EEPROM 禁区 `0x10F810000..0x10F9163FF` 永不可写；写窗口 6 段（P05 / P06 / P09 / scratch-status / scratch-menu / scratch-ctu）；
  派发器方案额外白名单 `[0x11E5AA400, 0x11E5AA5A0)`（code+CTL 落在 P06 末尾与 scratch 之间的空隙，不在任何 wr 窗内）
  `eq` 必须 8B 对齐、`ed` 必须 4B 对齐
- `push()`：写前 `requireAlive`（先 dq 包内第一个地址，无回传就不盲写）；每模块首尾各一次 dq 分段探针；
  单条写失败 → 关句柄 → 1.2 s → 重开 → 重跑身份校验，最多重试 6 次
- 速率：`eq` 后 151 ms、`ed` 后 120 ms（约 6.6 条/秒）
- `verify()`：把全部 `eq/ed` 折成 qword → `(want, mask)`（`ed` 落 `va&4` 高半字时 mask 只置对应半字），
  排序后相邻 qword 复用上一条 dq 的第二个 qword；**连续 3 次无回传判通道死**；回读不符**不自动重写**
- `restoreDispatcher()`：hook → CTL 清零 → 4K gate，先 dq、已等于目标则跳过
- 冲突检测：`conflicts()`（同址不同值）、`slotClash()`（同菜单槽）

## 预置包

| 按钮 | 内容 | 条数 |
| --- | --- | --- |
| A 原生 ProRes | `S9_0B` + `S9_MENU` | 288 |
| B 0% 降噪 | `S9_NR0` | 28 |
| C 日常包 | `S9_0B` + `S9_NR0` + `S9_MENU` | 316（去重后） |
| 模式档 | 17 档（2K OG 120p / 3K CS 120p / 3K OG 100p / 4K CS 240 / 6K CS 25p / 4K OG 4:2:2 ×2 …） | 21–147 / 档 |
| 实验：装派发器 g0 | 旧 Hook 方案（web 端已下线） | 53 |

菜单指针固定是整包**最后两条**：`0x11C44BA70` / `0x11C93F298` → `0x11E5B4000`。

## 真机四步

1. 相机进**服务模式**，OTG 连手机 → App 自动被 `USB_DEVICE_ATTACHED` 唤起 → 点「写 9340=1」
2. **保持开机**拔插 USB，相机重枚举为 `04DA:FFFE` → 点「连接并校验身份」（`version` 必须同时含 `DC-S9` 与 `0210`）
3. 点「读状态」确认链路与载荷 → 选包（A / B / C / 模式档）→ 下发 → 自动回读校验
4. **在机内切一次录制格式（或 PAL/NTSC）强制 UI 重读菜单表**；模式档需切到另一画质档再切回

恢复原厂：关机扣电池 5 秒 = 100% 复原（RAM-only）；派发器档可用「无损卸载派发器」双向还原。

## 构建

```bash
cd android/S9Act
python gen_assets.py          # 重新生成 assets/payload.json + modes.json
./_build.sh                  # JAVA_HOME=D:/DSH/android-tools/jdk-21.0.13, ANDROID_HOME=D:/DSH/android-sdk
```

`_build.sh` 用 Gradle 8.9 绝对路径 + `--offline assembleRelease`；签名用 `~/.android/debug.keystore`。

## 已验证 / 未验证

已验证（Android 14 模拟器 `emulator-5554`，真机 APK 运行时）：

- 「离线自检（不碰相机）」**29 项全过**：schema/model/fw、g0=53、S9_0B=6 / S9_NR0=28 / S9_MENU=282、g2=17、
  全部 1734 条写入过闸门（违规 0）、EEPROM / 对齐 / 窗口外被拦、日常包 316 条且菜单指针在最后两条、
  派发器写序、下发后回读 0 处不符、改坏 qword 能被抓到、装卸后 hook / 4K gate 回原厂且 CTL 清零、
  链路无回传时中止、冲突与槽位冲突识别

未验证（需要真机 + OTG）：

- 阶段 1 vendor control/bulk 在真机服务模式下的实际握手
- 阶段 2 CDC 在真机上的 DTR/RTS 与 dq/eq 实际回包时序
- 真机上 6.6 条/秒的写入速率是否需要再放慢

日志：优先写 `getExternalFilesDir(null)/s9act.log`，外部存储不可用时回退到内部 `files/`（模拟器上实测走了回退分支）。
