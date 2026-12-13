# 棋弈象棋 (QiYi Xiangqi)

离线 Android 中国象棋摆棋与复盘工具。内置 Pikafish 引擎（运行时可自备二进制与 NNUE 权重），支持中文棋谱、引擎分析、连续分析和棋盘翻转。

## 功能

- **棋桌**：日常大盘默认显示首选、行棋方分值和后续变化；点「深度复盘」按实际候选显示前三条与完整报告，宽屏棋盘与控制区分栏。顶部或设置可切换日夜，独立记忆选择。
- **分析操作**：左侧连续分析在规则对局中随走子续算，右侧开始单次分析或停止当前搜索。预测不沿用旧分数。

- **中文棋谱**：单步输入「马三进四」「炮二平五」「马8进7」直接走子；粘贴整段棋谱（容忍 `1.` 回合号、换行、括号注释），可从标准开局重放或接在当前局面之后；支持前/后/中、兵卒同线多子写法，出错时指出第几手。
- **棋谱记录**：每走一步自动记谱，可查看/清空；撤销退一手，摆子/擦除/清空会同步清空记录。
- **引擎分析**：Pikafish 首选、已搜深度、分值；默认只算 1 条候选以加快一选，可在设置改回多候选。
- **速度**：启动后后台预热引擎（加载 NNUE），空闲保活 10 分钟；连续复盘不必反复冷启动。
- **界面**：自绘棋盘、翻转视角、摆棋素材、两步确认、撤销、自动保存局面；支持连续分析。

## 版本

当前源码对应 **3.0.0**（`versionCode 9`），包名 `com.qiyi.xiangqi`，minSdk 29 / targetSdk 35，仅 arm64-v8a。

## 3.0 识图练习

主棋桌 → 识图练习 → 导入截图，选择本地赛后图片。针对浅绿色石盘、圆木棋子的样式识别。先核对方向和行棋方，点格改子，必要时用校准网格。支持当前盘面、标准开局与逐张追加相邻着法。选择「只分析」「AI 走一步」或在「对练设置」中选我执红、我执黑、双 AI。练习内最多 5 候选，重复预警按完整局面和轮次判定。自动落子仅改本应用内独立练习模型，不监听或操作其他应用。详见[设计](docs/superpowers/specs/2026-12-13-xiangqi-300-design.md)。

## 试用包

3.0.0 为本地开发试用包，未发布到 GitHub。源码树不包含 APK、Pikafish 二进制和权重。旧版 Release [`v2.1.0`](https://github.com/TheCryGirl/qiyi-xiangqi/releases/tag/v2.1.0) 是上版调试签名包。**NNUE 权重的再分发授权未确认**，详见 [NOTICE.md](NOTICE.md)。Release `v1.1.0` 对应 1.x。

2.1.0 支持整谱以“（换边）”开头表示黑先，规则对局接续禁止换边。仅当标准重演和存档完全一致时恢复历史，无法核实的局部记录单独提示。

## 构建

需要本机已装的 JDK 17、Android SDK 35 和 Gradle 8.11。仓库没有提交 Gradle Wrapper，也不要直接照抄作者电脑上的 `org.gradle.java.home`：

```powershell
$env:JAVA_HOME = '<你的 JDK 17>'
gradle --offline :app:assembleDebug
```

本仓库**不包含**以下第三方文件，构建出的 APK 在分析前需要自行补齐：

- `app/src/main/jniLibs/arm64-v8a/libpikafish.so`（Pikafish 可执行文件，GPLv3）
- `app/src/main/assets/nnue/pikafish.nnue`（NNUE 权重）

`app/src/main/assets/engine-manifest.properties` 记录了这些文件的文件名、大小与 SHA-256，补齐后会按清单校验。没有引擎与权重时，摆棋、棋谱等功能仍可离线使用，分析会明确提示引擎不可用。

## 测试

纯 JVM 测试不依赖设备，覆盖棋盘模型、中文记谱、协议解析、引擎进程复用等：

```powershell
pwsh -NoProfile -File testtools/run-tests.ps1
```

`testtools` 里的一些脚本默认从相邻的离线 Android 环境取 JDK/Gradle；换机器时请按 `-GameToolsRoot` 或脚本内说明调整。

## 第三方与许可

- 应用源码：MIT，见 [LICENSE](LICENSE)。
- Pikafish：GPLv3；NNUE 权重文件本身的再分发授权未确认，因此本仓库不附带任何二进制或权重，详见 [NOTICE.md](NOTICE.md)。
- 本项目不是 Pikafish 官方项目，也不代表其作者。

## 声明

引擎分析结果来自真实引擎输出；本仓库未附带权重，也未在真机上做棋力测评，不承诺等级分或胜率。
