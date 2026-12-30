# X300 相机增强 · v2.7.0

适用于 **vivo / OriginOS 相机**（已在 **vivo X300 `PD2509` / 原厂相机 `16.3.2.62`** 上实拍与单元测试双验证）的 LSPosed 相机增强模块。在不修改 `/system`、`/vendor`、`/odm` 分区且不伪装机型的前提下，提供全 4K App GL 录像滤镜管线、三机型滤镜/人像风格、全量 32 款本机 V7 水印与专业录像 V4。

- 包名：`io.github.z905888415_beep.x300camerapro`
- 版本：`2.7.0` (`versionCode=270`)
- 作用域：`com.android.camera`
- 多机型适配指南：[`ADAPTATION.md`](ADAPTATION.md)
- 界面设计规范：[`DESIGN.md`](DESIGN.md)（基于 [`21ar/open-ui`](https://github.com/21ar/open-ui) Liquid Glass）

> 注意：仓库不包含任何签名私钥/证书、反编译原厂源码或固件解包资源。

---

## v2.7.0 核心升级（全链路审计与重构）

1. **复活 11 款被静默拦截的本机 V7 水印（32/32 全部生效）**
   - 兼容 VivoCamera 双仓结构：`assets/<dir>/photo.apk` 与去重仓 `assets/wmfinalimage-res/<md5>.apk`（`index.json`）。
   - 修复旧版仅校验 `photo.apk` 导致的 0 字节占位误杀，完整复活 `BORDER_BLUE_IMG`（蓝图边框）、`SIGNIN_PHOTO`（打卡水印）、`BORDER_CAMPUS_BADGE_UP_DOWN_PHOTO` 以及华科 / 浙大全部 8 款高校水印。
2. **修复录像中抓拍方向横躺、ICC 错配、EXIF 竞态与 132 MB 内存峰值**
   - `BorderPainter.snapshot()` 重构为单遍逐行渲染（堆内存峰值从 33 MB `int[]` 降至 15 KB），同步完成 0°/90°/180°/270° 像素旋正，并内置静态单例 HLG/PQ 双曲线查找表（热循环零 `Math.exp`）。
   - 抓拍时显式清零 sRGB 像素上的 P3 ICC 错配、补写 `SENSOR_TIMESTAMP`，并在挂载引擎时即预热 `PostDataAddition` 避免开录瞬间缺失 EXIF。
3. **统一 `VideoPipelineSession` 状态机与 GL 热路径零分配优化**
   - 引入 `VideoPipelineSession` 单一事实源：切回「鲜明」且未开电影边框时自动触发会话重建脱离引擎，恢复原厂直连编码与硬件抓拍；同时隔离前置录像，补齐 HDR10+（PQ）色彩空间与帧率/HDR/Log 监听。
   - `GlState` / `LookPainter` / `BorderPainter` 复用状态容器并缓存全部 Uniform/Attrib 句柄，热路径零堆分配与零 `glGetError` 停顿，修复 Shader 句柄与 `pending` Bitmap 泄漏。
   - `VideoStyleFix` 中「负片」（`negative`）升级至 8-bit 满量程 `new_filter_humanities_fuji_nc_v2.png`（旧机型自动回退）。
4. **真正跨机型兼容与 Tier B 按组分级降级**
   - 放宽 `FilterFix` 门控（不再强制要求 `ricoh_gr`，兼容 37 个非理光 vivo/iQOO 机型列表）；`StyleFix.validCache` 改用 `ConcurrentHashMap` 修复并发竞争；`ProFix.install` 补齐幂等保护。
   - `ObfuscatedProfile` 拆分为 `previewLut` / `videoSwitch` / `recorder` / `snapshotGate` 4 个独立能力子组并引入 `HealthReport` 健康摘要。
5. **Liquid Glass UI 零分配绘制 + 构建期自动化测试**
   - 全部自定义 View 预建 Shader/Path 实现 `onDraw` 零分配；极光背景限频 20fps 且窗口不可见自动暂停；底部毛玻璃胶囊引入 `blurDirty` 按需录制；全 4 页同步顶部状态胶囊并支持健康度核对。
   - 新增 [`test/UnitTests.java`](test/UnitTests.java)（252 项断言）及 `build.py` 可选 `X300_CAMERA_APK` 资源一致性审计。

---

## 功能菜单（3 大类 · 10 项开关 + 水印机型）

- **专业影像**：专业录像 V4 & LUT、人文街拍 3.5 Pro、电影风格模式（可选，24fps + 电影边框水印）。
- **色彩滤镜**：旗舰胶片滤镜（15 款：拍照/专业 14 + 人文银盐）、S60 拍立得人像（12 后置 / 11 前置）、全 4K 录像 LUT（29 款统一管线）、经典城市滤镜（19 款，可选）。
- **相机水印**：旗舰旅拍水印（12 款）、联名限定水印（7 款）、高校限定水印（13 款，可选），以及自定义水印机型（最多 15 字符）。

---

## 自行编译与验证

需要 JDK 8+、Python 3、Android SDK（`build-tools/35.0.0`、`platforms/android-35`）以及你自己的签名密钥（`vcam_key.pk8` / `vcam_cert.der`）：

```powershell
$env:X300_ANDROID_SDK = "你的Android_SDK路径"
$env:X300_SIGN_DIR    = "包含vcam_key.pk8和vcam_cert.der的目录"
# 可选：指定提取的 VivoCamera.apk，编译前自动执行 32 水印 + 全部 LUT PNG 静态审计
$env:X300_CAMERA_APK  = "VivoCamera.apk路径"
py -3 build.py
```

输出位于 `dist/X300-Pro-2.7.0.apk`。
