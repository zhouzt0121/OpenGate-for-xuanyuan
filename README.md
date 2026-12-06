# OpenGate 0.9.36 · 小米 15 Ultra（`xuanyuan`）适配版

基于 OpenGate v0.9.36 上游源码移植，并依据小米 15 Ultra 相机硬件反编译资料完成镜头映射、帧率与分辨率开放、变焦体系重构、界面重排和前置预览卡死修复。

上游原始说明保留在 [README-upstream.md](README-upstream.md)。

## 构建产物

| 项 | 值 |
| --- | --- |
| 安装包 | `OpenGate-0.9.36-xuanyuan.apk`（本包根目录） |
| 包名 | `cn.opengatelab.camera` |
| 入口 | `cn.opengatelab.camera/.MainActivity` |
| versionName / versionCode | `0.9.36` / `65` |
| minSdk / targetSdk | `34` / `35` |
| 大小 | `220,099` 字节 |
| SHA-256 | `D2C1824885E6CED15FC1E53AE1A0657028764EE3B7CA5616D91816FB65D68D80` |
| 签名证书 | `CN=OpenGate Adaptation, O=OpenGateLab, C=CN` |

```
adb install -r OpenGate-0.9.36-xuanyuan.apk
```

## 机型镜头对照

| 角色 | 物理相机 ID | 模组 |
| --- | --- | --- |
| 超广角 `ULTRA` | `xuanyuan_sunny_s5kjn5_ultra_i` | S5KJN5 |
| 主摄 `MAIN` | `xuanyuan_semco_LYT900_wide` | LYT-900 |
| 长焦 `TELE` | `xuanyuan_ofilm_imx858_tele3x` | IMX858 3× |
| 潜望长焦 `PERI` | `xuanyuan_semco_s5khp9_tele5x` | S5KHP9 5× |
| 前置 | 逻辑相机 `"1"`（`xuanyuan_sunny_ov32b40_front_i`） | OV32B40 |

逻辑后摄为 `"0"`。单镜头录制用 `OutputConfiguration.setPhysicalCameraId` 拉取指定物理流；后置四摄用逻辑相机 + `CONTROL_ZOOM_RATIO`。

## 功能与改动

### 帧率
- 24 / 30 / 60 fps：全部镜头（含前置），普通会话 + `CONTROL_AE_TARGET_FPS_RANGE=(fps, fps)`。
- 120 fps：主摄 / 长焦 / 前置，走 `HighSpeedRecorder`；前置仅 720P 且强制 SDR。

### 色彩
- SDR / 杜比视界 / HLG 三档；`HdrRouter` 负责 camera2 输出到编码器之间的色彩路由。
- 非 SDR、60 fps、或单镜诊断场景自动进入 solo 录制路径（`DualRecorder`）。

### 分辨率
- `4K 4096x3072` / `2.8K 2880x2160` / `1.9K 1920x1440` / `1.2K 1280x960`，统一 4:3 Open Gate。
- 已去除上游重复档位，档位列表按设备实际可用的 `StreamConfigurationMap` 生成。

### 变焦
- 后置四摄：`CONTROL_ZOOM_RATIO` 连续变焦，上限 17.2×（HAL 声明 `[0.6, 10.0]`，实测接受 17.2×）。
- 单镜头流（固定物理镜头）：改为 `SCALER_CROP_REGION`，上限 4×。
- 前置：始终 crop 变焦，范围 1×–4×。
- 缩放轮刻度：8.6× 为主刻度并抑制 9×/10× 小刻度；潜望交接标记 4.6×；数值格式为 `3×` 而非 `3.0×`。
- 胶囊快捷键：后置四摄 `0.6、1、2、3、4.6、8.6、17.2`；单镜头与前置 `1、2、4`。
- 静止时显示胶囊、拖动时出现齿轮，点击胶囊直接跳变到目标倍率。

### 曝光 / 对焦 / 白平衡
- 手动 ISO、快门（纳秒）、EV、对焦距离。
- 手动白平衡（色温 K）+ 白平衡锁定。
- 点测光 / 中央测光，测光点可在预览上放置。
- 对焦模式按 `CONTROL_AF_AVAILABLE_MODES` 选择，兼容只上报 `OFF` 的前置模组。

