# 调色盘 · Palette

在安卓手机上给照片调色。拖动二维面板调整明暗和色彩，再用 17 项手动工具与 8 色相分色精修。无需登录，照片在本机处理，保存时另存副本。

**[下载 Android 安装包 · v1.1.0](https://github.com/uahz/Palette/releases/download/v1.1.0/Palette-1.1.0.apk)**　[版本说明和校验文件](https://github.com/uahz/Palette/releases/tag/v1.1.0)　[测试记录](QA.md)　[版本更新计划表](ROADMAP.md)

<p align="center">
  <img src="docs/screenshots/styles.webp" width="24%" alt="风格与二维调色面板">
  <img src="docs/screenshots/adjust.webp" width="24%" alt="手动调节和刻度尺">
  <img src="docs/screenshots/filters.webp" width="24%" alt="滤镜和强度预览">
  <img src="docs/screenshots/crop.webp" width="24%" alt="正方形裁剪和九宫格">
</p>

界面交互参考 iPhone「照片」和「摄影风格」。渲染算法在 Android 上独立实现，相同参数的成片可能与 iPhone 有差异。截图来自 Android 14 模拟器，内置旅行样片由 AI 生成。

## 在手机上使用

在 Android 8.0 及以上设备下载并打开 `Palette-1.1.0.apk`。启动后可以先用示例照片试调，也可以点左上角「选照片」，或从相册将一张照片分享给「调色盘」。

1. **风格**。横滑预设列表选择标准、玫瑰金、琥珀、静谧等 13 种风格。圆点向右增加色彩，向左降低色彩，往上提亮，往下加深。下方的强度控制这组风格参数。点击面板右边的数值能输入整数，长按可归零。
2. **调整**。横滑工具列表选择参数，左右拖动刻度尺，或点击顶部黄色数值输入。再次点击当前工具归零。点魔棒可根据照片直方图自动设置整组手动参数。可以撤销这次操作。手动工具共 17 项，包括新增的「颗粒」与「去雾」；工具列表最右侧的「分色」打开 HSL 分色面板，可选红、橙、黄、绿、青、蓝、紫、洋红 8 个色相通道，分别调整色相、饱和度与明度，每个通道可用「清零」单独归零。
3. **滤镜**。预览 9 款彩色或黑白滤镜，单独设置强度。「原图」只关闭滤镜，保留风格和手动调整。
4. **裁剪**。拖边角缩放选框，在框内拖动可以移动选区。支持自由裁剪、7 种固定宽高比、90° 旋转和水平镜像。
5. **预设与参数**。风格面板最右侧的「预设…」可把当前风格、滤镜、手动参数与分色保存为自定义预设（最多 20 个，存于应用私有存储），点击列表即可套用，也可删除。同一菜单还能复制当前参数，换一张照片后粘贴使用。预设与复制的参数不含裁剪、旋转和镜像。

6. **对比和保存**。在裁剪以外的模式按住照片查看同样构图的原图，松开恢复调色。双指缩放、拖动查看细节，双击恢复视图。支持撤销、重做和还原。点右上角「保存」将副本写入系统相册的「调色盘」目录，原照片保持不变。

### 试调一张旅行照

用示例照片选择「玫瑰金」，把色调设为 +8、色彩设为 −10、强度设为 50。切换到「调整」，将高光降到 −20、阴影升到 +12。按住画面，可以比较云层、山坡和衣服的层次。点「还原」可重新开始。

### 范围与隐私

- 手动控制包括曝光、鲜明度、高光、阴影、对比度、亮度、黑点、饱和度、自然饱和度、色温、色调、锐度、清晰度、降噪、晕影，以及 1.1.0 新增的胶片颗粒与去雾。
- 分色（HSL）提供红、橙、黄、绿、青、蓝、紫、洋红 8 个色相通道，每个通道可调色相、饱和度与明度；中性灰不受分色影响。
- 自定义预设保存在应用私有存储（随应用卸载清除），最多 20 个；参数剪贴板只在本次应用会话内有效。
- 无账号、无联网权限。Android 10 及以上通过系统界面读取所选图片并保存副本。Android 8、9 在保存时需要系统的存储权限。
- 普通照片输出 sRGB JPEG，质量参数为 96。含透明通道的解码图输出 PNG，预览中的灰格仅用来表示透明区域。应用可以编辑已经抠好的图，当前版本没有自动移除背景功能。
- 保存时重读源图。处理前最多保留约 2400 万像素，长边不超过 8192 像素。低内存设备会进一步下调分辨率。尺寸限制在裁剪前生效。预览长边最多 1600 像素，拖动时最多 768 像素。
- 保存时按内存预算决定处理尺寸；内存不足会自动减半分辨率重试。Android 10 及以上优先经 MediaStore 写入相册，失败时依次回退到外部集合与公共「Pictures/调色盘」目录。
- 仅支持静态图像。输出为 SDR，不复制原始定位等 EXIF 信息，也不保留 HDR 增益图、动态照片视频或 Apple 摄影风格元数据。离开编辑器前请保存，编辑历史只在当前会话内有效。

## 构建与签名

包名为 `cn.palette.studio`，最低 API 26，目标 API 37，编译 API 37。已用 Android SDK Platform 37、Build Tools 36.0.0、Android Gradle Plugin 9.4.1、Gradle 9.9.4 和 Android Studio 自带 JDK 25 验证。Java 源码级别为 17。工程可在 Android Studio 打开，或在工程根目录用 PowerShell 执行以下命令。

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
.\build-release.ps1
.\qa\release\Test-Release.ps1
```

首次构建需要本机已安装对应 Android SDK，并可以获取 Gradle 和构建依赖。在依赖都已缓存的机器上，签名构建可运行 `.\build-release.ps1 -Offline`。设置 `JAVA_HOME` 和 `ANDROID_HOME` 可指定本地 JDK 和 SDK。脚本会在 `app/build/outputs/apk/release/Palette-1.1.0.apk` 生成签名包。Android Studio 的调试签名和本发布签名不同。

首次运行发布脚本会在 `%USERPROFILE%\.android\palette-studio\` 创建专用签名密钥，并用 Windows 当前用户的凭据保护密码文件。请单独安全备份签名密钥和密码。仓库不含发布私钥。使用新密钥生成的安装包无法直接覆盖已安装的 GitHub 发布版。

## 源码与测试

- `EditState.java` 管理预设、手动参数叠加、构图和快照。`Presets.java` 负责自定义预设的本地存取与 JSON 序列化。
- `EditorActivity.java`、`ControlPanel.java`、`StylePad.java`、`ScaleBar.java`、`PhotoCanvas.java` 和 `Ui.java` 实现界面与手势。
- `PhotoSession.java` 调度单线程渲染并合并预览请求。`PhotoEngine.java` 使用 EGL 离屏渲染和有重叠的分块处理。`PhotoIO.java` 解码、处理方向并写入相册。
- `qa/engine`、`qa/geometry`、`qa/release` 和 `qa/ui` 分别包含色彩、几何、发布包与真实界面的检查。界面检查需要专用测试模拟器，运行前请看对应目录的说明。
- [测试记录](QA.md)列出了各项检查和平台限制。
- `ROADMAP.md` 是版本更新计划表，列出已发布版本与后续全部开发计划，每次发版后同步更新。
