# Wathe → NeoForge 1.21.1 移植实施计划文档

> [!NOTE]
> **目标定位**：面向个人学习与架构实践，将 `doctor4t/Wathe`（v1.4.1，Minecraft 1.21.1 / Fabric）完整移植并原生化重构至 **NeoForge 1.21.1**。采用全新 Mod ID，**MVP 阶段零多余第三方强依赖**，优先使用 NeoForge 原生事件与配置体系，先交付可联机的原版渲染完整玩法闭环，再于扩展阶段接入 Sodium/Iris 与 Simple Voice Chat。

---

## 一、核心技术选型与架构决策基线

| 决策项 | 最终确定方案 | 说明与收益 |
|---|---|---|
| **目标平台** | Minecraft `1.21.1` + NeoForge `21.1.x` + **ModDevGradle** + Java 21 + **Mojang Official Mappings** | 同 MC 版本迁移，全部 1.21 资源格式、DataComponent 与 Payload 机制天然兼容 |
| **新 Mod ID & 包名** | 建议 Mod ID：`appletrain`（包名 `com.mike5321.appletrain`，可按仓库 `AppleTrain2` 习惯微调） | 所有注册表项、纹理路径、语言键、命令前缀（`/appletrain:*`）均归属新命名空间 |
| **旧地图兼容（可选）** | 通过 `DeferredRegister.addAlias` 映射 `wathe:*` & `trainmurdermystery:*` + 启动时一次性读取迁移 `cardinal_world_components.dat`（受服务端配置开关控制） | **强烈建议保留为可选模块**：即使使用新 Mod ID，也能直接加载 `The Harpy Express.zip` 进游戏实测所有机关与景物滚动 |
| **Datasync & 防篡改** | **彻底移除** `dev.upcraft.datasync` 与 `ResourceTextureMixin` 哈希校验 | 原支持者命令回归标准 OP 权限（Level 2）；武器皮肤改用玩家 `AttachmentType` 同步并全员可切换 |
| **状态管理（替 CCA）** | NeoForge 原生 **Data Attachments + `SavedData` + 自定义 Sync Payload** | 彻底脱离 Cardinal Components API，清晰掌握服务端权威状态与联机同步设计 |
| **配置与调试开关** | NeoForge 原生 **`ModConfigSpec`**（`CLIENT` + `SERVER` 双配置），移除 MidnightLib | 不仅覆盖原版 2 个客户端选项，还为**客户端强锁选项、交互限制、视距锁定、旧地图兼容**提供热切换/调试开关 |
| **Mixin 治理策略** | **原生事件优先**：54 个原 Mixin 中约 30+ 改写为 NeoForge 原生事件/接口或移除，MVP 核心仅保留 ~15 个精简 Mixin | 极大降低与 NeoForge 补丁或其他模组的冲突率，代码更易读、易调试 |
| **Ratatouille 剥离** | 内联重写 4 个极简自有工具（`EasingUtil`、`TooltipTextUtil`、`ClientOptionLocker`、`BackgroundAmbienceManager`） | 仅约 200 行代码即可完全消除 Ratatouille 依赖 |
| **分阶段交付** | **Phase 0~5**：原版渲染 + 完整玩法闭环（可联机测试）<br>**Phase 6**：Sodium 0.6.13 / Iris 1.8.x GLSL UBO 景物滚动 + Simple Voice Chat | 隔离图形底层与第三方兼容风险，确保每阶段可编译、可进服验证 |

---

## 二、目标工程架构与包结构设计

