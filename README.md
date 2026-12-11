<p align="center">
  <img src="app/src/main/res/drawable-nodpi/farm_guardian_mark.png" width="144" alt="FarmHome 巴哥守望员 Logo">
</p>

<h1 align="center">FarmHome Android</h1>

<p align="center">
  <strong>让每一路田园画面，都有可落地的智能守护。</strong><br>
  多源视频接入 · 端侧与远程推理 · 告警截图 · Go/Hugo 服务同步
</p>

<p align="center">
  <a href="release/FarmHome-1.0.0-debug.apk"><img alt="Release v1.0.0" src="https://img.shields.io/badge/release-v1.0.0-4F8A5B?style=flat-square"></a>
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-JVM%2017-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="LiteRT" src="https://img.shields.io/badge/LiteRT-YOLOv5s%20INT8-FF6F00?style=flat-square">
  <img alt="Video sources" src="https://img.shields.io/badge/video-Camera2%20%7C%20MJPEG%20%7C%20ROS-2F81F7?style=flat-square">
  <img alt="Upstream license" src="https://img.shields.io/badge/upstream%20license-GPL--3.0-7A5C58?style=flat-square">
</p>

<p align="center">
  <a href="#快速安装">快速安装</a>
  ·
  <a href="#功能概览">功能概览</a>
  ·
  <a href="#构建-apk">构建 APK</a>
  ·
  <a href="#常见问题">常见问题</a>
  ·
  <a href="#第三方与许可证">许可证</a>
</p>

FarmHome 洛洛家 Android 客户端。当前发布模块为 `webapp`，支持手机摄像头、IP/MJPEG、PC ROS、本地 CPU YOLO、远程 NPU/GPU 推理节点、告警截图以及 Go/Hugo 服务同步。

> 应用采用原生 Kotlin UI，可从手机摄像头、局域网 MJPEG 摄像头或 PC ROS 视频桥获取画面，并在端侧 CPU 或远程 NPU/GPU 节点完成目标检测。没有服务器时仍可离线启动手机巡检。

| 🎥 多源视频 | 🧠 灵活推理 | 🚨 告警闭环 |
| --- | --- | --- |
| Camera2、IP/MJPEG、PC ROS，支持直连与 Go 跨网段中转 | 本地 YOLOv5s INT8 TFLite/LiteRT，或远程 CPU/NPU/GPU 推理节点 | 连续帧去抖、本机告警和带检测框的告警截图 |

- 当前版本：`1.0.0`
- `versionCode`：`1`
- 应用包名：`com.farmhome.app`
- 最低系统：Android 7.0（API 24）
- 目标系统：Android 15（API 35）
- 主模块：`webapp`
- 已打包 APK：[`release/FarmHome-1.0.0-debug.apk`](release/FarmHome-1.0.0-debug.apk)

> `release` 中的 APK 使用 Android Debug 签名，可直接侧载安装，但不适合直接上架应用商店。正式发布请使用自己的 release keystore 重新签名。

## 正式服务地址

- Hugo 博客：`https://yuoek.icu/`
- FarmHome Go 服务：`https://farmhome.yuoek.icu`

APK 已内置上述生产地址。运行时仍可在 App 设置中覆盖为局域网地址，用于本地调试。

## 上游仓库与代码来源

