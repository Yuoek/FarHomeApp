# FarmHome Android v1.0.0

该目录保存可直接侧载安装的 APK 与校验文件。仓库中的源代码对应此版本，标签为 `v1.0.0`。

## 默认服务地址

- Hugo：`https://yuoek.icu/`
- Go：`https://farmhome.yuoek.icu`

## 文件

- `FarmHome-1.0.0-debug.apk`：Android Debug 签名 APK。
- `FarmHome-1.0.0-debug.apk.sha256`：SHA-256 校验文件。
- `FarmHome-1.0.0-debug.apk.verify.txt`：`apksigner` 签名验证输出。
- `FarmHome-1.0.0-release-unsigned.apk`：完整 Release 构建，正式签名前不可直接安装。
- `FarmHome-1.0.0-release-unsigned.apk.sha256`：Release 构建的 SHA-256 校验文件。

## 安装

```sh
adb install -r release/FarmHome-1.0.0-debug.apk
```

## 校验

```sh
sha256sum -c release/FarmHome-1.0.0-debug.apk.sha256
sha256sum -c release/FarmHome-1.0.0-release-unsigned.apk.sha256
```

## 代码与许可证

本项目使用并修改了 [lp6m/yolov5s_android](https://github.com/lp6m/yolov5s_android)
中的 YOLOv5s INT8 模型以及 Camera2/LiteRT 相关实现。详细来源说明见仓库根目录
`README.md` 和 `THIRD_PARTY_NOTICES.md`，GPL-3.0 文本见 `YOLOV5S_LICENSE.md`。

分发 APK 时请同时提供对应源代码和许可证。此 APK 使用 Debug 签名，正式应用商店发布前需要使用独立的 release keystore 重新签名。