```text
src/main/
├── java/com/mike5321/appletrain/
│   ├── AppleTrainMod.java                # @Mod 主入口：注册表、网络、事件、配置
│   ├── AppleTrainClient.java             # @Mod(Dist.CLIENT) 客户端入口与状态缓存
│   ├── config/
│   │   ├── ClientConfig.java             # 客户端配置 (ultraPerfMode / disableScreenShake / allowOptionLocks)
│   │   └── ServerConfig.java             # 服务端配置 (enforceRestrictions / forceViewDistance / legacyMapCompat / 玩法默认值)
│   ├── api/
│   │   ├── Role.java / ModRoles.java
│   │   ├── GameMode.java / ModGameModes.java
│   │   ├── MapEffect.java / ModMapEffects.java
│   │   └── event/                        # NeoForge Event 子类 (AllowPlayerDeathEvent 等 6 个扩展事件)
│   ├── registry/                         # 全量 DeferredRegister (Blocks/Items/BE/Entities/Sounds/Particles/DataComponents/Tabs/Args)
│   ├── state/                            # 替代原 15 个 CCA 组件
│   │   ├── ModAttachments.java           # AttachmentType 注册表 (World / Player / WeaponSkin)
│   │   ├── world/                        # GameState / TrainState / MapVariables / BlackoutState / GameTime / AutoStart / RoundEnd
│   │   ├── player/                       # MoodState / ShopState / PoisonState / PsychoState / NoteState / PlayerVars / SkinState
│   │   ├── saved/                        # RoleWeightSavedData (跨局角色权重) + LegacyCcaImporter (可选旧地图迁移)
│   │   └── sync/                         # StateSyncManager + S2C 状态同步 Payloads
│   ├── network/                          # 11 个原游戏 CustomPacketPayload + 同步包注册器 (RegisterPayloadHandlersEvent)
│   ├── game/                             # GameConstants / GameFunctions / Scheduler / 4 GameModes / 5 MapEffects
│   ├── block/ & blockentity/             # 交互方块与方块实体 (移除 self-mixin，用 ClientHooks 分边)
│   ├── item/                             # 武器、工具、饮品、纸条 (重写 IItemExtension.shouldCauseReequipAnimation)
│   ├── entity/                           # Seat / PlayerBody / Firecracker / Grenade / Note
│   ├── command/                          # 10 条 /appletrain:* 指令 + 3 个 ArgumentType
│   ├── event/                            # 服务端/通用 NeoForge 事件监听器 (替代原通用 Mixin)
│   ├── client/
│   │   ├── event/                        # 客户端 NeoForge 事件监听器 (HUD/Tooltip/Fog/FOV/Input/Screen/NameTag/Snow)
│   │   ├── gui/ & screen/                # 6 HUD 图层渲染器 + LimitedInventoryScreen + NoteScreen
│   │   ├── model/                        # 动态皮肤刀/左轮 BakedModelWrapper + 模型层注册
│   │   ├── render/                       # BER (门/车轮/餐盘/汽笛) + ER (尸体/纸条/鞭炮) + HandParticleManager
│   │   ├── particle/                     # 6 种自定义粒子工厂
│   │   └── util/                         # EasingUtil / ClientOptionLocker / BackgroundAmbienceManager / AlwaysVisibleFrustum
│   ├── compat/                           # Phase 6: Sodium/Iris 辅助 + @ForgeVoicechatPlugin
│   ├── mixin/                            # 精简保留的 Core Mixins + 条件插件 (LoadingModList)
│   └── datagen/                          # GatherDataEvent 数据生成器
└── resources/
    ├── META-INF/
    │   ├── neoforge.mods.toml
    │   └── accesstransformer.cfg         # 由 wathe.accesswidener 转换
    ├── appletrain.mixins.json
    ├── assets/appletrain/...             # 从 assets/wathe 迁移并统一替换命名空间
    └── data/appletrain/...               # 标签、战利品表等
```

---

## 三、核心子系统 NeoForge 原生化设计

### 3.1 状态管理与网络同步架构（替代 15 个 CCA 组件）

原版依赖 Cardinal Components API 的 `AutoSyncedComponent`、`ServerTickingComponent`、`ClientTickingComponent`。在 NeoForge 1.21.1 中采用**分层挂载 + 显式同步管线**：

```mermaid
flowchart LR
    subgraph Server["服务端权威状态"]
        WorldAtt["Level Attachment / SavedData (7 世界状态 + 跨局权重)"]
        PlayerAtt["Player Attachment (6 玩家状态 + 皮肤)"]
    end

    subgraph Triggers["同步触发时机"]
        T1["属性变更调用 markDirtyAndSync()"]
        T2["PlayerLoggedInEvent / PlayerChangedDimensionEvent 全量下发"]
        T3["PlayerEvent.StartTracking 同步目标玩家状态"]
        T4["周期校时 (GameTime 400t / GameState 20t)"]
    end

    subgraph Net["NeoForge PacketDistributor"]
        P1["sendToPlayersInDimension (世界级状态)"]
        P2["sendToPlayer (私有状态: Shop/Note/Mood任务/Vars)"]
        P3["sendToPlayersTrackingEntityAndSelf (公开状态: Psycho/Poison/Mood值/Skin)"]
    end

    subgraph Client["客户端本地镜像"]
        ClientCache["ClientLevel / Player Attachment 镜像供 HUD 与渲染器读取"]
    end

    Server --> Triggers --> Net --> Client
```

