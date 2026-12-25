# 比亚迪宋 2016（Android 4.2.2）蓝牙常开助手

专为 **2016 款比亚迪宋（手动挡 / Android 4.2.2, API 17）** 车机设计的轻量级常驻守护 App，用于解决：
1. 车机蓝牙经常自动关闭的问题；
2. 一离开车机自带“蓝牙音乐”页面（如切到导航、桌面、设置等）音乐就自动暂停的问题。

## 功能说明
- **零第三方依赖**：纯原生 Android 4.2.2 (API 17) API，不使用 AndroidX / Support 库，安装包极小、兼容老系统不闪退。
- **蓝牙开关常开**：前台服务监听蓝牙状态，检测到蓝牙关闭时自动重新打开。
- **离开蓝牙页面自动恢复播放**：通过 `ActivityManager.getRunningTasks` 检测前台页面切换，当你离开车机自带蓝牙音乐页面后，延迟（默认 `600ms`，可调 `200ms~3000ms`）发送恢复播放指令并补发一次，绕过原厂页面 `onPause` 时的停止逻辑。
- **自动/手动指定车机蓝牙包名**：可一键扫描车机内所有蓝牙相关应用并锁定包名。
- **开机自启 + 后台保活**：支持车机通电启动自动运行，并持有 `PARTIAL_WAKE_LOCK` 与前台通知。

## 编译为 APK 的方法

当前电脑未检测到 JDK / Android SDK，可任选以下方式编译 APK：

### 方式一：使用 Android Studio（推荐）
1. 安装 **Android Studio**（内置 JDK 与 Android SDK）。
2. 打开本目录 `i:\bluetooth`。
3. 在 SDK Manager 中确保勾选了 **Android 9.0 (API 28)** 的 SDK Platform 与 Build-Tools `28.0.3`（如果安装的是其他版本，将 `app/build.gradle` 中的 `compileSdkVersion` 改成已安装版本即可，注意 `minSdkVersion 17` 和 `targetSdkVersion 17` 保持不变）。
4. 菜单选择 **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**，生成的 APK 位于：
   `app/build/outputs/apk/debug/app-debug.apk`

### 方式二：命令行编译（已装 JDK 8/11 + Android SDK + Gradle 6.7.1 时）
1. 在项目根目录新建 `local.properties`，写入 SDK 路径：
   ```properties
   sdk.dir=C\:\\Users\\你的用户名\\AppData\\Local\\Android\\Sdk
   ```
2. 执行：
   ```powershell
   gradle assembleDebug
   ```

## 安装到比亚迪宋车机后的使用建议
1. 将编译好的 APK 拷贝到 U 盘，插到车机 USB 口安装（需在车机设置中允许“未知来源”）。
2. 打开 **蓝牙常开助手**，确认 4 个勾选项均已开启，点击 **启动守护服务**。
3. 点击 **选择蓝牙音乐App**，从列表里选中车机自带的蓝牙音乐应用（或者保持“自动识别”，先打开一次原厂蓝牙音乐再退出，程序会自动记住包名）。
4. 切换去导航或桌面测试：如果发现音乐停了但没恢复，或者恢复太早被原厂再次暂停，**调大“恢复延迟”**（例如 `800ms ~ 1200ms`）再试。

## 关于比亚迪老款车机 MCU 硬件切换音频源的说明
部分 2016 款比亚迪宋车机（外挂独立蓝牙芯片，由单片机 MCU 直接控制功放声道切换）在退出原厂“蓝牙音乐”界面时，可能是 **MCU 硬件直接切断了蓝牙音频功放通道**（手机端其实还在播放，但车里没声音）。
- 如果是**手机端被车机发指令暂停**（手机屏幕显示已暂停）：本软件的自动恢复播放即可直接解决。
- 如果是**手机还在播但车机功放被切走**：说明蓝牙声道由车机私有 MCU 串口/广播控制，需要获取该车机原厂蓝牙音乐 APK 的反编译包名与私有广播 Action，替换/补充到 `BtAudioHelper.sendBluetoothPlayCommand()` 中。
