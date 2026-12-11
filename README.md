# FarmHome Android

农家禽监控的原生 Kotlin Android 客户端。支持手机本机摄像头、IP/MJPEG 与 PC ROS
视频源；Go 服务同时负责账号认证、摄像头管理、跨网段视频代理和推理帧中转。本工程
不包含 Go 源码，Android Kotlin 源码独立位于 `app/`，Gradle 通过
`project(":app").projectDir` 引用该目录。

## 2.0 重构模块

新版 App 不再在旧页面类上继续叠加样式，而是使用独立模块 `webapp`：

- `webapp` 是新的应用入口，页面树按 Go 网站手机端重建，包括入口、登录/注册、实时总览、监控画面和登录设备。
- 新模块复制并复用了旧 App 中已经验证的相机、IP/ROS 视频、YOLO CPU/NPU/GPU、Go API、Hugo 版本/动态、局域网扫描和告警实现。
- `app` 保留为上一版源码与功能参考，不参与新版页面迭代。
- 宽屏设备不会切换成另一套桌面 UI，而是居中显示同一个手机组件树，最大宽度为 `560dp`。

新版构建：

```sh
./build-android.sh :webapp:testDebugUnitTest :webapp:assembleDebug
```

APK：

```text
webapp/build/outputs/apk/debug/webapp-debug.apk
```

## 旧版架构

- `MainActivity`：登录、手机/IP 视频源、总览、监控、检测参数、告警和登录设备管理界面。
- `ApiClient`：调用 Go 服务 JSON 接口，持久化登录 Cookie，处理会话失效。
- `DirectCameraNetworking`：判断手机与摄像头是否位于同一 IPv4 网段，同网段直接访问摄像头 MJPEG；Go 只用于跨网段。
- `LivePreviewView`：手机 Camera2 与 IP/MJPEG 的 JPEG 帧进入统一解码、Canvas 绘制与交互逻辑，支持可选画幅、手动横竖屏、放大、拖动、旋转、镜像、填充和全屏。
- `DisplaySettings` / `PreviewGeometry` / `CameraPreviewSizing`：持久化画幅与屏幕方向，让预览框保持 4:3、3:4、16:9 或 9:16，并统一计算传感器旋转后的画面尺寸。
- `JpegCameraController`：按用户选择的 `后置 / 前置` 镜头，把手机 Camera2 输出为连续 JPEG 帧；画面渲染和可选 LiteRT 推理消费同一种帧，关闭推理时只停止推理消费者。
- `LocalStreamInferenceController`：从视频流 JPEG 帧异步取帧，在手机 CPU 上运行 YOLO，不阻塞视频播放。
- `OnDeviceYoloDetector` / `YoloPostProcessor`：加载随 APK 打包的 YOLOv5s INT8 模型，完成 letterbox、输入量化、检测解码和 NMS。
- `InferenceInputGeometry`：把方形网络输入中的检测坐标还原到原始横屏/竖屏摄像头帧，避免拉伸导致的框偏移。

首次启动可直接选择“离线进入本机巡检”，在不连接 Go 服务器的情况下查看手机摄像头。需要账号同步和登录设备管理时，再从登录页或应用内顶部“服务”填写 Go 服务根地址，例如 `http://192.168.1.101:8091`。该地址不是摄像头自身的地址。

登录页支持注册新账号。注册请求发送到 Go 服务的 `/api/auth/register`，成功后自动创建登录会话；离线巡检不需要账号。

巴哥犬 Logo、登录主插画和花园背景采用项目内的扁平卡通矢量设计，突出额头褶皱、深色面罩、小口鼻、青绿色领巾和叶片守望标记，使用柔和奶油绿、杏色和粉色。原始 SVG 位于 `artwork/`，Android 背景同时带有原生矢量叶片摆动动画。登录页“调整插画透明度”或应用顶部“外观”可在 20%–100% 之间调整插画透明度，设置会保存在当前设备。

Android 端保留“手机摄像头 / IP 摄像头”双来源。IP 来源可刷新、添加和移除 MJPEG 或 YOLO/ROS 设备；手机来源不依赖 Go 服务，通知点击也会通过 `OPEN_DEVICE_CAMERA` 直接回到本机画面。

视频来源卡片提供“自动 / 竖屏 / 横屏”与“4:3 / 3:4 / 16:9 / 9:16”两组持久化选项，默认 4:3 和自动方向。手动选择方向会锁定 Activity 方向，选择自动后恢复 `fullSensor`；预览框始终按当前屏幕可用空间等比缩放并居中。传感器角度和设备显示角度共同决定每帧旋转，配置变化时只更新布局，不重建第二套渲染矩阵。

视频与推理默认分离，启动时不执行 YOLO。每路视频来源分别保存 CPU、NPU 或 GPU 选择：