**逐组件 NeoForge 落地映射**：
- **7 个世界级状态**（挂载于 `ServerLevel` 与 `ClientLevel` 的 `AttachmentType`，自动随 `Level` 持久化）：
  - `GameState`（原 `GameWorldComponent`）：`LevelTickEvent.Post` 驱动服务端主循环、`ClientTickEvent.Post` 驱动客户端 Fade/模式循环。
  - `TrainState`（原 `TrainWorldComponent`）：驱动车速、滚动时钟 `time` 与世界时间锁定。
  - `MapVariablesState`、`BlackoutState`、`GameTimeState`、`AutoStartState`、`RoundEndState`。
- **6 个玩家级状态 + 1 个皮肤状态**（挂载于 `Player` 的 `AttachmentType`，全部不设 `copyOnDeath()` 等价原 `NEVER_COPY`，唯独 `PlayerSkinState` 开启 `copyOnDeath()` 保留玩家所选皮肤）：
  - `PlayerMoodState`、`PlayerShopState`、`PlayerPoisonState`、`PlayerPsychoState`、`PlayerNoteState`、`PlayerVarsState`、`PlayerSkinState`。
  - Tick 统一在 `PlayerTickEvent.Post` 按 `level.isClientSide` 分发，不再需要 CCA 的 Tick 反射注册。
- **1 个跨局权重存储**（原 `ScoreboardRoleSelectorComponent`）：
  - 迁移为绑定 Overworld 的 **`RoleWeightSavedData extends SavedData`**（无需同步给普通客户端，仅管理员执行 `/appletrain:gameSettings weights check` 时查询输出）。

### 3.2 原生配置与调试开关设计（`ModConfigSpec`）

| 配置文件 | 配置键 | 默认值 | 用途 |
|---|---|:-:|---|
| `appletrain-client.toml` | `ultraPerfMode` | `false` | 极速性能模式（锁定视距降为 2 格，关闭景物高视距渲染） |
| `appletrain-client.toml` | `disableScreenShake` | `false` | 禁用列车行驶与迎风镜头震动 |
| `appletrain-client.toml` | `enableClientOptionLocks` | `true` | 是否启用 Gamma=0、视距、云/字幕/自动跳强锁（**开发调试可设 `false`**） |
| `appletrain-server.toml` | `enforceGameplayRestrictions` | `true` | 是否对存活冒险玩家启用禁跳/禁聊/禁 F3/F5/精简背包（通过同步包通知客户端，**调试期一键关闭**） |
| `appletrain-server.toml` | `forceServerViewDistance` | `true` | 是否强制独立服务端视距为 32 格 |
| `appletrain-server.toml` | `allowFreeWeaponSkins` | `true` | 全员右键背包武器切换皮肤（替代原 Datasync 支持者锁） |
| `appletrain-server.toml` | `enableLegacyWatheMapCompat` | `true` | 读档时自动检测并导入原版 `data/cardinal_world_components.dat` 地图坐标配置 |
| `appletrain-server.toml` | `defaultKillerDividend` / `defaultVigilanteDividend` | `5` / `5` | 杀手与义警人数除数默认值 |
| `appletrain-server.toml` | `defaultBackfireChance` / `defaultSecretMurderChance` | `0.2` / `0.1` | 误杀走火率与秘密全员杀手局概率默认值 |

### 3.3 54 个原版 Fabric Mixin 的完整改造清单

这是遵循“**尽量改用 NeoForge 原生事件**”的核心重构蓝图：

#### A. 直接移除（8 个）
| 原 Fabric Mixin | 移除原因与替代方式 |
|---|---|
| `AbstractBlockSettingsMixin` | 直接使用 `BlockBehaviour.Properties.ofFullCopy(Blocks.BARRIER).noCollission()`，同时彻底删除 `BlockSettingsAdditions` 与接口注入 |
| `AbstractBlockInvoker` | 直接调用 `BlockState.useWithoutItem()` / `useItemOn()` |
| `ItemMixin` | 皮肤归属直接写入 `SkinnedItem.inventoryTick()`（自有物品类无需 Mixin 原版 `Item`） |
| `client/ResourceTextureMixin` + `$TextureDataMixin`（2 个） | 防篡改哈希崩溃彩蛋，按需求移除 |
| `client/self/BeveragePlateBlockEntityMixin` | 自有类分边技巧，改由 `BeveragePlateBlockEntity.clientTick` 调用 `ClientParticleHooks` |
| `client/self/NoteItemMixin` | 自有类分边技巧，改由 `NoteItem.use` 在 `level.isClientSide` 调用 `ClientScreenHooks.openNoteScreen()` |
| `client/self/TrimmedBedBlockEntityMixin` | 自有类分边技巧，改由 `TrimmedBedBlockEntity.clientTick` 调用 `ClientParticleHooks` |

