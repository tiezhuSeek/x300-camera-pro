# 多机型与新版本适配指南（AI 一键适配）

从 **v2.6.0** 起，模块不再锁定 `PD2509` 机型或 8 个 DEX CRC。内部代码拆为两层：

- **Tier A（免适配直通层）**：动态读取 `FeatureConfig.instance`，零混淆依赖，理论上可直接通用于多数 vivo / iQOO（OriginOS）相机：
  - `ModelNameFix`（自定义水印机型文字）
  - `ProFix`（专业录像 V4 UI、白平衡、Log LUT 兜底、人文街拍 3.5 Pro）
  - `FilterFix`（拍照 / 专业 / 人文旗舰与经典滤镜 + 标题去重）
  - `StyleFix`（S60 拍立得四色 & 人像风格 + 标题去重）
  - `WatermarkFix`（本机自带 V7 水印模板解锁）
- **Tier B（版本符号层）**：仅集中在 [`contrib/ObfuscatedProfile.java`](contrib/ObfuscatedProfile.java) 中，从 **v2.7.0** 起按 `previewLut` / `videoSwitch` / `recorder` / `snapshotGate` 4 个独立能力子组校验与分级降级（结果写入 `HEALTH tierB=X/4` 日志）。若某子组不匹配，其余子组与全部 Tier A 能力仍安全工作，不会闪退。

---

## 一、提取你的手机相机 APK 并反编译

在电脑连接手机并开启 USB 调试后执行：

```powershell
# 1. 找到相机安装包路径
adb shell pm path com.android.camera

# 2. 拉取 APK（路径以第 1 步输出为准，例如 /system/app/VivoCamera/VivoCamera.apk）
adb pull /system/app/VivoCamera/VivoCamera.apk .\VivoCamera.apk

# 3. 仅反编译代码（速度更快）
jadx -j 6 --no-res -d .\camera_src .\VivoCamera.apk
```

---

## 二、`ObfuscatedProfile.java` 6 组非混淆锚点对照表

R8/ProGuard 会改短类名和方法名，但不会改日志字符串、公开接口名和 SDK 方法名。下表列出 `contrib/ObfuscatedProfile.java` 全部 6 组常量与对应的稳定搜索锚点：

| 组 | `ObfuscatedProfile.java` 常量 | 稳定搜索锚点 | VivoCamera 16.3.2.62 值 |
| :--- | :--- | :--- | :--- |
| 1. 预览 LUT 查表工厂 | `FILTER_INFO_CLASS` / `FILTER_INFO_FACTORY` / `FILTER_INFO_FACTORY_METHOD` | `"ColorFilterTypeInfo"`、`"FilterTypeInfoBuilder"` | `w7.a` / `w7.c` / `a` |
| 2. 预览渲染请求构建器 | `PREVIEW_BUILDER_CLASS` / `PREVIEW_BUILDER_CORE_FIELD` / `PREVIEW_BUILDER_METHODS` / `PREVIEW_CORE_*` / `PREVIEW_STATE_*` | `"PreviewRenderBuilder"`（方法签名 `(RenderRequestBuilder, RenderRequestType)`） | `o7.v` / `b` / `{"h","g","i"}` / `m0`,`i0` / `n`,`j4`,`h4` |
| 3. 录像预览开关字与基类 | `VIDEO_MODULE_CLASS` / `VIDEO_MODULE_STYLE_METHODS` / `VIDEO_MODULE_SWITCH_METHODS` / `VIDEO_BASE_CLASS` / `VIDEO_BASE_STYLE_METHODS` | `"mUiSwitchState : "`（检查调用 `isSupportVideoMultiStyle()` 与 `isSupportMultiStyleMergeFilm()` 的方法） | `xa.l` / `{"t"}` / `{"J4","B4"}` / `x9.w` / `{"K0"}` |
| 4. MediaRecorder 编码尺寸配置 | `RECORDER_CONFIG_CLASS` / `RECORDER_CONFIG_METHOD` | 调用 `VMediaEncoderParam.isArriFilmWatermarkOn()` 且参数为 `(VMediaEncoderParam, boolean)` 的方法 | `z8.f0` / `e` |
| 5. 录像抓拍与停止录像门控 | `SNAPSHOT_STATE_CLASS` / `SNAPSHOT_STATE_METHOD` / `RECORDING_SNAPSHOT_CLASS` / `RECORDING_SNAPSHOT_METHOD` / `RECORDING_STOP_CLASS` / `RECORDING_STOP_METHOD` | `"SnapShotPhotoSavingRequest"` 与 `StateRecordingStopping_VideoBase.java` 中调用 `isFilmWatermarkOn()` 的方法 | `y9.b0`.`w` / `y9.r0`.`u` / `y9.k0`.`F` |
| 6. 模块事件与抓拍存储包 | `EVENT_TYPE_METHOD` / `EVENT_ARG_METHOD` / `BUNDLE_CLASS` / `BUNDLE_*` | `IAddition.handleModuleEvent` 参数类型（返回 `EventTypeBase` 和 `Object` 的方法）；`SnapShotPhotoStorageBundle` 及其父类 `PhotoStorageBundle` / `BasicStorageBundle` | `g`、`a` / `j1`,`d1`,`r`,`g`,`g1`,`A1`,`K`,`O0`,`b` |

