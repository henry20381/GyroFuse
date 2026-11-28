# GyroFuse 1.2.9

把物理手柄和手机陀螺仪合并成一个虚拟 HID 手柄。免 root，通过 Shizuku 取得 shell 权限。
Fuse a physical gamepad and your phone's gyroscope into one virtual HID controller — no root,
via Shizuku.

---

## 中文


### 下载

- **GyroFuse-1.2.9.apk**（见下方 Assets）
- SHA-256：`de2dbe5c650697e18dab2571cd9c59d98892a18719e8a76f9a5d9737094a7531`
- 源码：GitHub 自动生成的 `Source code (zip / tar.gz)`，无需手动上传
  （如需自定义文件名，也可以用 `git archive` 打包后作为额外附件上传）

### 环境要求

- Android 8.0+（minSdk 26），仅 arm64-v8a
- 需自行安装并启动 [Shizuku](https://github.com/RikkaApps/Shizuku)（无线调试方式，无需 root）
- 部分 OEM 的 SELinux 可能限制 `/dev/uhid` 或 `EVIOCGRAB`，可用应用内「自检」定位

### 安装

1. 下载并安装 APK（未知来源需允许一次）
2. 启动 Shizuku
3. 打开 GyroFuse → 授权 Shizuku → 选择手柄 → 启动融合

详细说明见仓库中的 `使用说明.md`。

---

## English


### Download

- **GyroFuse-1.2.9.apk** (see Assets below)
- SHA-256: `de2dbe5c650697e18dab2571cd9c59d98892a18719e8a76f9a5d9737094a7531`
- Source: GitHub's auto-generated `Source code (zip / tar.gz)`

### Requirements

- Android 8.0+ (minSdk 26), arm64-v8a only
- [Shizuku](https://github.com/RikkaApps/Shizuku) installed and running (wireless debugging;
  no root)
- Some OEM SELinux policies may block `/dev/uhid` or `EVIOCGRAB`; use the in-app self-test

### Install

1. Download and install the APK
2. Start Shizuku
3. Open GyroFuse → authorize Shizuku → select the pad → start fusion

See `使用说明.md` for the full manual (Chinese).

---

## 许可 / License

版权所有 © 2026 Henry，保留所有权利。允许个人非商业使用，以及在不变更、不收费的前提下原样分享
官方安装包；禁止修改、销售或用于商业目的。
Copyright © 2026 Henry. All rights reserved. Personal, non-commercial use and free sharing of
unmodified official packages are permitted; modification, sale and commercial use are not.

第三方组件 / Third-party: Shizuku API (MIT, © 2021 RikkaW), AndroidX Annotation (Apache-2.0).
与 Nintendo / Sony / Capcom / RikkaApps 无关联。Not affiliated with Nintendo, Sony, Capcom or
RikkaApps.
