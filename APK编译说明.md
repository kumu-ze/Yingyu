# 构建映屿

只想安装直连版，可从 [3.0.4 正式版发布页](https://github.com/kumu-ze/Yingyu/releases/tag/v3.0.4) 下载 APK。以下步骤用于自行构建、修改和测试。

## 准备环境

安装 JDK 17 或 21、Android SDK Platform 35 和 Build Tools 35.0.0。将 `JAVA_HOME`、`ANDROID_HOME` 分别指向 JDK 和 SDK，或在 Android Studio 里配置。工程使用 Gradle Wrapper 8.7 和 Android Gradle Plugin 8.6.0，初次构建需要下载依赖。三个应用包均无需 NDK、CMake 或 Git 子模块。

```sh
git clone https://github.com/kumu-ze/Yingyu.git
cd Yingyu
./gradlew :app-mirror:assembleDirect
```

Windows 使用 `.\gradlew.bat` 替换 `./gradlew`。在 macOS 或 Linux 上可直接使用上面的命令。

| 应用 | Gradle 任务 | APK 相对模块构建目录的位置 |
| --- | --- | --- |
| 映屿直连 | `:app-mirror:assembleDirect` | `outputs/apk/direct/app-mirror-direct.apk` |
| 映屿 DisplayLink | `:app-mirror:assembleDebug` | `outputs/apk/debug/app-mirror-debug.apk` |
| 映屿·扩展 | `:app-extend:assembleDebug` | `outputs/apk/debug/app-extend-debug.apk` |

默认模块构建目录为 `<模块>/build`。若设置了 `CONNECT_SCREEN_BUILD_ROOT`，则为 `<指定目录>/build/<模块>`。Windows 存在 `E:\Cache` 时，默认使用 `E:\Cache\ConnectScreen` 作为外部构建根目录。多个工作副本请分别指定目录。

## Windows 路径含中文时

PowerShell 7 的辅助脚本会在独立目录下创建英文路径副本，集中存放构建、缓存、日志和调试密钥。只编辑原始仓库，脚本每次都会重新同步 `source` 子目录。请使用专用目录，避免和源码重叠。脚本要求构建目录和 SDK 都在非 C 盘，直接使用 Gradle Wrapper 无此限制。

```powershell
$root = 'D:\Build\Yingyu'
.\build-on-i.ps1 -BuildRoot $root -SdkRoot $env:ANDROID_HOME -JavaHome $env:JAVA_HOME
adb devices
adb install -r "$root\apk\app-mirror-direct.apk"
```

默认构建上表三项并复制到 `apk`。可用 `-Tasks ':app-mirror:assembleDirect'` 单独构建，或在依赖缓存齐全后加 `-Offline`。直连与带驱动包同为 `com.connect_screen.mirror`，不能并存。扩展端是 `com.connect_screen.extend`。请勿同时让两个应用控制同一块外屏。

这三种构建使用本机调试签名，直连版关闭应用调试。签名不一致时不能覆盖安装。保管好自己的签名密钥，切勿打包或公开整个构建目录。

## 测试与校验

```sh
./gradlew -PuiChecks :app-mirror:testDirectUnitTest :app-mirror:testDebugUnitTest :app-extend:testDebugUnitTest
./gradlew :app-mirror:lintDirect :app-mirror:lintDebug :app-extend:lintDebug
```

省略 `-PuiChecks` 只跑常规单元测试。启用后，Robolectric 首次运行还会下载 API 35 运行库。界面预览输出到测试目录下的 `ui-tests/previews`。测试通过不代表所有实体外屏和转接器都兼容。

使用 Python 3.9 以上校验三个包。若直接使用 Gradle，请先把表内三个 APK 放入同一目录。以下示例沿用 PowerShell 脚本的输出目录。

```powershell
python .\scripts\verify-apks.py --sdk $env:ANDROID_HOME --apk-dir "$root\apk" --write-sums
```

可加 `--previous <旧版镜像APK路径>` 比对签名。脚本检查包名、权限、签名、原生库、固件、文件对齐和已移除的功能，并可输出 SHA-256 清单。

## 工程结构

- `app-mirror` 提供直连版和带驱动版，`app-extend` 负责显示器、窗口和输入设备管理。
- `shared` 提供两端共用的界面、显示策略、主屏电源和触控生命周期逻辑。它以源码目录方式加入两个应用。
- `hidden-api-stub` 提供系统接口声明。
- `termux-x11-app` 和 `termux-x11-shell-loader` 是独立的 X11 组件。后者需要现有调试密钥，使用 `-Px11Loader` 或显式指定该模块任务才会加载。

[返回首页](README.md) · [本版验证记录](BUILD_OUTPUT.md)
