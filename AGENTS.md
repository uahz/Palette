# Palette（调色盘）项目约定

仓库：`C:\Users\Administrator\Documents\1\Palette`　·　GitHub：https://github.com/uahz/Palette

## 版本更新计划表（每次发版必须执行）

- `ROADMAP.md` 就是「版本更新计划表」，包含已发布版本与往后的全部开发计划。
- **每当完成一个新版本（改版本号 → 测试 → 打包签名 → 提交 → 打 tag → 推送 → GitHub Release）后，必须立即自动更新 `ROADMAP.md`，不需要用户提醒。**
- 更新至少包括：
  1. 在「已发布版本」表格顶部加入新版本行：版本号、发布日期（GitHub Release 发布日）、主要内容、Release 链接，并去掉旧版本的「最新」标记；
  2. 把本次完成的事项从计划中勾选或移入已发布内容；
  3. 更新顶部「当前版本」与「最近更新」日期；
  4. 复核后续计划：未完成项顺延到下一版本，新想法写进对应版本或「想法池」，保证「往后的全部开发计划」始终完整；
  5. 如有必要同步更新 `README.md` 与 `QA.md`。
- `ROADMAP.md` 的更新与发版改动一起提交并推送；若 Release 已先发布，立即用单独提交补齐（提交信息如 `docs: 更新版本更新计划表到 vX.Y.Z`），保持仓库内容与线上 Release 一致。

## 交付前检查（必须，先检查再提交/交付）

- **每次交付或向 GitHub 提交（commit / push / Release）之前，必须先检查软件是否存在 BUG、错误或其他问题；确认没有问题后再提交与交付。**
- 至少完成：本地单元测试、Android Lint（0 错误 0 警告）、签名发布包构建、发布包检查（`qa/release/Test-Release.ps1`）、`qa/engine` 与 `qa/geometry` 的编译+D8 步骤（有模拟器时完整运行）、`git diff` 逐文件走查、边界条件与异常路径复核。
- 发现的任何 BUG、警告、不一致或未验证项，先修复并重新检查；确实无法在本机验证的（如实体机/模拟器项），必须在 `QA.md` 与交付说明中如实写明，不得隐瞒。
- 检查通过后再 `git commit`、打 tag、`git push` 与创建 Release；提交信息与发布说明不得夸大验证范围。

## 发布流程

1. 修改 `app/build.gradle` 的 `versionCode`（加 1）与 `versionName`。
2. 运行测试（见下），更新 `QA.md`、`README.md`、`ROADMAP.md`。
3. 提交：`git add -A && git commit`，打 tag：`git tag vX.Y.Z`。
4. 推送：`git push origin main` 与 `git push origin vX.Y.Z`。
5. 发布：`gh release create vX.Y.Z output/github/Palette-X.Y.Z.apk output/github/SHA256SUMS.txt --title ... --notes-file output/github/release.md --verify-tag`。
6. 校验下载链接与 SHA-256；确认 `ROADMAP.md` 已推送到 `origin/main`。

## 构建与测试

- 构建签名包：`.\build-release.ps1`（依赖齐全时可用 `-Offline`）。
- 单元测试与 Lint：`.\gradlew.bat testDebugUnitTest lintDebug assembleDebug`。
- 发布包检查：`.\qa\release\Test-Release.ps1`。
- 引擎 / 几何 / 界面检查见 `qa\*\README.md`；界面检查需要专用模拟器 `PaletteTest`（`emulator-5586`），当前机器未安装 AVD 时跳过并如实说明。
- 签名密钥位于 `%USERPROFILE%\.android\palette-studio\`，**不得进入仓库**；`output\` 已被 `.gitignore` 忽略。
- **每次启动模拟器（MuMu / Android AVD / 其他模拟器）之前，必须先向用户申请授权；只有用户明确批准后才能启动。**

## 文档与语气

- README、QA、Release 说明使用中文，语气克制：不夸大、不虚构验证结果，实测范围（模拟器 / 真机）写清楚。
- 产品原则：离线处理、无账号、无联网权限，保存另存副本；需要联网的能力先进「想法池」。