#### B. 替换为 NeoForge 1.21.1 原生事件 / 扩展接口（19 个）
| 原 Fabric Mixin | NeoForge 原生替代方案 |
|---|---|
| `ItemEntityMixin`（枪械拾取规则） | `ItemEntityPickupEvent.Pre`（不满足无辜/非丢枪者/未持枪条件时 `setCanPickup(TriState.FALSE)`） |
| `LivingEntityMixin`（持刀击退） | `KnifeItem` 通过 `ItemAttributeModifiers` 或 `ItemAttributeModifierEvent` 添加 `ATTACK_KNOCKBACK +0.5` |
| `ServerPlayerEntityMixin`（禁重生点/全天候睡） | `PlayerSetSpawnEvent`（取消设点） + `CanPlayerSleepEvent`（返回 `null` 允许全天候入睡） |
| `client/AbstractClientPlayerEntityMixin`（中毒 FOV） | `ComputeFovModifierEvent` 乘以 `PoisonUtils.getFovMultiplier(...)` |
| `client/restrictions/ChatHudMixin`（禁聊天） | `RenderGuiLayerEvent.Pre` 取消 `VanillaGuiLayers.CHAT`（受限制开关控制） |
| `client/restrictions/DebugHudMixin`（禁 F3） | `RenderGuiLayerEvent.Pre` 取消 `VanillaGuiLayers.DEBUG_OVERLAY` |
| `client/restrictions/CreativeInventoryScreenMixin` + `client/restrictions/MinecraftClientMixin`（2 个） | `ScreenEvent.Opening`：存活冒险且未黑屏时将 `InventoryScreen`/`CreativeModeInventoryScreen` 替换为 `LimitedInventoryScreen` |
| `client/restrictions/EntityRendererMixin`（杀手红名） | `RenderNameTagEvent` 修改展示文本颜色（旁观/创造可见） |
| `client/restrictions/PlayerEntityRendererMixin`（禁名牌部分） | `RenderNameTagEvent` 设 `setCanRender(TriState.FALSE)`（疯癫皮肤覆写部分归并到精简 Mixin） |
| `client/scenery/BackgroundRendererMixin`（午夜雾色） | `ViewportEvent.ComputeFogColor` |
| `client/scenery/WorldRendererMixin`（暴风雪雾效部分） | `ViewportEvent.RenderFog` 设球形雾 `0~130` / `0~200` |
| `client/scenery/CameraMixin`（迎风旋转抖动部分） | `ViewportEvent.ComputeCameraAngles`（位置微小偏移保留 5 行 `CameraMixin` 或合并处理） |
| `client/scenery/ClientWorldMixin`（雪花生成部分） | `ClientTickEvent.Post` 刷雪花粒子（`BLOCK_MARKER_ITEMS` 仅需极简注册/反射） |
| `client/ui/InGameHudMixin`（HUD 渲染与屏蔽） | `RegisterGuiLayersEvent` 注册 6 个自定义 HUD 层 + 睡眠/黑屏 Fade 层；`RenderGuiLayerEvent.Pre` 取消原版状态栏/经验条/Tab 列表/准星/原版睡眠遮罩（仅自定义快捷栏贴图覆写或整体替换 `HOTBAR` 层） |
| `client/ui/TooltipBackgroundRendererMixin`（金边黑底 Tooltip） | `RenderTooltipEvent.Color` 直接设置 `background` / `borderStart` / `borderEnd` |
| `client/items/ClientPlayerEntityMixin`（吃喝/蓄力不减速） | `MovementInputUpdateEvent` 恢复 `isUsingItem()` 带来的 `0.2f` 移速衰减 |
| `client/items/HeldItemRendererMixin`（忽略枪械 NBT 重举动画部分） | `PistolItem` 直接覆写 NeoForge `IItemExtension.shouldCauseReequipAnimation` 返回 `false` |
| `WatheClient` 原 `ClientPreAttackCallback` | `InputEvent.InteractionKeyMappingTriggered`（监听 `isAttack()`） |