- “CPU”通过 `LocalStreamInferenceController` 在手机端运行 `assets/yolov5s_int8_320.tflite`。
- “NPU / GPU”是否可选只看对应推理节点是否在线，与视频话题状态无关。
- Go 后端还可登记独立 CPU 节点；Android 的 CPU 仍固定使用内置 TFLite，因此不依赖网络。
- 选择 NPU/GPU 时，App 把当前视频流取到的 JPEG 帧发送到 `/api/detect`；推理节点不会读取或接管摄像头视频源。
- App 会扫描同网段主机的 `8090` 和 `8080` 端口，读取 `/api/inference` 中的
  `engine`、`backend` 和 `available`，并把发现的 NPU/GPU 节点保存在本机。
- 纯局域网模式直接调用节点 `/api/detect`，不要求 Go 服务、登录或节点地址手动配置；
  Go 服务中的节点只作为跨网段或本机探测失败时的后备。
- 同网段 IP 摄像头和 PC ROS 视频桥直接连接到手机，不经过 Go；登录页可进入
  “同网段 IP / ROS”，设备地址保存在本机。
- Go 不可用或未配置时，已保存的同网段摄像头仍可播放并运行 CPU YOLO。跨网段设备才要求 Go。
- 局域网扫描会探测网段内 IP 摄像头的 `4444/info.json` 和 PC ROS 视频桥的
  `8095/api/ros/topics`，自动保存发现的设备；ROS 话题切换也直接调用 PC 的
  `/api/ros/topic`。
- 纯局域网模式会记住并按直连模式启动；“监控”打开全屏实时画面，“设备”只显示本机直连设备，不发起任何 Go 请求。
- 在线模式复用同一套总览、全屏监控和设备对话框，只将设备/会话数据来源切换为 Go，避免在线与离线出现不同的页面路径。
- 手机/IP、前后摄和 CPU/不推理切换原位更新当前预览，不重建 Activity 页面。
- 关闭推理时视频继续播放，但不会显示检测框或产生新的检测告警。
- 推理和预览使用同一个解码位图坐标；横竖屏切换后，旧方向的迟到推理结果会被丢弃。
- ROS 视频会先确认 PC 视频桥已切换到目标话题，再打开原始画面；若其他客户端抢占同一 ROS 订阅，迟到的旧话题状态和画面会被丢弃并自动恢复。
- 同一 ROS Image 话题允许多个发布者，但视频桥会把它标记为歧义并禁止选择，避免不同摄像头的帧交错。IP 摄像头转发默认发布到 `/farm_camera/image_raw`，USB 摄像头继续使用 `/image_raw`。
- 未手动选择 ROS 话题时，添加流程会自动绑定一个单发布者 Image 话题，并优先使用 `/farm_camera/image_raw`。
- YOLO 输入使用保持比例、灰度填充的 letterbox，而不是把宽屏画面直接拉伸成正方形；检测框再按填充偏移映射回原图。

连续帧去抖触发告警后，带检测框截图保存在应用私有目录，并可在同一页面的本机告警日志中查看。

ROS 视频和推理使用两条独立链路：

- PC 的视频桥订阅 `sensor_msgs/Image`，只输出原始 JPEG MJPEG，不加载模型。
- App 直接读取 PC 视频桥的 `/raw`，并直接调用 `/api/ros/topics`、
  `/api/ros/topic` 和 `/api/status`；无需 Go、登录或公网中转。
- App 的 CPU 推理直接消费该 JPEG；同网段 NPU/GPU 直连提交，
  跨网段或探测失败时再通过 Go 提交给独立节点。
- 昇腾 `rosYolo` 默认以 `INFERENCE_ONLY=1` 启动，只接收 App 提交的 JPEG；
  不再打开摄像头流，`/api/camera/source` 返回 `410`。
- 关闭推理时 ROS 视频继续播放；切换推理引擎不会切换或重启 ROS 视频话题。

手机 Camera2 通过 `ImageReader` 输出 JPEG，帧进入统一的解码和 Canvas 管线；缩放、拖动、旋转、镜像、填充和检测框使用同一矩阵。暂停和全屏会先关闭当前 Camera2 会话，再打开新会话，避免相机设备被双重占用。

当前打包的是 `lp6m/yolov5s_android` 中的 COCO YOLOv5s INT8 权重，因此“人员”对应 COCO `person`，“家禽”对应 COCO 的 `bird` 类。若要让鸡、鸭、鹅等分类更准确，可在训练项目自有的农家禽数据集后，用相同输出布局重新导出 320×320 TFLite 模型并替换该 asset。上游模型仓库采用 GPL-3.0；对外分发 APK 前应完成相应的许可证合规审查。

## 构建

需要 JDK 17、Android SDK（API 35 和对应 build-tools）以及 Gradle 9.8.1。应用最低支持 Android 7.0（API 24），端侧运行时使用 `com.google.ai.edge.litert:litert:2.3.0`。

```sh
./build-android.sh testDebugUnitTest assembleDebug lintDebug
```

离线构建要求 Gradle 缓存已经包含 AGP 9.4.0、Kotlin 2.3.10、ZXing Android Embedded 4.3.0、LiteRT 2.3.0 及其传递依赖。首次构建可允许 Gradle 下载依赖：

```sh
FARM_HOME_ONLINE=1 ./build-android.sh testDebugUnitTest assembleDebug lintDebug
```

产物：

```text
app/build/outputs/apk/debug/app-debug.apk
```
