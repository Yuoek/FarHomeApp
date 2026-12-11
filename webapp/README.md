# FarmHome Web UI App

`webapp` is the FarmHome 2.0 Android application. Its page and component layer
is rebuilt from the Go console's phone pages instead of extending the previous
Android screen.

- Entry and account pages follow the Go login flow.
- Overview, monitor and login-device pages use the same navigation and content
  hierarchy as the Go mobile console.
- Camera2, IP/MJPEG, PC ROS, on-device CPU YOLO, NPU/GPU nodes, LAN discovery,
  Go proxy APIs, sensors, alerts, version/news and device sessions reuse the
  implementation classes migrated from the previous app. The module remains
  independently buildable and has no dependency on `:app` or its classes.
- Wide screens keep the same phone component tree and use the full host width;
  they do not switch to the previous tablet page tree.

Video and inference integration:

- Video sources are owned by `webapp` and do not call the legacy `app` module.
  Saved LAN cameras restore in direct-only mode; camera selection no longer falls
  back to Camera2 just because Go is disabled.
- Phone front/back lens selection, IP/MJPEG, YOLO detector and PC ROS sources share
  the original Android Camera2, MJPEG and ROS playback pipeline.
- The local camera and IP camera remain independently selectable. Switching first
  releases the old controller, then starts the target source, so either direction can
  be repeated without restarting the page. The last selected source is persisted.
- If the phone Android IP Camera service is running, it already owns the camera
  hardware. `webapp` detects the local service and consumes its LAN/loopback MJPEG
  feed automatically, so local-camera selection does not compete for Camera2. The
  source is fully released when leaving the monitor page and re-probed on return.
- Preview orientation and 4:3, 3:4, 16:9 or 9:16 sizing persist across launches.
  Tapping the video or the explicit fullscreen action opens the enlarged view; the
  main source pauses first and is restored after closing. The separate
  `- / + / 100%` zoom row is removed while pinch and drag interaction remain available.
- CPU runs the bundled TFLite model. NPU/GPU nodes can be scanned, probed, configured
  independently, and selected per video source. Direct LAN inference is preferred,
  with authenticated Go relay as the fallback.
- ROS topic changes wait until the bridge reports the new subscription before the
  preview reconnects. Spinner restoration is de-duplicated so it cannot restart the
  same video source and tear down the active CPU inference controller.
- Inference alerts save annotated local snapshots and list them with the other
  warnings on the overview page. Screenshot dialogs use 92% of the screen width and
  a 16:9 image viewport instead of a fullscreen page. The CPU YOLO model is created
  once per active video generation and reused across frames.


Build and verify:

```sh
./build-android.sh :webapp:testDebugUnitTest :webapp:assembleDebug :webapp:lintDebug
```

The APK is written to:

```text
webapp/build/outputs/apk/debug/webapp-debug.apk
```

## 本地 Hugo 调试

Start the separate Hugo repository on its default port, then expose it to a
connected device or emulator:

```sh
adb reverse tcp:1313 tcp:1313
```

The App defaults to:

```text
http://127.0.0.1:1313/api/farmhome/version/
http://127.0.0.1:1313/api/farmhome/news/
```

Debug builds also accept two launch extras for repeatable UI screenshots:

```sh
adb shell am start -W --ez debug_open_settings true -n com.farmhome.app/.MainActivity
adb shell am start -W --ez debug_open_version true -n com.farmhome.app/.MainActivity
```