### 界面
- 参数行加长菜单（ISO / S / WB / AF / EV / 测光），改善长列表可读性。
- 后置左下角保留「副屏」按钮；前置左下角新增「相册」按钮（`res/drawable/ic_glass_photo_library.xml`），点击唤起系统相册。
- 超广角标签修正，变焦范围标签与实际镜头一致。
- 状态持久化在 `SharedPreferences`（含 `width`、`height`、`fps`、`dynamic`、`zoom`、`rearZoom`、`frontEisBlocked` 等）。

### 稳定性修复
- **前置卡死根因**：前置 HAL 拒绝携带 `CONTROL_VIDEO_STABILIZATION_MODE=ON` 的重复请求，日志表现为
  `error_code 00000002 (ERROR_REQUEST)`、`Stream 1: Can't dequeue next output buffer`、`Frames produced: 0`。
- **处理**：`checkFrames()` 检测到前置长时间无帧时自动关闭防抖、持久化 `frontEisBlocked` 并重建会话，之后前置直接以关闭防抖的配置启动；后置防抖不受影响。
- 单摄会话加固：`safeRebuild` 看门狗 + 帧检测重试，避免会话僵死。

## 已知限制
- 前置模组不支持 EIS（硬件层拒绝），首次使用前置会有一瞬间自动关闭防抖（约 2.5 s），之后持久生效。
- 前置 120 fps 仅 720P、强制 SDR。
- 后置 `CONTROL_ZOOM_RATIO_RANGE` 仍上报 `[0.6, 10.0]`，10× 以上属于超范围使用，依赖 HAL 接受。
- 24 fps 在部分镜头组合下需要使用非等值的 AE 区间。

## 构建（无需 Gradle）

```
set OG_JAVA=<JDK 17 目录>
set OG_BUILD_TOOLS=<android-sdk>\build-tools\35.0.0
set OG_ANDROID_JAR=<android-sdk>\platforms\android-35\android.jar
python build.py
```

- 依赖：JDK 17、API 35 `android.jar`、build-tools 35.0.0（`aapt2` / `d8` / `zipalign` / `apksigner`）。
- `build.py` 默认从 `<workspace>/work/opengate-tools/` 读取工具链，并在其中查找签名密钥 `opengatelab-debug.jks`；密钥不在本包内，缺失时脚本会直接拒绝构建，以免更换应用身份。
- `experiments/` 为上游探针工程（约 26 MB，含 ONNX 模型与 OpenCV so），仅在 `python build.py --experiments` 时参与构建，常规出包不包含。

## 目录结构

```
OpenGate-0.9.36-xuanyuan/
├── AndroidManifest.xml        应用清单（权限、Activity、副屏策略）
├── build.py                   免 Gradle 构建脚本
├── dependencies.json          依赖与工具链说明
├── icon-sources.json          图标来源
├── res/                       资源（含新增 ic_glass_photo_library.xml）
├── src/cn/opengatelab/camera/ 应用源码（49 个 .java）
├── experiments/               上游探针工程（默认不参与构建）
├── tests/                     静态检查脚本（phone.py、test_host.py）
└── licenses/
```

核心文件：`MainActivity.java`（会话、控件、UI 绘制）、`DualRecorder.java` / `HighSpeedRecorder.java`（录制）、`HdrRouter.java`（色彩路由）、`ZoomWheel.java`（变焦轮与胶囊）、`LensSet.java`（镜头识别）、`DiagnosticReceiver.java`（诊断广播入口）。

## 适配验证环境

- 设备：小米 15 Ultra（序列号 `4e822c7b`），1440×3200，density 640，Android 15（API 35）。
- 运行日志目录：`/sdcard/Android/data/cn.opengatelab.camera/files/`
  - `lifecycle.txt`：会话、变焦、防抖回退等事件轨迹
  - `state.json`：实时 UI/控件状态与布局几何
  - `last-recording-report.json`：最近一次录制报告
- 诊断广播（需 `android.permission.DUMP`）：
  ```
  adb shell am broadcast -n cn.opengatelab.camera/.DiagnosticReceiver --es refreshState 1
  ```
  接收端按 extra 键名分派（如 `refreshState`、`audit`、`colorSnapshot`、`reportFailure`、`standby`、`rearMirror`），布尔量可用 `--ez <key> true`。

## 许可

沿用上游 OpenGate 许可，见 `licenses/` 与 [README-upstream.md](README-upstream.md)。
