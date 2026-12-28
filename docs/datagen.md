# AppleTrain 数据生成

使用 JDK 21。在仓库根目录先生成资源，再运行构建和测试。分两次调用 Gradle，确保构建读取本次写入的文件。

```sh
./gradlew runData
./gradlew build runGameTestServer
```

`AppleTrainMod` 在模组事件总线上注册 `ModDataGenerators.gatherData`。生成器位于
[`datagen`](../src/main/java/com/mike5321/appletrain/datagen)，生成结果位于
[`src/generated/resources`](../src/generated/resources)。修改生成器后请一并提交生成的 JSON。
普通构建直接打包仓库中的生成结果，不需要在玩家环境中运行 Datagen。

| 生成器 | 维护内容 |
| --- | --- |
| `ModBlockTagsProvider`、`ModItemTagsProvider` | 模组方块和物品标签，以及对原版方块标签的补充 |
| `ModBlockLoot`、`ModLootTableProvider` | 方块掉落规则、校验和写入。保留原表的随机数来源，不额外指定 `random_sequence` |
| `ModBlockStates` | 单一模型的方块状态、单纹理立方体模型、直接继承方块模型的物品模型 |
| `ModParticlesProvider`、`ModSoundsProvider` | 粒子帧序列、音效文件及字幕键 |

新增方块时，在 `ModBlockLoot.generate()` 中明确掉落规则。使用 `noDrop()` 可生成空表。
`getKnownBlocks()` 中的 `withoutTable` 保留旧资源中没有表的方块，新增普通方块遗漏配置会触发生成错误。

复杂模型和状态、语言、纹理、音频及测试结构继续在 `src/main/resources` 维护。
两个资源根目录不能有同路径文件。迁移手写资源时，先移出旧文件，再运行生成器，并核对生成结果。
`.cache` 只用于增量生成，不提交也不打包。

在干净检出中运行 `./gradlew runData` 后，使用 `git status --short -- src/generated/resources`
检查已提交的结果是否可复现。输出应为空。