---

## 三、复制给 AI 的一键适配 Prompt

把下面这段提示词直接发给 Claude Code / Antigravity / Cursor / Codex，并将路径替换为你的实际目录：

```text
请帮我把当前仓库 D:\AI\jiebao\x300-camera-pro-repo 的 Tier B 符号表适配到我刚刚反编译的新相机源码目录 .\camera_src。

要求：
1. 只修改 contrib/ObfuscatedProfile.java 中的符号常量，不要改动任何其他功能逻辑。
2. 严格按 ADAPTATION.md 中的 6 组非混淆锚点在 .\camera_src 中检索并核对参数类型与返回值类型：
   - 锚点 1: "ColorFilterTypeInfo" / "FilterTypeInfoBuilder" -> FILTER_INFO_CLASS, FILTER_INFO_FACTORY, FILTER_INFO_FACTORY_METHOD
   - 锚点 2: "PreviewRenderBuilder" -> PREVIEW_BUILDER_CLASS, PREVIEW_BUILDER_CORE_FIELD, PREVIEW_BUILDER_METHODS, PREVIEW_CORE_SETTINGS_METHOD, PREVIEW_CORE_STATE_METHOD, PREVIEW_STATE_TABLE_FIELD, PREVIEW_STATE_SET_TABLE, PREVIEW_STATE_SET_LEVEL
   - 锚点 3: "mUiSwitchState : " -> VIDEO_MODULE_CLASS, VIDEO_MODULE_STYLE_METHODS, VIDEO_MODULE_SWITCH_METHODS, VIDEO_BASE_CLASS, VIDEO_BASE_STYLE_METHODS
   - 锚点 4: 调用 VMediaEncoderParam.isArriFilmWatermarkOn() 且参数为 (VMediaEncoderParam, boolean) -> RECORDER_CONFIG_CLASS, RECORDER_CONFIG_METHOD
   - 锚点 5: "SnapShotPhotoSavingRequest" 与 StateRecordingStopping_VideoBase.java 中调用 isFilmWatermarkOn() 的方法 -> SNAPSHOT_STATE_*, RECORDING_SNAPSHOT_*, RECORDING_STOP_*
   - 锚点 6: IAddition.handleModuleEvent 参数与 SnapShotPhotoStorageBundle / PhotoStorageBundle / BasicStorageBundle -> EVENT_*, BUNDLE_*
3. 同时检查 .\camera_src 的 assets/movielut/ 和 assets/newfilter/ 中是否存在 VideoStyleFix.java 引用的 PNG，以及 FeatureConfig 是否仍有 isSupportVideoMultiStyle / isSupportMultiStyleMergeFilm / isSupportFilmWatermark / isMovieLutNotSupportDolby。
4. 完成后运行 build.py 编译验证（若未配置签名密钥则仅执行 javac 编译校验），并输出每组找到的符号及源码行号依据。
```

---

## 四、自行编译与安装

```powershell
$env:X300_ANDROID_SDK = "你的Android_SDK路径"
$env:X300_SIGN_DIR    = "包含vcam_key.pk8和vcam_cert.der的目录"
py -3 build.py
```

输出位于 `dist/X300-Pro-2.7.0.apk`（编译期自动运行 252 项单元测试；如同时设置 `$env:X300_CAMERA_APK`，还会自动校验全部 32 款水印与录像 LUT 资源）。安装后在 LSPosed 启用并勾选 **相机 (`com.android.camera`)**，重开相机即可（首次安装未手动保存过配置时，模块默认启用 `推荐配置`）。
