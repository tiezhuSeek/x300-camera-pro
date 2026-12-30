---
version: 2.6.0
name: Liquid Glass · Optical Bento
taxonomy: x9hPn0NUw-liquid-glass
source: https://github.com/21ar/open-ui
references: ["1648729689", "1455614462", "1304148941", "1883681828", "1202096253", "1290337858"]
inspirations:
  - "https://www.zcool.com.cn/article/ZMTczMzQ0NA==.html (设计师皮卡 · 液态玻璃双角高光与分离式悬浮圆钮)"
  - "https://uinotes.com/app/001731735263928039 (飓风相机 v1.8 · 光学中控、分段胶囊、分组控制清单)"
---

# Design System: Liquid Glass · Optical Bento (v2.6.0)

本界面融合三套参考，实现 **零冗余说明、一屏直达、物理液态玻璃质感**：

1. **[`21ar/open-ui`](https://github.com/21ar/open-ui) (`x9hPn0NUw-liquid-glass`)**
   - `1648729689`：实时 GPU 毛玻璃悬浮底部胶囊导航 (`FrostedBarLayout`)
   - `1455614462`：触控径向液态玻璃光波 (`LiquidGlassDrawable.pulse`)
   - `1304148941`：弹性滑动折射玻璃激活胶囊 (`SegmentedGlassView` & 导航栏指示器)
   - `1883681828`：亮晶立体玻璃主按钮与球面高光开关滑块 (`ToggleView`)
   - `1202096253`：定制生成的光学镜片旋钮 (`DialView` + `ic_liquid_lens.webp`)
   - `1290337858`：深海蓝黑极光底图 + 三层玻璃表面 + 1px 双角高光描边
2. **站酷（`zcool.com.cn`）**：分离式底部悬浮 dock（左侧毛玻璃导航胶囊 + 右侧独立圆形液态玻璃应用按钮）。
3. **UI Notes（`uinotes.com` · 飓风相机 v1.8）**：横向光学仪表卡、分段胶囊预设条、2×2 Bento 入口矩阵、以及单容器分组控制清单（圆角方形角标 + 单行标题 + 一行短参数 + 右侧开关）。

## 光学资产（`res/drawable-nodpi/`）
- `ic_liquid_lens.webp`（`288×288`，`15.8 KB`）：液态玻璃光圈镜片图标与总览页旋钮。
- `bg_liquid_aurora.webp`（`540×960`，`6.5 KB`）：深海蓝黑极光焦散折射背景。
