# GyroFuse

**把物理手柄和手机陀螺仪合并成一个虚拟 HID 手柄。**
**Fuse a physical gamepad and your phone's gyroscope into one virtual HID controller.**

[下载最新版 / Download](../../releases/latest) · [使用说明（中文）](使用说明.md) · [许可证 / License](LICENSE)

作者 / Author：Henry · B 站 / Bilibili：<https://space.bilibili.com/17908878>

---

## 中文

### 这是什么

GyroFuse 把 **Type-C 或蓝牙物理手柄**（例如盖世小鸡 X5 Lite 这类本身没有陀螺仪的手柄）和
**手机自己的陀螺仪** 合并成 **一个** 虚拟 HID 手柄。系统和游戏只会看到一个控制器，
所以不会出现“两份输入打架、摇杆被抢”的问题。

不需要 root。应用通过 [Shizuku](https://github.com/RikkaApps/Shizuku) 取得 shell 权限，
在原生层完成全部输入处理。

### 特性

- 三种虚拟手柄描述符：**Switch Pro**、**DualShock 4**、**通用 HID**
- 物理手柄用 `EVIOCGRAB` 独占读取，游戏收不到第二份输入
- 陀螺仪 200 Hz 采样，原生层 125/250 Hz 上报；Java 不在输入路径上
- 体感映射到 **右摇杆**（所有游戏可用），也支持 **原生体感通道**（模拟器）
- 触发方式：关闭 / 始终 / 按住 L2 / 按住 R2 / L2 切换 / R2 切换
- 可调灵敏度、水平/垂直独立倍率、响应曲线、死区、平滑、最小输出（防游戏摇杆死区）
- 5 套主题 × 深浅色、横屏页签布局、中英文界面
- 内置自检与运行日志，方便排查 `/dev/uhid`、`EVIOCGRAB` 权限问题

### 工作原理

```text
App（设置界面 / 前台服务 / 陀螺仪 200 Hz）
  │  Shizuku binder（陀螺仪帧、命令）
Shizuku UserService（shell 权限进程）
  │  stdin 定长帧
padgyrod（原生 C，/data/local/tmp/gyropad/padgyrod-vN）
  ├─ /dev/uhid         注册虚拟手柄
  └─ /dev/input/eventN 独占物理手柄（EVIOCGRAB）
```

这不是无障碍注入，也不是屏幕覆盖层：虚拟手柄由内核输入子系统分发，
所以不会和游戏抢焦点。

### 环境要求

- Android 8.0+（minSdk 26），仅 **arm64-v8a**
- 已安装并启动 **Shizuku**（推荐用无线调试启动，不需要 root）
- 部分 OEM 的 SELinux 可能限制 shell 访问 `/dev/uhid` 或 `EVIOCGRAB`，可用应用内「自检」定位

### 安装与使用

1. 从 [Releases](../../releases/latest) 下载 `GyroFuse-1.2.9.apk` 并安装
2. 安装 Shizuku，按它的引导用「无线调试」启动服务
3. 打开 GyroFuse → 授权 Shizuku → 选择物理手柄 → 启动融合
4. 切到游戏，手柄会被识别成虚拟手柄；按住 L2 转动手机即可用体感控制右摇杆

完整步骤、参数说明和故障排查见 **[使用说明.md](使用说明.md)**。

### 构建

需要 JDK 17、Android SDK 36、build-tools 36.0.0；修改原生代码时另需 NDK r27。

```bash
./gradlew assembleDebug          # 调试包（自动使用调试签名）
./gradlew testDebugUnitTest      # Robolectric 测试
./gradlew assembleRelease        # 发布包
```


原生部分：

```bash
cd native
bash build.sh     # 需要 ANDROID_NDK_HOME
bash test.sh      # 协议与体感数学的离线测试（x86 主机即可）
```

仓库已经包含编译好的 `app/src/main/jniLibs/arm64-v8a/libpadgyrod.so`，
只改 Java/资源时不需要重编原生。

### 已知限制

- 只支持 arm64-v8a；Android 8.0 以下无法安装
- Switch Pro / DS4 模式依赖内核的 `hid-nintendo` / `hid-playstation`，缺失时请改用「通用手柄」
- 部分机型（OEM SELinux）会禁止 shell 访问 `/dev/uhid` 或做 `EVIOCGRAB`
- Monster Hunter Rise 安卓移植版不读取手柄陀螺仪，体感只能用「映射到右摇杆」
- 体感是角速度→摇杆速度，不是绝对指向；松手会回到物理右摇杆

### 许可证

本项目是 **source-available**，**不是** OSI 定义的开源软件。

版权所有 © 2026 Henry，**保留所有权利**。
允许个人、非商业使用；允许在**不变更、不收费**的前提下原样分享官方安装包；
禁止修改、销售或用于商业目的。完整条款见 [LICENSE](LICENSE)，也可在应用内「关于 → 许可」查看。

第三方组件仍适用其各自的许可证：Shizuku API（MIT，Copyright © 2021 RikkaW）、
AndroidX Annotation（Apache-2.0）。详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

### 免责声明

本项目与 Nintendo、Sony、Capcom、RikkaApps 均无关联。
虚拟手柄仅在本机使用，不包含任何游戏代码或资源。

---

## English

### What it is

GyroFuse merges a **physical gamepad** (USB-C or Bluetooth, e.g. a GameSir X5 Lite without
a gyroscope) and your **phone's gyroscope** into a **single virtual HID controller**.
Android and games see only one gamepad, so there are no duplicated inputs and no fighting
over the right stick.

No root required. The app uses [Shizuku](https://github.com/RikkaApps/Shizuku) for shell
access and does all input work in native code.

### Features

- Three virtual controller profiles: **Switch Pro**, **DualShock 4**, **generic HID**
- The physical pad is opened with `EVIOCGRAB`, so games never see a second controller
- Gyro sampled at 200 Hz; native layer reports at 125/250 Hz; Java is not in the input path
- Gyro can drive the **right stick** (works in any game) or the **native motion channel**
  (emulators)
- Trigger modes: off / always / hold L2 / hold R2 / toggle L2 / toggle R2
- Adjustable sensitivity, per-axis multipliers, response curve, deadzone, smoothing and
  minimum output (to defeat in-game stick deadzones)
- 5 themes × light/dark, landscape tab layout, Chinese/English UI
- Built-in self-test and logs for `/dev/uhid` / `EVIOCGRAB` permission issues

### How it works

```text
App (settings / foreground service / gyro at 200 Hz)
  │  Shizuku binder (gyro frames, commands)
Shizuku UserService (shell-privileged process)
  │  fixed-size frames over stdin
padgyrod (native C, /data/local/tmp/gyropad/padgyrod-vN)
  ├─ /dev/uhid         registers the virtual pad
  └─ /dev/input/eventN grabs the physical pad (EVIOCGRAB)
```

This is not accessibility injection or an overlay: the virtual pad is dispatched by the
kernel input subsystem, so it does not steal focus from games.

### Requirements

- Android 8.0+ (minSdk 26), **arm64-v8a only**
- **Shizuku** installed and running (started via wireless debugging; no root needed)
- Some OEM SELinux policies block shell access to `/dev/uhid` or `EVIOCGRAB`; use the
  in-app self-test to diagnose

### Install

1. Download `GyroFuse-1.2.9.apk` from [Releases](../../releases/latest) and install it
2. Install Shizuku and start it via wireless debugging
3. Open GyroFuse → authorize Shizuku → select the physical pad → start fusion
4. Switch to your game; hold L2 and tilt the phone to aim with the gyro

See **[使用说明.md](使用说明.md)** for the full manual (Chinese).

### Build

Requires JDK 17, Android SDK 36, build-tools 36.0.0; NDK r27 if you modify native code.

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

Release signing is read from `keystore.properties` in the repository root
(**gitignored — never commit it**):

```properties
storeFile=keystore/gyropad.jks
storePassword=your-password
keyAlias=your-alias
keyPassword=your-password
```

Without that file, the release build is unsigned and debug builds use the default debug key.

Native helper:

```bash
cd native
bash build.sh     # requires ANDROID_NDK_HOME
bash test.sh      # offline protocol and gyro-math tests (runs on an x86 host)
```

A prebuilt `app/src/main/jniLibs/arm64-v8a/libpadgyrod.so` is included, so Java/resource-only
changes do not require rebuilding it.

### Limitations

- arm64-v8a only; Android 8.0+
- Switch Pro / DS4 modes depend on the kernel's `hid-nintendo` / `hid-playstation` drivers;
  fall back to the generic profile if they are missing
- Some OEM SELinux policies block `/dev/uhid` or `EVIOCGRAB`
- The Android port of Monster Hunter Rise does not read gyro; use right-stick mapping
- Gyro is rate-based (angular velocity → stick velocity), not absolute pointing

### License

This project is **source-available**, **not** OSI open source.

Copyright © 2026 Henry. **All rights reserved.**
Personal, non-commercial use is permitted. Unmodified official packages may be shared free
of charge. Modification, sale, or any commercial use is prohibited without prior written
permission. See [LICENSE](LICENSE) (Chinese, with an English summary) or the in-app
About → License page.

Third-party components remain under their own licenses: Shizuku API (MIT, Copyright © 2021
RikkaW) and AndroidX Annotation (Apache-2.0). See
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Disclaimer

Not affiliated with Nintendo, Sony, Capcom or RikkaApps. The virtual pad is local to the
device and contains no game code or assets.
