# 图片导入与裁剪检查

在 Windows PowerShell 中进入 Palette 工程目录。准备好 JDK 17 或更新版本、Android SDK Platform 34、Build Tools 36.0.0、Platform Tools，以及已经启动的 Android 14 测试模拟器。可通过环境变量 `JAVA_HOME` 和 `ANDROID_HOME` 指定安装目录。脚本从 Gradle 缓存读取 `androidx.exifinterface` 与 `androidx.annotation` 的类文件，首次运行前请先执行一次 `.\gradlew.bat assembleDebug`。

```powershell
.\qa\geometry\run.ps1 -Serial emulator-5586
```

将序列号换成测试模拟器的实际序列号。脚本把当前 `PhotoIO`、`PhotoCanvas`、`EditState` 与测试类一起编译，再用模拟器的 `app_process` 启动八个线程并行检查。全程不安装 APK，不读写相册。设备端临时文件在运行后清理，本地编译产物和 `results.log` 位于 `.local-test\geometry\`。成功时依次输出八行 `PASS`，失败时报告用例和断言并返回错误。

| 编号 | 覆盖范围 |
| --- | --- |
| 9 | 20,000 组尺寸预算和 PNG 实际解码，验证长边、像素总数和禁止放大小图 |
| 10 | 细长全景图、竖长图、单像素图与极低像素预算 |
| 11 | 生成四色 JPEG，分别写入 8 种 EXIF 方向标记，检查两个解码分支的四角颜色和宽高 |
| 12 | 自由裁剪的四角、单像素条、越界及小于一个像素的选区 |
| 13 | 四种原始尺寸、四个旋转方向、七种固定比例与切回自由模式 |
| 14 | 先旋转再水平镜像，逐像素核对导出结果与预览矩阵 |
| 15 | 反复旋转和镜像的状态及输出可逆性，覆盖恰好落在半像素的居中方形选区 |
| 16 | 修改并回收导出副本后核对原图、编辑状态与无修改导出 |

测试仅使用自动生成的图片。第 11 项在同一台 Android 14 模拟器上调用新旧解码分支，Android 8 系统行为和不同厂商的照片选择器仍需单独验证。第 12–16 项检查裁剪计算和位图结果，未模拟手指触摸。
