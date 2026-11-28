# 第三方组件与参考资料

本应用的**自身代码**版权所有 © 2026 Henry，**保留所有权利**（见 LICENSE）：
允许个人非商业使用，并允许在不变更、不收费的前提下原样分享官方安装包；
禁止修改、销售或用于商业目的。第三方组件不适用该声明，仍适用其各自的许可证。

## 运行时依赖

| 组件 | 许可证 | 用途 |
|---|---|---|
| [Shizuku API](https://github.com/RikkaApps/Shizuku-API)（api / provider） | MIT License，Copyright © 2021 RikkaW | 免 root 获取 shell 权限、UserService |
| [AndroidX Annotation](https://developer.android.com/jetpack/androidx) | Apache License 2.0 | Shizuku API 的传递依赖（注解） |
| Android 系统 API | 随系统提供，不随 APK 打包 | 平台控件与系统服务 |

## 仅测试期依赖

| 组件 | 许可证 |
|---|---|
| JUnit 4 | Eclipse Public License 1.0 |
| Robolectric | MIT |

## 协议参考资料（未复制代码）

- Linux 内核 [`hid-nintendo.c`](https://git.kernel.org/pub/scm/linux/kernel/git/torvalds/linux.git/tree/drivers/hid/hid-nintendo.c)（GPL-2.0）
  与 [`hid-playstation.c`](https://git.kernel.org/pub/scm/linux/kernel/git/torvalds/linux.git/tree/drivers/hid/hid-playstation.c)（GPL-2.0）：
  用于确认 Switch Pro / DualShock 4 的报文长度、字段偏移与子命令格式。
  **仅参考协议事实，未复制其源代码**（协议与常量属于功能性信息）。
- [Nintendo Switch Reverse Engineering](https://github.com/dekuNukem/Nintendo_Switch_Reverse_Engineering)：
  Switch 手柄报文与校准数据的公开整理。
- [Android-Gyroscope-MC](https://github.com/WuDi-ZhanShen/Android-Gyroscope-MC)：
  仅作为“陀螺仪映射右摇杆”的思路启发，**未使用其代码、界面或资源**。

## 商标

Nintendo Switch、PlayStation、DualShock 为其各自权利人的商标。
本项目与 Nintendo / Sony / Capcom 无任何关联，仅为个人自用工具。