> [!TIP]
> `PlayerEntityMixin` 也可拆解瘦身：攻击拦截与球棒秒杀改用 `AttackEntityEvent`、进食与下毒改用 `LivingEntityUseItemEvent.Finish`、睡眠毒发计时与取消改用 `CanPlayerSleepEvent` + `PlayerWakeUpEvent`、冲刺体力消耗与恢复改用 `PlayerTickEvent.Pre`；`PlayerEntityMixin` 最终只保留极轻量的 `getSpeed()`、`canEat()` 与 `canContinueSleeping`（防止白昼自动醒来）。

#### C. MVP 阶段精简保留的 Core Mixins（约 14~16 个，全部无直接等效事件）
1. **通用层（6 个）**：
   - `EntityMixin`（对局内玩家间 `canCollideWith` 实体碰撞）
   - `HungerManagerMixin`（锁定 `foodLevel=20, saturation=0`）
   - `ItemStackMixin`（冒险模式允许 `AdventureUsable` 方块交互）
   - `PlayerEntityMixin`（仅保留自定义移速、随时允许进食、阻止白天自动醒来）
   - `PlayerInventoryMixin` + `ServerGamePacketListenerImplMixin`（疯癫模式锁定主手球棒，禁止滚轮/快捷键切槽）
   - `DedicatedPlayerListMixin`（按 `ServerConfig.forceServerViewDistance` 锁定服务端视距 32）
2. **客户端层（约 9 个，全部正确声明在 `client` 段，修正原版 `LivingEntityRendererMixin` 误放 common 的 Bug）**：
   - `SceneryLevelRendererMixin` + `LevelRendererSceneryMixin`（原版窗外景物循环滚动、`AlwaysVisibleFrustum`、隐藏天空；同时与直觉轮廓色合并）
   - `TrueDarknessLightTextureMixin`（真黑暗光图 + 直觉夜视平滑插值）
   - `MinecraftInstinctMixin`（直觉高亮 `shouldEntityAppearGlowing` + 疯癫切槽拦截 + 禁枪械右键重置举起进度）
   - `KeyMappingRestrictionMixin` + `KeyboardRestrictionMixin` + `OptionsPerspectiveMixin` + `SleepingChatScreenMixin`（受配置开关控制的禁跳/禁聊/禁 F3/禁 F5 强制第一人称/睡眠禁打字）
   - `EntityRenderDispatcherBodyMixin`（`PlayerBodyEntity` 按宽/细手臂动态分发渲染器）
   - `PlayerPsychoSkinMixin` + `LivingEntityPsychoFeatureMixin`（疯癫皮肤与隐藏盔甲/披风层）
   - `BipedGunPoseMixin` + `HeldItemPsychosisMixin` + `ItemInHandVfxMixin`（持枪姿势、隐藏纸条与精神错乱手持物幻觉、手部第一人称粒子与第三人称枪口矩阵采样）
   - `GameRendererOutlineMixin`（冒险模式 `AdventureUsable` 显示方块选框）

#### D. Phase 6 专属（7 个，仅检测到 `sodium` 加载时由 `ModMixinPlugin` 启用）
- `DefaultChunkRendererMixin`、`DefaultShaderInterfaceMixin`、`OcclusionCullerMixin`、`RenderSectionManagerMixin`、`ShaderLoaderMixin`、`SodiumShaderMixin`、`SodiumTransformerMixin`（对应 NeoForge 1.21.1 版 Sodium 0.6.13 + Iris 1.8.8+）。

---

## 四、分阶段实施路线图（7 个里程碑）

```mermaid
flowchart LR
    P0["Phase 0<br/>脚手架与配置"] --> P1["Phase 1<br/>注册与资源迁移"]
    P1 --> P2["Phase 2<br/>状态同步与指令"]
    P2 --> P3["Phase 3<br/>玩法与事件闭环"]
    P3 --> P4["Phase 4<br/>渲染 UI 与景物滚动"]
    P4 --> P5["Phase 5<br/>MVP 联机验收"]
    P5 --> P6["Phase 6<br/>Sodium/Iris + 语音"]
```

