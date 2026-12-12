# S9Act — LUMIX DC-S9 Activation Suite

**LUMIX DC-S9 (FW 0210) runtime RAM activation — ProRes, 0% NR, hidden sensor readout modes.**
Pure-RAM, fully reversible, no firmware flashing. Android installer app.

**🌐 Bilingual UI — 中 / EN**, follows the system language automatically (中文系统显示中文，其余显示英文).
**📥 Download latest APK (v2.3.0):** [S9Act-2.3.0-release.apk](https://github.com/wlxz-v/lumix-s9-act/releases/download/v2.3.0/S9Act-2.3.0-release.apk)

---

## 🇨🇳 简体中文

### 免责声明
本项目及其作者与 Panasonic / LUMIX 无任何关联。本工具为个人研究用途，不销售、不担保、不承担任何责任。使用本工具即表示你理解：相机内存修改在理论上存在导致设备故障的风险，一切后果由使用者自行承担。本工具不修改相机固件，仅在运行期向 RAM 写入补丁，关机或取出电池即完全恢复出厂状态。

### 激活方式介绍
1. 准备一台支持 USB Host 的 Android 手机（Android 7+），安装 `S9Act.apk`。
2. 相机进入「服务模式」（写入寄存器 9340=1 后，相机会以 USB PID 0x2370 重新枚举）。
3. 用 USB 数据线连接相机与手机，App 自动拉起。
4. 「注入」页选择日常包（ProRes 422 / All-Intra + 0% 降噪/锐化），点「注入日常包」。
5. 或在「格式」页选择特殊传感器读出模式（6K CinemaScope、3K Open Gate、HFR 100-120p、H.264 4:2:2 等 17 档），点「安装所选」。
6. 校验通过后进入相机菜单确认：新增 ProRes/All-Intra 画质选项、NR 可设 0、模式档生效。

### 警告
- 仅支持 LUMIX DC-S9 固件版本 0210，其它版本地址表不匹配，**可能写入错误地址**。
- 模式档改写的是原厂菜单表项，部分模式下相机菜单显示可能不变。
- 全部写入仅存在于 RAM：**关机或取出电池 5 秒即 100% 恢复原厂状态**，无任何残留。
- 操作期间（写入/校验）不要拔线、不要关机。
- 不当使用可能需要送修；继续使用即视为已知晓并接受风险。

### 项目介绍
S9Act 是 `lumix-s9-mod` 研究工程的 App 化产物：把 DC-S9 的 RAM 激活能力（解锁 ProRes 422/All-Intra 菜单、真 0% 降噪与锐化、17 档自定义传感器读出模式）封装为一个离线、零依赖、纯本地的 Android 安装 App。三页 Apple 风格 UI（注入 / 格式 / 设备），内置 29 项离线自检、地址冲突分析、写入窗口校验与回读校验。不联网、不上传任何数据。

**界面语言**：内置中／英双语，跟随系统语言自动切换——中文系统显示中文，其余系统显示英文。

---

## 🇺🇸 English

### Disclaimer
This project and its author are not affiliated with Panasonic / LUMIX. This tool is for personal research purposes only — no warranty, no liability. By using it you acknowledge that modifying camera memory carries a theoretical risk of device malfunction, and you accept all consequences. The tool does **not** modify firmware: patches are written to RAM at runtime only; powering off or removing the battery restores the camera completely to factory state.

### How Activation Works
1. Prepare an Android phone with USB Host support (Android 7+) and install `S9Act.apk`.
2. Put the camera into Service Mode (register 9340=1; the camera re-enumerates as USB PID 0x2370).
3. Connect camera to phone with a USB data cable — the app launches automatically.
4. On the **Inject** tab choose the daily pack (ProRes 422 / All-Intra + 0% NR/sharpening) and tap *Inject Daily Pack*.
5. Or on the **Formats** tab select special sensor readout modes (6K CinemaScope, 3K Open Gate, HFR 100–120p, H.264 4:2:2 — 17 presets) and tap *Install Selected*.
6. After verification passes, check the camera menu: new ProRes/All-Intra quality options, NR settable to 0, mode presets in effect.

### Warning
- Only for LUMIX DC-S9 firmware 0210. Address tables do not match other firmware versions and **may write to wrong addresses**.
- Mode presets modify original menu table entries; camera menus may not visibly change in some modes.
- Everything written lives in RAM only: **powering off or removing the battery for 5 seconds restores 100% factory state**, zero residue.
- Do not unplug the cable or power off during write/verification.
- Improper use may require service. Using this tool means you understand and accept the risks.

### About the Project
S9Act is the app-ified product of the `lumix-s9-mod` research project: it packages the DC-S9's RAM activation capabilities (unlocking the ProRes 422/All-Intra menus, true 0% noise reduction and sharpening, and 17 custom sensor readout presets) into an offline, dependency-free, fully local Android installer app. Three-tab Apple-style UI (Inject / Formats / Device) with 29 built-in offline self-tests, address-conflict analysis, write-window validation, and read-back verification. No network, no data uploaded.

**UI language**: built-in Chinese / English, switching automatically with the system language — Chinese on zh systems, English everywhere else.

---

## 🇰🇷 한국어

### 면책 조항
이 프로젝트와 저자는 Panasonic / LUMIX와 어떠한 관계도 없습니다. 이 도구는 개인 연구 목적으로 제공되며, 판매하지 않으며 어떠한 보증이나 책임도 지지 않습니다. 이 도구를 사용함으로써 카메라 메모리 수정이 이론적으로 기기 고장의 위험을 수반할 수 있음을 이해하고 모든 결과에 대한 책임을 지는 것에 동의하는 것입니다. 이 도구는 펌웨어를 수정하지 않으며, 런타임에만 RAM에 패치를 기록합니다. 전원을 끄거나 배터리를 제거하면 카메라는 완전히 공장 상태로 복구됩니다.

### 활성화 방법
1. USB Host를 지원하는 Android 폰(Android 7+)을 준비하고 `S9Act.apk`를 설치합니다.
2. 카메라를 서비스 모드로 진입시킵니다(레지스터 9340=1, 카메라가 USB PID 0x2370으로 재열거됨).
3. USB 데이터 케이블로 카메라와 폰을 연결하면 앱이 자동으로 실행됩니다.
4. **주입** 탭에서 일상 팩(ProRes 422 / All-Intra + 0% 노이즈 감소/샤프닝)을 선택하고 *일상 팩 주입*을 누릅니다.
5. 또는 **포맷** 탭에서 특수 센서 리드아웃 모드(6K CinemaScope, 3K Open Gate, HFR 100–120p, H.264 4:2:2 등 17종)를 선택하고 *선택 항목 설치*를 누릅니다.
6. 검증이 통과되면 카메라 메뉴에서 확인합니다: 새로운 ProRes/All-Intra 화질 옵션, NR 0 설정 가능, 모드 프리셋 적용.

### 경고
- LUMIX DC-S9 펌웨어 0210 전용입니다. 다른 버전은 주소 테이블이 일치하지 않아 **잘못된 주소에 기록할 수 있습니다**.
- 모드 프리셋은 원래 메뉴 테이블 항목을 수정하므로, 일부 모드에서 카메라 메뉴 표시가 변경되지 않을 수 있습니다.
- 기록된 모든 내용은 RAM에만 존재합니다: **전원을 끄거나 배터리를 5초간 제거하면 100% 공장 상태로 복구되며**, 잔여물은 없습니다.
- 기록/검증 중에는 케이블을 뽑거나 전원을 끄지 마십시오.
- 부적절한 사용으로 인해 수리가 필요할 수 있습니다. 이 도구를 사용하면 위험을 이해하고 수용한 것으로 간주됩니다.

### 프로젝트 소개
S9Act는 `lumix-s9-mod` 연구 프로젝트의 앱 버전입니다: DC-S9의 RAM 활성화 기능(ProRes 422/All-Intra 메뉴 잠금 해제, 진짜 0% 노이즈 감소 및 샤프닝, 17가지 커스텀 센서 리드아웃 프리셋)을 오프라인, 의존성 없는 완전 로컬 Android 설치 앱으로 패키징합니다. 29개 내장 오프라인 자체 테스트, 주소 충돌 분석, 쓰기 창 검증 및 리드백 검증을 갖춘 3탭 Apple 스타일 UI(주입 / 포맷 / 장치). 네트워크 없음, 데이터 업로드 없음.

**UI 언어**: 중국어 / 영어 내장, 시스템 언어에 따라 자동 전환 — 중국어 시스템은 중국어, 그 외는 영어.

---

## 🇯🇵 日本語

### 免責事項
本プロジェクトおよび作者は Panasonic / LUMIX とは一切関係ありません。本ツールは個人的な研究目的のものであり、販売は行わず、いかなる保証や責任も負いません。本ツールを使用することにより、カメラのメモリ改変が理論上端末故障のリスクを伴うことを理解し、すべての結果に対する責任を負うことに同意したものとみなされます。本ツールはファームウェアを変更せず、実行時にのみ RAM へパッチを書き込みます。電源を切るかバッテリーを外せば、カメラは完全に工場出荷状態に復帰します。

### 活性化の手順
1. USB Host 対応の Android 端末（Android 7+）を用意し、`S9Act.apk` をインストールします。
2. カメラをサービスモードへ移行させます（レジスタ 9340=1、カメラは USB PID 0x2370 として再列挙されます）。
3. USB データケーブルでカメラと端末を接続すると、アプリが自動的に起動します。
4. **注入**タブでデイリーパック（ProRes 422 / All-Intra + 0% ノイズリダクション/シャープネス）を選び、*デイリーパックを注入* をタップします。
5. または **フォーマット**タブで特殊センサー読み出しモード（6K CinemaScope、3K Open Gate、HFR 100–120p、H.264 4:2:2 など 17 種）を選び、*選択をインストール* をタップします。
6. 検証が通ったらカメラのメニューで確認します：新しい ProRes/All-Intra 画質オプション、NR を 0 に設定可能、モードプリセットが有効。

### 警告
- LUMIX DC-S9 ファームウェア 0210 専用です。他のバージョンではアドレステーブルが一致せず、**誤ったアドレスに書き込む可能性があります**。
- モードプリセットは純正のメニューテーブル項目を書き換えるため、一部のモードではカメラのメニュー表示が変わらない場合があります。
- 書き込まれた内容はすべて RAM のみに存在します：**電源を切るかバッテリーを 5 秒間外せば 100% 工場出荷状態に復帰し**、残留は一切ありません。
- 書き込み/検証中はケーブルを抜いたり電源を切らないでください。
- 不適切な使用により修理が必要になる場合があります。本ツールの使用は、リスクを理解し受け入れたものとみなされます。

### プロジェクト紹介
S9Act は `lumix-s9-mod` 研究プロジェクトのアプリ版です：DC-S9 の RAM 活性化機能（ProRes 422/All-Intra メニューのロック解除、真の 0% ノイズリダクションおよびシャープネス、17 種のカスタムセンサー読み出しプリセット）を、オフライン・依存関係なし・完全ローカルの Android インストーラーアプリとしてパッケージ化しました。29 項目の内蔵オフラインセルフテスト、アドレス競合分析、書き込みウィンドウ検証、リードバック検証を備えた 3 タブ Apple スタイル UI（注入 / フォーマット / 端末）。ネットワーク接続なし、データ送信なし。

**UI 言語**: 中国語 / 英語を内蔵し、システム言語で自動切替 — 中国語システムは中国語、それ以外は英語。

---

## Build & Install

```bash
cd android/S9Act && bash _build.sh    # JDK 21 + local SDK + Gradle 8.9, --offline assembleRelease
# output: app/build/outputs/apk/release/app-release.apk
```

```bash
adb install -r android/S9Act/app/build/outputs/apk/release/app-release.apk
```

Current version 2.3.0 / versionCode 7, md5 `44a96be8faa45e7c17dfe9e3a377c5b7`.

## Repository Layout

| Path | Contents |
| --- | --- |
| `android/S9Act` | Gradle project (module `:app`), sources in `app/src/main` |
| `docs/42_S9Act安装App_实现路径_2026-12-10.md` | Implementation path + UI redesign + migration notes |
| `wip/_s9act_*.py` | Pre-migration self-test scripts and screenshots |

---

*For research and educational purposes only.*
