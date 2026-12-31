# 自动窗景与快速预览

正常行车时无需执行命令。模块化列车在就绪、行驶和停车时，根据本趟车的运行标识、车头坐标和服务端里程生成双侧窗景。旧版整车地图使用同步的风景种子和累计里程。预览命令只影响本机，退出后恢复当前行程。

打开任意安全的单人世界，在聊天栏输入 `/atview review`。不用开局、铺轨或生成地图。按 F1 可隐藏手和界面，输入 `/atview off` 随时退出。窗景只在本机绘制，游戏世界仍在运行。

## 启动

使用 JDK 21、Minecraft Java 1.21.1、NeoForge 21.1.269，显卡需支持 OpenGL 3.3。已有源码时，在仓库目录运行以下命令。Windows PowerShell 把最后一行替换为 `.\gradlew.bat runClient`。

```sh
git switch main
./gradlew runClient
```

也可执行 `./gradlew build`，将 `build/libs/appletrain-0.3.0.jar` 放到客户端的 mods 目录，替换已有的 AppleTrain。建议先关闭光影，用一个测试世界检查。

## 直达场景

| 输入 | 从哪里开始 | 重点观察 |
| --- | --- | --- |
| `/atview review` | 雪谷起点 | 约 4 秒进洞、7 秒出洞，经过瀑布后约 17 秒再次进洞，21 秒驶向暮色山谷 |
| `/atview review falls` | 进入雨林后 | 约 3 秒后看到泄洪水幕、水轮和机房 |
| `/atview review tunnel` | 第二座山洞前 | 约 2 秒进洞，6 秒出洞。观察洞壁遮挡、支架、灯光和车内明暗 |
| `/atview review parallel` | 高架接近段 | 约 3 秒后邻车从侧面赶上，再沿平行轨道驶远 |
| `/atview off` | 退出 | 恢复原有世界画面 |

每次 review 都重置为种子 82761、1 号线、双轨。重复输入同一命令即可重看，或在聊天栏按上方向键调出上次命令。未乘车时为全屏侧视图，整段 33 秒，直达时播放余下部分。全屏视图没有车厢遮挡。

## 坐在车厢里看

1. 若用机械动力观景车，给客户端安装 [Create 6.0.10](https://modrinth.com/mod/create/version/UjX6dr61)。已有列车可直接使用。单独的 Valley 示例存档已组装好一辆车，存档不随仓库分发。也可按[新建试乘线路说明](procedural_scenery.md)从空世界搭建。
2. 用第一人称右键坐上已组装列车的蓝座，朝南窗看。示例存档中若站得太远，可在 Valley 维度用 `/tp @s -4.1 114 2.5 0 7` 站到座椅前。切勿在其他维度套用这个坐标。
3. 输入上表任意 review 命令。客户端识别 Create 的列车实体和 AppleTrain 座位，保留车厢与自由视角。即使停站也会播放。车厢模式持续到离座或手动退出，按 Shift 即可离座。
4. 对照单轨时在开始后输入 `/atview single`，用 `/atview double` 恢复。要从北窗看邻车，开始后输入 `/atview lane 2`。用 `/atview lane 1` 回到南侧。

`/atview cabin 82761` 在座位上从头开始，可更换整数种子并保留手动线路设置。`/atview preview 82761` 是另一套 46 秒的全屏行程，包含水电站停车。`/atview live 82761` 用指定种子在本机跟随当前列车，`/atview off` 恢复默认种子。

## 范围和限制

- [WindowRoute](../src/main/java/com/mike5321/appletrain/client/window/WindowRoute.java) 按虚拟里程和种子确定气候、洞口、双线间距。[Panorama](../src/main/java/com/mike5321/appletrain/client/window/Panorama.java) 按 64 米分段生成近景、林地、山脊和建筑，动态水轮、蒸汽、雪花使用独立动画时间。
- [CabinPass](../src/main/java/com/mike5321/appletrain/client/window/CabinPass.java) 根据游戏深度和相机矩阵保留座位周围的近景。按 Valley 东西走向、三格宽的敞窗车厢校准。不同朝向、宽车体、透明玻璃和第三方光影需要额外适配。
- 移动的是窗外背景。轨面保持水平，邻车和高架属于客户端视觉效果。这里没有驱动第二辆玩家列车或同步多人对接。试乘维度和实体铺轨是独立工具，review 不会调用它们。

## 本地回归检查

在仓库根目录使用 JDK 21。检查种子复现、直达位置、两次进出洞、轨道净空和变速连续性。

```sh
mkdir -p build/window
dir=src/main/java/com/mike5321/appletrain/client/window
javac -d build/window "$dir/WindowRoute.java" "$dir/Panorama.java" tools/window/CheckWindow.java
java -cp build/window com.mike5321.appletrain.client.window.CheckWindow
```

可选的 [RenderCheck](../tools/window/RenderCheck.java) 使用 EGL、LWJGL 3.3.3 和 JOML 检查两侧车窗、单双轨切换、图形状态恢复和缓存重放。它只测试背景绘制，实际车厢的深度遮挡仍需在客户端查看。