本项目的 Android 端使用了 [lp6m/yolov5s_android](https://github.com/lp6m/yolov5s_android) 的代码与模型，并在 FarmHome 场景中进行了修改和扩展：

- 使用上游提供的 `yolov5s_int8_320.tflite` 模型。
- 参考并改造了上游的 Android Camera2 图像采集、LiteRT/TFLite 推理、输入预处理和检测结果解析实现。
- FarmHome 的账号、设备管理、IP/MJPEG、ROS 视频、远程 NPU/GPU 节点、告警截图和界面代码是独立实现或针对本项目修改的内容。
- 本项目不是 `lp6m/yolov5s_android` 的官方客户端，上游项目也不负责 FarmHome 的部署和支持。

上游项目采用 **GPL-3.0**。完整许可证保存在 [`YOLOV5S_LICENSE.md`](YOLOV5S_LICENSE.md)，其他第三方说明见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。重新分发 APK 时，应同时提供对应源代码和许可证，并遵守 GPL-3.0 的源码开放要求。

## 快速安装

使用 ADB 安装：

```sh
adb install -r release/FarmHome-1.0.0-debug.apk
```

也可以在手机文件管理器中打开 APK。若系统阻止安装，请允许当前文件管理器“安装未知应用”。

首次启动后可以：

1. 选择“离线进入本机巡检”，不连接服务器直接使用手机摄像头。
2. App 默认使用 Go 服务 `https://farmhome.yuoek.icu`，可直接登录或注册。
3. App 默认使用 Hugo API `https://yuoek.icu`，无需手工填写。
4. 使用 Go 服务注册或登录账号，以启用在线设备、跨网段代理和账号同步。

服务器地址是 Go 服务根地址，不是摄像头地址。登录页也可以直接添加同网段 IP 摄像头或 PC ROS 视频桥。

## 功能概览

### 视频来源

- 手机 Camera2 前后摄像头。
- 同网段 IP/MJPEG 摄像头，包括 Android IP Camera。
- 跨网段 IP 摄像头，通过 Go `/api/cameras/{id}/raw` 中转。
- PC ROS 视频桥 MJPEG 流，可直接连接，也可通过 Go 中转。
- 支持自动、竖屏、横屏方向，以及 `4:3`、`3:4`、`16:9`、`9:16` 画幅。
- 支持拖动、缩放、旋转、镜像、填充、全屏和前后摄像头切换。

### 推理与告警

- 手机 CPU：随 APK 打包的 YOLOv5s INT8 TFLite 模型。
- 远程 CPU/NPU/GPU：通过推理节点 `/api/inference` 探测，通过 `/api/detect` 提交 JPEG。
- 视频来源与推理引擎独立切换；关闭推理不会停止视频。
- 同网段节点优先直连，跨网段或直连失败时可以使用 Go 中转。
- 连续帧去抖后生成本机告警，并在应用私有目录保存带检测框的截图。
- 手机摄像头、IP 摄像头和 ROS 视频各自保存推理选择。

### 服务同步

- Go 服务：账号注册/登录、设备管理、跨网段视频与推理代理、告警和登录设备。
- Hugo 服务：版本信息、洛洛屋动态和自定义 API 地址。
- 登录会话保存在 Android 应用的 Cookie 存储中；退出登录会清除当前服务的会话。
- 离线模式不要求 Go 服务或账号，但无法使用 Go 中保存的跨网段设备。

## 工程结构

```text
app/
├── app/                         # 旧版参考模块，同时提供共享 Android 资源与 TFLite 模型
├── webapp/                      # 当前发布入口
│   ├── src/main/AndroidManifest.xml
│   ├── src/main/kotlin/         # 当前 Kotlin 页面、相机、网络和推理代码
│   └── src/test/kotlin/         # JVM 单元测试
├── artwork/                     # 巴哥守望员 SVG 源文件
├── release/                        # 已打包、可直接安装的 APK
├── build-android.sh             # Android SDK/aapt2 包装脚本
├── build.gradle                 # Gradle 插件配置
├── settings.gradle              # 声明 :app 与 :webapp
├── gradle.properties
├── THIRD_PARTY_NOTICES.md
└── YOLOV5S_LICENSE.md
```

`webapp` 通过 Gradle `sourceSets` 复用旧模块中的图片、Android 资源和模型。旧模块的 Kotlin 页面仅用于历史参考，后续功能应在 `webapp` 中修改。

## 构建环境

| 依赖 | 版本或说明 |
| --- | --- |
| JDK | 17 |
| Android SDK | API 35 平台与 Build Tools 35 |
| Gradle | 9.8.1 |
| Android Gradle Plugin | 9.4.0 |
| Kotlin Gradle Plugin | 2.3.10 |
| LiteRT | 2.3.0 |
| ZXing Android Embedded | 4.3.0 |

设置 Android SDK：

```sh
export ANDROID_SDK_ROOT=/path/to/android-sdk
# 或
export ANDROID_HOME=/path/to/android-sdk
```

确认环境：

```sh
java -version
gradle --version
```

## 构建 APK

### 已有 Gradle 缓存

```sh
./build-android.sh :webapp:testDebugUnitTest :webapp:assembleDebug
```

`build-android.sh` 默认以 `--offline` 模式运行，适合依赖已缓存或部署环境不能联网的情况。

### 首次构建或允许联网

```sh
FARM_HOME_ONLINE=1 ./build-android.sh :webapp:testDebugUnitTest :webapp:assembleDebug
```

### 同时执行 Lint

```sh
FARM_HOME_ONLINE=1 ./build-android.sh :webapp:testDebugUnitTest :webapp:assembleDebug :webapp:lintDebug
```

原始 Gradle 产物：

```text
webapp/build/outputs/apk/debug/webapp-debug.apk
```

发布目录中的命名产物：

```text
release/FarmHome-1.0.0-debug.apk
release/FarmHome-1.0.0-debug.apk.sha256
```

如需更新 `release`：

```sh
mkdir -p release
cp webapp/build/outputs/apk/debug/webapp-debug.apk \
   release/FarmHome-1.0.0-debug.apk
sha256sum release/FarmHome-1.0.0-debug.apk > \
   release/FarmHome-1.0.0-debug.apk.sha256
```

## Go 与 Hugo 地址配置

### Go 服务

App 默认 Go 服务地址：

```text
https://farmhome.yuoek.icu
```

Go 服务本身仍监听 `8091`，由 HTTPS 反向代理提供公网域名。服务器地址保存在本机偏好中，可改为 `http://192.168.1.101:8091` 进行局域网调试。不要把 IP 摄像头的 `4444` 端口或推理节点的 `8090` 端口填写为 Go 服务地址。

构建时可通过 Gradle 属性覆盖 Go 地址：

```sh
FARM_HOME_ONLINE=1 ./build-android.sh \
  -PfarmHomeApiBaseUrl=https://farmhome.yuoek.icu \
  :webapp:assembleDebug
```

### Hugo 服务

App 的版本和动态接口来自 Hugo：

```text
https://yuoek.icu/api/farmhome/version/
https://yuoek.icu/api/farmhome/news/
```

默认构建地址为：

```text
https://yuoek.icu
```

可以在构建时覆盖：

```sh
FARM_HOME_ONLINE=1 ./build-android.sh \
  -PfarmHomeHugoBaseUrl=https://yuoek.icu/ \
  :webapp:assembleDebug
```

也可以安装后在 App 的“Hugo API 设置”中修改。

### 真机连接本机 Hugo

本地调试时，APK 仍默认使用生产域名；可先把 App 的“Hugo API 设置”改为 `http://127.0.0.1:1313`，或使用 Gradle 属性覆盖构建默认值。

Hugo 运行在开发电脑时，可以通过 ADB 反向端口将手机的 `127.0.0.1:1313` 转发到电脑：

```sh
adb reverse tcp:1313 tcp:1313
```

Hugo 需要在电脑上监听可被反向映射的端口：

```sh
hugo server --bind 0.0.0.0
```

Go 服务同样可以临时反向映射；App 的“服务器设置”需要对应改为 `http://127.0.0.1:8091`，或构建时使用 `-PfarmHomeApiBaseUrl=http://127.0.0.1:8091`。

```sh
adb reverse tcp:8091 tcp:8091
```

## 网络与安全说明

- Android 9 及以上默认限制明文 HTTP；本应用为局域网部署显式允许 HTTP。
- 公网部署建议通过 Caddy、Nginx 或 Cloudflare Tunnel 提供 HTTPS。
- 应用不加载外部 WebView 页面，界面由原生 Kotlin 组件构建。
- 摄像头凭据只由 Go 服务或 Android 私有偏好保存，不应写入仓库。
- 建议在 Go 部署时设置独立的 `CAMERA_PASSWORD`，不要使用公开的默认密码。
- IP 摄像头、ROS 桥和推理节点只需要开放给手机或 Go 服务所在网段，不建议直接暴露到公网。
- 告警截图保存在应用私有目录；清除应用数据会删除本机告警、偏好和会话。

## Android 权限

| 权限 | 用途 |
| --- | --- |
| `CAMERA` | 手机 Camera2 前后摄像头和二维码扫描 |
| `INTERNET` | Go、Hugo、摄像头和推理节点通信 |
| `ACCESS_NETWORK_STATE` | 判断当前网络并执行局域网探测 |
| `POST_NOTIFICATIONS` | Android 13 及以上的告警通知 |
| `WRITE_EXTERNAL_STORAGE` | 仅 Android 9 及以下导出日志或截图时使用 |

拒绝相机权限后，仍可使用 IP 摄像头、PC ROS 和离线服务配置；手机摄像头功能会提示重新授权。

## 测试与验证

运行当前模块单元测试：

```sh
./build-android.sh :webapp:testDebugUnitTest
```

执行完整构建和 Lint：

```sh
FARM_HOME_ONLINE=1 ./build-android.sh \
  :webapp:testDebugUnitTest \
  :webapp:assembleDebug \
  :webapp:lintDebug
```

检查 APK 签名：

```sh
"$ANDROID_SDK_ROOT/build-tools/35.0.0/apksigner" verify --verbose \
  release/FarmHome-1.0.0-debug.apk
```

检查 APK 哈希：

```sh
sha256sum -c release/FarmHome-1.0.0-debug.apk.sha256
```

## 常见问题

### 构建提示找不到 aapt2

确认 `ANDROID_SDK_ROOT` 或 `ANDROID_HOME` 指向包含 `build-tools` 的 Android SDK。脚本会自动选择已有 Build Tools 中的 `aapt2`，也可以通过 `FARM_GUARD_AAPT2=/path/to/aapt2` 手动指定。

### 离线构建提示依赖缺失

首次构建需要联网下载 Gradle 依赖：

```sh
FARM_HOME_ONLINE=1 ./build-android.sh :webapp:assembleDebug
```

成功构建一次后，再次执行普通命令即可使用本地缓存。

### App 能离线打开，但登录失败

检查：

1. Go 服务是否监听 `8091`。
2. 手机是否能访问填写的服务器 IP。
3. 是否误填了摄像头或推理节点端口。
4. 服务器使用 HTTPS 时，手机是否能信任对应证书。

### IP 摄像头无法显示

- 同网段摄像头会优先由手机直连，目标是 `4444/info.json` 和 `4444/video/mjpeg`。
- 跨网段摄像头需要 Go 服务能够访问摄像头。
- 自签名 HTTPS 摄像头可能需要 Go 中转或导入受信任证书。
- MJPEG 输出不会自动执行 YOLO；需要检测时应接入推理节点。

### ROS 视频或 NPU/GPU 节点不可见

- ROS 视频桥默认检测 `8095/api/ros/topics`。
- 推理节点默认检测 `8090` 和 `8080` 的 `/api/inference` 或 `/api/status`。
- 扫描只覆盖当前私有 IPv4 网段，最多 254 个地址。
- 跨网段节点需要在 Go 服务中登记。

### 版本或洛洛屋动态不更新

- 检查 `HUGO_API_BASE_URL` 是否可从手机访问。
- 真机调试使用 `adb reverse tcp:1313 tcp:1313`。
- 检查 Hugo 是否提供 `/api/farmhome/version/` 和 `/api/farmhome/news/`。
- 部署域名后可以直接在 App 中修改，不必重新构建。

## Release 签名

当前仓库只附带 Debug 签名 APK。正式发布时需要自行创建并妥善备份 keystore：

```sh
keytool -genkeypair -v \
  -keystore farmhome-release.jks \
  -alias farmhome \
  -keyalg RSA -keysize 4096 -validity 10000
```

不要把 `.jks`、`.keystore` 或密码提交到 Git。配置 release signing 后运行：

```sh
FARM_HOME_ONLINE=1 ./build-android.sh :webapp:assembleRelease
```

升级安装时必须继续使用同一签名；更换签名通常需要先卸载旧版本，并会清除应用私有数据。

## 第三方与许可证

- 上游仓库：[lp6m/yolov5s_android](https://github.com/lp6m/yolov5s_android)。
- YOLOv5s INT8 模型和 Android Camera2/LiteRT 集成代码基于该上游项目修改。
- 完整 GPL-3.0 文本见 [`YOLOV5S_LICENSE.md`](YOLOV5S_LICENSE.md)。
- 其他第三方组件说明见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。
- 对外分发 APK 时，应提供本仓库对应源代码和许可证，并完成相应的 GPL 合规审查。

本仓库是新初始化的独立 Android Git 仓库，不依赖同一工作区中的 Go 或 Hugo 源码。摄像头记录、登录会话、构建缓存和测试截图不会提交到 Git。

---

<div align="center">
  <img src="artwork/readme-capability-chart.svg" width="100%" alt="FarmHome 1.0 能力覆盖面折线图：视频接入 4、推理路径 2、服务协同 2、告警闭环 3">
</div>

<p align="center">
  <sub>FarmHomeApp 1.0 · 按 README 已列出的能力项统计 · 让守护发生在画面出现的那一刻</sub>
</p>
