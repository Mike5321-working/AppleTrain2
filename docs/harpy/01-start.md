# 01　从空目录到第一次改动

[返回总计划](README.md) · [玩法](02-play.md) · [架构](03-architecture.md) · [制作内容](05-authoring.md) · [测试与修复](06-maintenance.md)

本页前四节适用基线 `65ee089`。没有编程经验可以先跑第 2 节，再改第 3 节的一行文字。只负责策划或地图的人读完可跳到第 5 篇。新玩法落地前，不能用新规则开服。

## 1　准备一份可回退的工作副本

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

## 2　一个人跑通现在的车

新建允许命令的超平坦世界，在主世界留空车体 X=0…83、Y=98…104、Z=60…68 和北侧站台 X=−12…99、Y=100…105、Z=54…59。需要 OP 2。下面命令**逐条**运行，等待上一条成功后再继续。第一条仅在没有同名演示方案时执行，前三个数是工地坐标，后三个数是主世界车头地板中心。

```mcfunction
/appletrain:train demo create 0 80 0 0 100 64
/appletrain:train check demo 42
/appletrain:train preview demo 42
/appletrain:train board 2
/appletrain:train status
/appletrain:train leave
/appletrain:train retract
/appletrain:train status
```

依次看到创建完成、校验通过、列车就绪，进入第 2 节后确认门能开、脚下有地板。离车回收完成应显示运行区空闲。想看行驶，改用 `run demo 42`，就绪后 `board 2`、`speed 72`、`speed 0`、`leave`、`end`，都加前缀 `/appletrain:train`。预览用 `retract`，独立运行用 `end`，对局用 `/appletrain:stop`。不要用强停掩盖回收异常。

当前创作入口是从创造物品栏取得对应工具后右键。用建造工地通行证进入工地，列车选区与模板器框选，车厢组件标记器放标记，列车编组蓝图和自动线路手册组装，行车与观景遥控器试跑，场地与对局旗帜配置开局。也可用 `/appletrain:train editor` 打开模板页。旧教程里 K 面板的截图只作功能参照。

要复现**当前旧对局**，按[管理员手册](../modular_train_admin.md#用同一方案开推理局)设置大厅、准备区、活动区和旁观点，选中方案，至少 6 名冒险模式玩家进入准备区。只有 `appletrain:murder` 注册在基线中。单人试车无需启动该模式。旧对局会处理背包，使用空背包和测试存档。

## 3　第一次改动只改一个能看见的地方

1. 打开 [zh_cn.json](../../src/main/resources/assets/appletrain/lang/zh_cn.json)，搜索 `item.appletrain.train_remote`。只把右侧“行车与观景遥控器”改为“行车与观景遥控器（练习）”，保存为 UTF-8。冒号左边是代码引用的键，保持原样。
2. 运行 `./gradlew processResources` 后重新启动开发客户端，选择简体中文。在测试世界输入 `/give @s appletrain:train_remote`，悬停看名称，右键确认仍能开行车页。只有 OP 才能控制行车。文字没变先核对语言、路径和运行目录。
3. 用 `git diff -- src/main/resources/assets/appletrain/lang/zh_cn.json` 检查只改了一行。手动删掉“（练习）”并再次查看差异，练习到这里结束。正式改名同时维护英文回退和相关翻译，不改注册 ID。
4. 若要试一次代码修改，在独立练习分支找 `game/Luggage.java` 的 `BUDGET = 3`。先读 `gametest/DownedReviveGameTests.java` 的行李断言，医疗包与爆竹各 2 点、合计 4 点在原版被拒。把预算改为 4，复跑应看到旧断言失败。练习分支再把该组合改为应通过，补一条合计 5 点仍被拒的断言，核对选择界面、服务端确认和最终发放。用 `git grep -n 'Luggage.valid' -- src` 找出受影响处。不要调整枚举顺序，网络位掩码依赖它。完成后还原练习值和测试。新方案把该类数字迁到配置。

## 4　从现象找到代码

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

## 5　第一次提交的最小清单

写下旧表现、期望、复现步骤，先在干净基线上试一次。每次只改变一个行为，用专门用例复现，修完重复同样的步骤，再跑相邻系统和下一局。用 `git diff --check`、`git status -sb` 排除存档、日志、密钥和 IDE 文件。只暂存本次文件，检查 `git diff --cached`，提交中写清验证结果和回退方式。规则变动同批更新本计划对应章节和示例。已共享的历史用反向提交回退，涉及存档还要按[恢复步骤](06-maintenance.md)操作。