### Phase 0：NeoForge 1.21.1 工程脚手架与构建基线（预计 0.5 天）
- **任务清单**：
  1. 在 [AppleTrain2](file:///home/antigravity/Mike5321-working/AppleTrain2) 初始化标准 **NeoForge 1.21.1 + ModDevGradle (`net.neoforged.moddev`)** 工程（Gradle 8.x，Java 21，ParChment 可选映射辅助参数名）。
  2. 编写 `META-INF/neoforge.mods.toml`、`appletrain.mixins.json`、`ModMixinPlugin`（改用 `FMLLoader.getLoadingModList().getModFileById("sodium")`）与 `META-INF/accesstransformer.cfg`（将原 `wathe.accesswidener` 16 条精确翻译为 MojMap AT 语法）。
  3. 搭建 `AppleTrainMod`、`AppleTrainClient`、`ClientConfig`、`ServerConfig`（注册 `IConfigScreenFactory` 自动生成配置界面）。
  4. 内联编写 4 个替代 Ratatouille 的轻量基础类（`EasingUtil`、`TooltipTextUtil`、`ClientOptionLocker`、`BackgroundAmbienceManager`）。
- **验收标准**：`./gradlew build`、`runClient`、`runServer` 均无报错启动，客户端 Mods 列表可见新 Mod 与原生配置界面。

### Phase 1：内容注册表、方块/物品/实体与资源迁移（预计 1.5~2 天）
- **任务清单**：
  1. 用 `DeferredRegister` 完整迁移全部静态内容：
     - `ModDataComponents`（`OWNER`、`POISONER`、`USED`）
     - `ModSounds`（34 音效 + `VENT_SHAFT` SoundType）
     - `ModParticles`（6 种 `SimpleParticleType`）
     - `ModBlocks`（205 方块 + 全部方块子类与属性枚举，包含 `BlockSetType` 与可燃属性 `BlockBehaviour`/NeoForge 火焰钩子）
     - `ModItems`（22 物品 + 3 个 `CreativeModeTab`）
     - `ModBlockEntities`（14 方块实体，**移除 3 个 self-mixin**）
     - `ModEntities`（5 实体 + `EntityAttributeCreationEvent` 注册 `PlayerBodyEntity` 属性）
     - `ModArgumentTypes`（3 个自定义命令参数类型）
  2. **资源批处理迁移**：将 `src/main/resources` 与 `src/main/generated` 下的纹理、模型、blockstates、音效、粒子、语言文件、战利品表、标签迁移至新 Mod ID 命名空间（并重构 `GatherDataEvent` Datagen 供后续扩展使用）。
  3. **可选旧地图别名**：为所有方块/物品/方块实体注册 `wathe:<path>` 与 `trainmurdermystery:<path>` 的 `DeferredRegister.addAlias`。
- **验收标准**：进入创造模式测试世界，3 个创造栏全部 205 方块 / 22 物品图标、模型、材质、音效、门/床/餐盘/通风口/座椅/汽笛基础交互正常，无紫黑块与日志缺失报错。

### Phase 2：状态管理层、网络通信与命令系统（预计 1.5~2 天）
- **任务清单**：
  1. 实现 `ModAttachments` 与全部 7 世界状态 + 6 玩家状态 + 1 玩家武器皮肤状态 + `RoleWeightSavedData`。
  2. 实现 `StateSyncManager` 与 S2C 同步包，通过 `RegisterPayloadHandlersEvent` 注册全部 **11 个玩法 Payload + 状态同步 Payloads**，挂载进服/切维/追踪同步钩子。
  3. 编写可选的 `LegacyCcaImporter`（若 `enableLegacyWatheMapCompat = true` 且世界存在 `data/cardinal_world_components.dat`，首次加载自动导入 `MapVariables` 坐标与预设区域）。
  4. 迁移 `Scheduler`（挂 `ServerTickEvent.Post`）与全部 10 条 `/appletrain:*` 指令，**移除所有 `executeSupporterCommand` 与硬编码 UUID 校验**，统一改用 `source.hasPermission(2)`。
- **验收标准**：单人及联机测试 `/appletrain:mapVariables`、`/appletrain:gameSettings`、`/appletrain:setVisual`、`/appletrain:setMoney`、`/appletrain:setTimer`，验证服务端修改能实时同步到所有客户端并在重启世界后持久化不丢失。

### Phase 3：核心玩法引擎与 NeoForge 原生事件迁移（预计 2 天）
- **任务清单**：
  1. 迁移 `api/*`（`Role`、`GameMode`、`MapEffect` 及 6 个改写为 NeoForge `Event` 子类的扩展事件）和 `game/*`（`GameConstants`、`GameFunctions`、4 种游戏模式、5 种地图氛围）。
  2. 编写服务端/通用事件处理器（`GameplayEventHandler`），落实前述 19 项中的通用/服务端事件替代（攻击/球棒秒杀、进食与下毒、枪械拾取限制、睡眠与蝎子毒发、冲刺体力、属性修饰符等），并补齐 6 个精简通用 Mixin。
  3. 完成全套玩法道具闭环：左轮（15 格射线、误杀掉枪、递增走火反杀）、德林杰（击杀自动装弹）、小刀（蓄力刺杀 + 击退）、手雷、鞭炮、毒药瓶、蝎子、撬锁器（开锁/卡门）、撬棍（破门）、裹尸袋、纸条、疯癫模式、全车停电、列车热克隆重置。
- **验收标准**：使用测试地图或 `The Harpy Express.zip` 完整跑通 `murder`、`secret_murder`、`loose_ends`、`discovery` 四种模式从开局→任务→商店购买→击杀/投毒/停电/疯癫→胜负结算→地图自动重置的完整逻辑链路。

### Phase 4：客户端渲染、UI 系统与原版列车景物滚动（预计 2~2.5 天）
- **任务清单**：
  1. **原生客户端事件层**：实现 Tooltip 配色（`RenderTooltipEvent.Color`）、中毒 FOV 脉动（`ComputeFovModifierEvent`）、暴风雪雾效与午夜雾色（`ViewportEvent.RenderFog` / `ComputeFogColor`）、相机风噪抖动（`ViewportEvent.ComputeCameraAngles`）、露天雪花（`ClientTickEvent.Post`）、名牌隐藏/变色（`RenderNameTagEvent`）、自定义库存界面拦截（`ScreenEvent.Opening`）、HUD 图层注册与原版 HUD 屏蔽（`RegisterGuiLayersEvent` / `RenderGuiLayerEvent.Pre`）、左键开枪输入拦截（`InputEvent.InteractionKeyMappingTriggered`）。
  2. **自定义界面与 HUD**：迁移 `LimitedInventoryScreen`（含 12 格杀手商店）、`NoteScreen`、以及 6 个 HUD 渲染器（心情与任务列表、角色名、开局/结算动画、金币栏、倒计时、大厅人数、动态准星）。
  3. **模型与渲染器**：
     - 迁移刀（4 皮肤）与左轮（6 皮肤）动态模型，改用 NeoForge `ModelEvent.RegisterAdditional` + `ModelEvent.ModifyBakingResult` + `BakedModelWrapper`（支持 `DEFAULT` / `IN_HAND` 形态切换）。
     - 迁移 4 个 BER（门动画、旋转车轮、餐盘物品、汽笛链条）与 4 个 ER（腐烂露骸骨尸体、纸条、鞭炮、手雷）及第一人称 `HandParticleManager` + 第三人称枪口粒子。
  4. **原版列车景物无限循环滚动**：迁移 `SceneryLevelRendererMixin`（适配 MojMap `LevelRenderer.renderSectionLayer` + `AlwaysVisibleFrustum` + `chunkOffset` 动态偏移）、`TrueDarknessLightTextureMixin`（真黑暗 + `Left Alt` 直觉夜视与轮廓高亮）及客户端限制 Mixins（全部接入 `ClientConfig`/`ServerConfig` 开关）。
- **验收标准**：关闭 Sodium 在原版渲染下，列车 130 km/h 行驶时窗外雪原无缝循环滚动、暴风雪/相机震动/环境音切换正常、停电真黑暗与直觉透视正常、武器换肤与枪口闪光正常、尸体按时腐烂露骸骨且低心情时渐隐。

### Phase 5：MVP 联机端到端验收与稳定性打磨（预计 1 天）
- **任务清单**：
  1. 启动 **1 个独立服务端 (`runServer`) + 2~3 个客户端 (`runClient`)** 进行完整联机测试。
  2. 重点核查服务端专有崩溃风险（确保无任何 `net.minecraft.client.*` 类泄漏到服务端路径——尤其验证原版 `LivingEntityRendererMixin` 已挪至 `client` 段）。
  3. 逐项验证边界场景：中途掉线重连状态同步、疯癫状态下切槽/防击杀护甲、秘密全员杀手模式假队友高亮、热重置时区块未加载自动重试、调试配置开关动态启停限制。
- **验收标准**：独立服务端 + 多客户端连续完成 3 局完整对局无崩溃、无状态不同步、无内存/粒子泄漏。

### Phase 6：生态扩展 —— Sodium/Iris 兼容与 Simple Voice Chat（预计 1.5~2 天）
- **任务清单**：
  1. **Sodium 0.6.13 + Iris 1.8.x（NeoForge 1.21.1）接入**：
     - 在 `build.gradle` 引入 Modrinth Maven 的 `sodium:mc1.21.1-0.6.13-neoforge`、`iris:1.8.8+1.21.1-neoforge` 及 `glsl-transformer` 作为编译/运行时可选依赖。
     - 启用 `ModMixinPlugin` 的条件互斥逻辑（检测到 `sodium` 时禁用 `SceneryLevelRendererMixin`，启用 7 个 `mixin.compat.sodium.*`）。
     - 逐一核对 NeoForge 版 Sodium/Iris 的 `DefaultChunkRenderer`、`DefaultShaderInterface`、`RenderSectionManager`、`OcclusionCuller`、`ShaderLoader`、`SodiumShader`、`SodiumTransformer` 方法签名与 `ubo_SectionOffsets` 绑定槽位。
  2. **Simple Voice Chat 2.6.x 联动**：
     - 引入 `voicechat-api:2.6.0` 与运行时 `simple-voice-chat:neoforge-1.21.1-2.6.x`。
     - 给 `TrainVoicePlugin` 添加 `@ForgeVoicechatPlugin` 注解（替代 Fabric entrypoint），验证死亡自动加入隐藏 `"Train Spectators"` 分组与新局移出逻辑。
- **验收标准**：在「纯原版」「装 Sodium」「装 Sodium + Iris 开光影」「装 Simple Voice Chat」4 种客户端组合下均能正常启动、窗外景物平滑滚动、观战语音隔离生效。

---

## 五、高风险点与学习避坑清单

1. **Yarn → MojMap 与 `LevelRenderer` 签名差异**：
   - 原版 `SceneryWorldRendererMixin` 注入的是 `WorldRenderer.renderLayer` 与匿名/合成方法 `method_52816`（视锥体设置）。在 NeoForge 1.21.1 MojMap 中，对应方法是 `LevelRenderer.renderSectionLayer` 和 `LevelRenderer.prepareCullFrustum`，且 NeoForge 自身对 `LevelRenderer` 有补丁，编写 Mixin 时必须对照反编译后的 NeoForge 1.21.1 源码精确核对字节码注入点。
2. **原生 `RegisterGuiLayersEvent` 与原版睡眠/淡入淡出遮罩层级**：
   - 原版 `InGameHudMixin` 把睡眠紫黑遮罩移到 HUD 之下、把游戏开局/结束黑屏遮罩放在最顶层；迁移到 NeoForge `RegisterGuiLayersEvent` 时需注意 `registerBelow` / `registerAbove` 的相对层级顺序，避免黑屏 Fade 盖不住商店或角色文字。
3. **客户端缓存空指针保护**：
   - 原代码 `WatheClient.gameComponent` / `trainComponent` / `moodComponent` 依赖 `START_WORLD_TICK` 缓存，在玩家刚进服前几帧（或切换世界瞬间）容易出现 `null`。移植时统一封装带空检查的 `ClientStateCache` 访问方法，彻底杜绝进服瞬间 NPE。
4. **物理分边（Dedicated Server Safety）**：
   - 所有 Item/Block/BlockEntity/Payload 内部禁止直接 `import net.minecraft.client.*`（NeoForge 对服务端加载客户端类比 Fabric 开发环境更敏感），所有客户端回调统一通过独立的 `ClientHooks` 类转发。
5. **用新 Mod ID 测试原版地图 `The Harpy Express.zip` 的小技巧**：
   - 只要 Phase 1 保留了 `wathe:` 与 `trainmurdermystery:` 的 `DeferredRegister.addAlias`，且 Phase 2 实现了 `LegacyCcaImporter` 读取 `data/cardinal_world_components.dat`，就可以直接把原版地图解压到 `run/saves/` 中，用全新的 Mod ID 完整体验原版列车地图，省去从零搭建测试地图的巨大时间成本！

---

> 如你确认这份计划（以及希望采用的最终 Mod ID，例如 `appletrain`），我们可以直接按 **Phase 0** 开始在 [AppleTrain2](file:///home/antigravity/Mike5321-working/AppleTrain2) 仓库里搭建 NeoForge 1.21.1 工程脚手架，或先将这份计划文档一并归档提交到仓库中。
