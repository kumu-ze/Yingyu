<h1 align="center">映屿 · Yingyu</h1>

<p align="center"><strong>外屏放演示文稿，手机看讲稿。也可以让两块屏幕显示同一幅画面。</strong></p>

<p align="center">
  <a href="https://github.com/kumu-ze/Yingyu/releases/download/v3.0.4/Yingyu-3.0.4-direct.apk"><strong>下载 3.0.4 正式版 APK（有线直连）</strong></a> ·
  <a href="https://github.com/kumu-ze/Yingyu/releases/tag/v3.0.4">发布说明与校验值</a> ·
  <a href="APK编译说明.md">从源码构建</a> ·
  <a href="BUILD_OUTPUT.md">验证记录</a>
</p>

<p align="center">
  <img src="docs/images/tablet-home.png" width="74%" alt="平板上的映屿，已选独立异屏和微软桌面，等待接入显示器">
  <img src="docs/images/phone-night.png" width="21.3%" alt="手机深色模式下的镜像同屏入口">
</p>

映屿（原「屏易连」）让 Android 手机或平板通过有线连接使用外接显示器。选 **镜像同屏**，外屏跟随主屏。选 **独立异屏**，外屏运行指定应用或桌面，主屏仍能做别的事。没有鼠标时，可以把手机当作触控板。

## 我需要装哪个版本？

| 手边的设备或需求 | 选择 | 最低系统 |
| --- | --- | --- |
| USB-C 视频线、DP 或 HDMI 视频转接器 | [映屿 · 直连版](https://github.com/kumu-ze/Yingyu/releases/tag/v3.0.4) | Android 9 |
| 标有 DisplayLink 的 USB 显卡或扩展坞 | [映屿 · 带驱动版](APK编译说明.md)，自行构建 | Android 9 |
| 分别管理多台显示器、窗口和输入设备 | [映屿·扩展](APK编译说明.md)，自行构建 | Android 8 |

**只想让外屏单独跑一个应用，直连版就够了。** 先确认设备支持 USB-C 视频输出，线缆和转接器也要支持视频。只有充电和数据功能的 USB-C 口无法靠安装应用开启视频输出。

> 3.0.4 正式版沿用已测试的直连 APK，使用调试签名，已关闭应用调试。已安装同版的用户无需重装。[查看测试范围](BUILD_OUTPUT.md)。3.x 已移除 Moonlight / Sunshine 无线串流，[v2.0](https://github.com/kumu-ze/Yingyu/releases/tag/v2.0) 保留为历史版本。

## 第一次连接

1. **选择模式。** 打开映屿。想复制主屏，点「镜像同屏」。想让外屏独立工作，点「独立异屏」→「副屏应用」，选一个应用或启动器。选择启动器不会更改手机的默认桌面。
2. **按需授权。** 原生镜像可以直接试用。遇到录屏提示时按系统指引操作。部分设备的独立显示、副屏触控和硬件息屏需要 [Shizuku](https://shizuku.rikka.app/zh-hans/)，可从首页「启动帮助」查看步骤。
3. **接入显示器。** 选对显示器输入源，等首页显示「镜像投屏中」或「异屏运行中」。异屏时可用「触控板」移动光标，支持的设备还能用「触摸屏」直接操作副屏。
4. **按需关闭内屏。** 点「主屏息屏」，按音量键恢复。使用低亮度黑屏时，轻触即可恢复。结束时拔线或点「停止服务并退出」。

<details>
<summary><strong>调整外屏缩放、键鼠、声音和息屏</strong></summary>

在「投屏设置」里调整 DPI、旋转、键鼠分配与输入法。部分选项下次连接才生效。开启「后台投屏时保持唤醒」后，每次连接最多保持 4 小时，系统休眠时间不变。

![映屿平板端投屏设置](docs/images/tablet-settings.png)

</details>

## 连接遇到问题

| 现象 | 可以先试什么 |
| --- | --- |
| 一直显示「等待连接」 | 确认系统已识别外屏，检查输入源、线缆和转接器，再点「重新检测」。 |
| 已识别外屏，应用没打开 | 确认 Shizuku 显示「已连接」，重新选择能从桌面启动的应用，再点「重新连接」。部分系统会限制外屏任务或受保护内容。 |
| 主屏没亮起来 | 先按音量键，再断开线缆。若启用了低亮度黑屏，轻触屏幕。 |
| 安装时提示签名冲突 | 直连版和带驱动版共用包名，只有签名一致才能覆盖。请先保留原安装和数据。 |

排查时请记录设备型号、Android 版本、连接线或扩展坞型号、投屏模式和复现步骤。可从「运行诊断」查看日志，公开分享前请删去个人信息。截图为应用布局自动渲染的预览。

## 开发与许可

[构建和安装](APK编译说明.md) · [验证记录](BUILD_OUTPUT.md) · [维护者 kumu-ze](https://github.com/kumu-ze) · [GPL v3](LICENSE)

本项目源自 [taowen/connect-screen.com](https://github.com/taowen/connect-screen.com)。权限支持来自 [Shizuku](https://github.com/RikkaApps/Shizuku)，X11 代码来自 [Termux:X11](https://github.com/termux/termux-x11)，设置分组和息屏回退参考了 [ExtBridge](https://github.com/duppjuzo/ExtBridge) 的公开说明。

DisplayLink® 是 Synaptics Incorporated 的注册商标。本项目与该公司没有官方关联。驱动、固件和其他第三方文件适用各自许可。
