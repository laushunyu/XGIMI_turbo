# XGIMI_turbo

极米 H6 串流助手，面向 **H6 高亮定焦版 G0054 / M7642 / Android 9** 的非官方实验工具。支持遥控器操作，适合在 Moonlight 串流前调整画质、解码和投影输出。

[下载最新 APK](https://github.com/laushunyu/XGIMI_turbo/releases/latest) · [反馈问题](https://github.com/laushunyu/XGIMI_turbo/issues)

## 使用前

当前适配的固件指纹为 `MediaTek/m7642_db/m7642:9/PPR2.180905.006.A1/xgimi03201755:user/release-keys`。应用依赖极米系统库与本机驱动，其他型号或固件未验证。安装前请记录原有画质、梯形校正和输出设置。

1. 从 Releases 下载签名 APK，使用投影仪本地安装器安装，或在已授权的电脑上执行 `adb install -r H6-Tuner-v7.7.apk`。
2. 打开「H6 串流助手」，等待读取当前设置。首次建议先查看「联动详情」。
3. 从首页预览「串流游戏模式」的改动，确认后再应用。解码设置变更后请重新连接串流。
4. 退出游戏后可关闭串流模式，按界面提示核对恢复结果。单独调整的底层设置请另行核对。

## 功能和边界

| 入口 | 作用 |
| --- | --- |
| 游戏模式 | 选择极米 HDMI 游戏模式、可调整运动补偿和降噪的助手模式，或关闭 |
| MStar 游戏模式 | 请求低延迟解码和内部送显通道。实际路径取决于播放器和解码器 |
| PQ 游戏标志 | 单独读写 HD0 参数 9，可用系统短片静音试播。开启可能把插帧档位清零，关闭后请核对参数 12 |
| 梯形抗锯齿 | 调整抗锯齿属性，切换画质时可能被覆盖 |
| DLP 输出 | 查看硬件快照、输出时序和 XPR 配置。1080p 240 Hz 为未实测的实验档 |
| 冷重启 | 打开极米电源菜单，再选择「重启」。此入口尚未完成整机重启验证 |

**风险提示**　部分设置会影响全局视频播放，可能出现黑屏、断流、画质变化或菜单值与驱动读数不一致。试用输出时序期间请勿退出助手或切换输入。超时后助手会尝试恢复，进程中断时无法保证恢复。投影输出刷新率、Android 刷新率和实际串流帧率可能不同，读数不能证明端到端延迟。

## 从源码构建

Windows PowerShell 下使用 JDK 17、Android SDK Platform 28、Build Tools 34 和 Zig 0.13.0。设置 `JAVA_HOME`，在 `H6_NATIVE_TOOLS` 目录准备 `ziglang\zig.exe` 和与设备匹配的 ARMv7 Android `libc.so`。后者仅用于链接，可从自己的设备提取。请使用独立工具目录。

```powershell
$env:H6_NATIVE_TOOLS = 'C:\tools\h6-native'
adb pull /system/lib/libc.so "$env:H6_NATIVE_TOOLS\libc.so"
.\build.ps1 -SdkTools "$env:ANDROID_HOME\build-tools\34.0.0" -AndroidJar "$env:ANDROID_HOME\platforms\android-28\android.jar" -JavaHome $env:JAVA_HOME
```

产物为 `H6-Tuner.apk`。首次构建会在 `%LOCALAPPDATA%\H6Tuner\signing` 创建本地签名密钥。请妥善保管，不要上传。自行签名的 APK 无法直接覆盖签名不同的 Release 版本。

主机端 DLP 协议模拟测试可通过 `zig cc tests/dlp_protocol.c -o dlp-test.exe` 编译，再执行 `.\dlp-test.exe`。该测试不连接投影仪。
