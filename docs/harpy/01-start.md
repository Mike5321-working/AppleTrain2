# 新手入门与源码定位

[返回总计划](README.md) · [玩法](02-play.md) · [架构](03-architecture.md) · [制作内容](05-authoring.md) · [测试与修复](06-maintenance.md)

本页使用当前项目的工具链和源码入口。只负责策划或地图的读者可直接阅读[中文编辑器规格](05-authoring.md)。可先试用[医生原型](doctor.md)，下面的环境检查和文字练习用于熟悉工程。

## 准备一份可回退的工作副本

安装 Git 和 **JDK 21**，确认 `java -version`、`javac -version` 均为 21。IDE 可用 IntelliJ IDEA，打开包含 `settings.gradle` 的目录，项目 SDK 和 Gradle JVM 均选 21，构建工具使用仓库自带的 Gradle Wrapper。Windows PowerShell 将下文的 `./gradlew` 换成 `.\gradlew.bat`。首次构建需要网络下载依赖。

```sh
git clone https://github.com/Mike5321-working/AppleTrain2.git
cd AppleTrain2
git status -sb
git switch -c learn/first-change
./gradlew --version
./gradlew build
```

已有检出先看 `git status -sb`，保留未提交工作。用 `git fetch origin main` 获取上游，在干净目录从 `origin/main` 新建工作分支。要复现本计划的旧代码，可另用 `git worktree add --detach ../appletrain-baseline 65ee089`，进入新目录构建。不要拿正式服存档做实验。

- [版本表](../../gradle.properties)固定 Minecraft 1.21.1、NeoForge 21.1.269 和模组 ID `appletrain`。[构建脚本](../../build.gradle)通过 Modrinth 加载 Create 6.0.10，开发运行时已声明依赖。常规安装需匹配的 Create 和 NeoForge。Sodium、Iris、Simple Voice Chat 按需验证。
- `BUILD SUCCESSFUL` 表示构建成功。分发包看 `build/libs` 下的 `appletrain-<版本>.jar`，其中含启动层和内层模组。不要单独发 `build/tmp` 的内部 JAR。客户端与服务端保持同一构建。
- `./gradlew runGameTestServer` 会重建 **build/gameTestServer/world**。这个目录仅放自动化用例。查看日志里实际通过、失败和未执行的项目，不能用构建成功代替测试通过。
- 在有图形界面的机器执行 `./gradlew runClient`。多人再用独立测试目录、不同账号和同版客户端验证。用 `./gradlew runServer` 启动开发服时，由服主自行阅读并处理 Minecraft EULA。服务端日志看 `run/logs/latest.log`。

## 区分现有项目与拟建模块

当前创作入口采用创造物品栏的分类工具。工地、车厢标记、模板、编组、线路、试跑与开局的具体用法见[管理员手册](../modular_train_admin.md)。现有工程可以独立构建和测试，不需要先设计一条游戏线路。

模块化列车的医生旅程使用 `appletrain:harpy_journey`。固定地图的[白榆线](../baiyu-line.md)使用 `appletrain:journey`，可用[主持人手册](../host.md)选择章节。新框架的类名和字段可在[架构设计](03-architecture.md)里查，文档中标为拟建的内容还不能当作现有命令运行。旧版测试使用独立存档，避免正式玩家的资产受到影响。

## 第一次改动只改一个能看见的地方

1. 打开 [zh_cn.json](../../src/main/resources/assets/appletrain/lang/zh_cn.json)，搜索 `item.appletrain.train_remote`。只把右侧“行车与观景遥控器”改为“行车与观景遥控器（练习）”，保存为 UTF-8。冒号左边是代码引用的键，保持原样。
2. 运行 `./gradlew processResources` 后重新启动开发客户端，选择简体中文。在测试世界输入 `/give @s appletrain:train_remote`，悬停看名称，右键确认仍能开行车页。只有 OP 才能控制行车。文字没变先核对语言、路径和运行目录。
3. 用 `git diff -- src/main/resources/assets/appletrain/lang/zh_cn.json` 检查只改了一行。手动删掉“（练习）”并再次查看差异，练习到这里结束。正式改名同时维护英文回退和相关翻译，不改注册 ID。
4. 若想理解规则如何被调用，运行 `git grep -n 'Luggage.valid' -- src`。对照 `client/screen/LuggageScreen` 的本地提示、`game/Boarding` 的服务端复核和 `gametest/DownedReviveGameTests` 的断言。记录同一规则在哪里被读取、谁能最终决定是否接受。替换为可配置规则时，这些位置应共享同一判定语义。

## 从现象找到代码

以下短路径都从 [Java 根目录](../../src/main/java/com/mike5321/appletrain) 开始。先在 IDE 用“查找用法”往上找调用者，接着在写数据的位置设置断点，最后找到发给客户端的内容。维护者应能说出这次改动写了谁的数据、谁会收到、怎样复现。

| 想查的问题 | 第一个入口 | 下一站和核验 |
| --- | --- | --- |
| 模组怎么启动 | `AppleTrainMod` | 注册表、配置、事件、网络、测试。启动画面另在 `src/early` |
| 为什么不能开局 | `command/StartCommand`、`train/LaunchSetup` | `game/GameFunctions.startGame` → `train/TrainService` → `train/TrainGame.checkBoarding`。查准备人数、地板、房间和路线 |
| 为什么上车后背包变化 | `GameFunctions.initializeGame` | `baseInitialize` → 模式初始化 → `TrainGame.distribute` → `Boarding.deliver`，核对清包与发放顺序 |
| 到站和输赢分别在哪 | `state/StateEventHandler` | `TrainService.tick` → `StationService`，接着 `GameState.serverTick` → `MurderGameMode` → `RoundEndState` |
| 倒地或救援不对 | `GameFunctions.killPlayer`、`state/player/PlayerDownedState` | 依次核对服务端状态、`network/DownedActionPayload`、`client/downed`，切勿在动画结束处给分 |
| 别人看到了我的秘密 | `state/sync/StateSyncManager` | 跟踪发包对象与实际字段。世界广播、本人与追踪者使用不同路径 |
| 地图和能源 | `train/TrainTemplate`、`Assembly`、`TrainRun` | 前两者决定模板与实例，`PowerGrid` 和 `PowerEffects` 决定能否供电及效果 |
| 文字、贴图或物品不对 | `registry/ModItems`、`src/main/resources/assets/appletrain` | 自动生成文件改生成器，按[数据生成说明](../datagen.md)重新生成。两套资源目录不要放同路径文件 |

## 第一次提交的最小清单

写下旧表现、期望、复现步骤，先在干净基线上试一次。每次只改变一个行为，用专门用例复现，修完重复同样的步骤，再跑相邻系统和下一局。用 `git diff --check`、`git status -sb` 排除存档、日志、密钥和 IDE 文件。只暂存本次文件，检查 `git diff --cached`，提交中写清验证结果和回退方式。规则变动同批更新框架对应章节和验收用例。已共享的历史用反向提交回退，涉及存档还要按[恢复步骤](06-maintenance.md)操作。
