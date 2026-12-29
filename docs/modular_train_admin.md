# 模块化列车管理员手册

适用 Minecraft 1.21.1、NeoForge 21.1 和 Java 21。服务端和客户端应使用同一构建，网络协议为 3，旧客户端需要同步升级。客车、工地和窗景均由 AppleTrain 提供。Sodium 与 Iris 是客户端可选项。先在备份或新存档中熟悉操作。

- [阶段 7–13 的测试场景、实测数据和限制](modular_train_validation.md)
- [阶段 14–19 的专用服记录与实机截图](modular_train_journey_validation.md)
- [K 建图](#用-k-建图) · [接驳与能源](#双线接驳与能源) · [交战与维修](#交战与维修) · [外部设备与空邮](#外部设备与空邮) · [Y 玩家造车](#用-y-造车与试跑)
- [阶段计划和设计依据](modular_train_work_plan.md)

## 在空白世界跑第一趟车

所有 `/appletrain:train` 命令需要 OP 等级 2。玩家另有 `/appletrain:yard` 入口，造车资格由管理员授予。聊天栏输入时带斜杠，服务端控制台省去斜杠。每次只启动一项任务。生成、预检、拼车和回收会跨多个 tick 完成，看到完成提示或用 `status` 确认后再执行下一组。

1. 找一片空地。演示工地在 `appletrain:workshop`，拼车在主世界。以下坐标适合超平坦新世界。主世界须空出 X=0…83、Y=98…104、Z=60…68 的车体，以及 X=−12…99、Y=100…105、Z=54…59 的站台。普通景物仅在客户端显示，周围也应留出视野。
2. 创建演示原作。第一组坐标是工地最小角，第二组是主世界车头地板中心。原作总范围是 136×20×159，重复创建不会覆盖同名方案或原作。

```mcfunction
/appletrain:train demo create 0 80 0 0 100 64
```

3. 收到创建完成提示后检查。输出会列出每个位置的所有候选和最终抽取，包含尺寸、基准、出生点、房间数、最短及最长长度和最长车尾。检查不会在主世界铺车。

```mcfunction
/appletrain:train check demo 42
```

4. 检查通过后启动预览。等到“列车就绪”，再使用 `board 2` 进入第二节，检查通道、门锁、餐盘和车窗。预览时也能调速。离开后用 `retract` 收回。

```mcfunction
/appletrain:train preview demo 42
/appletrain:train board 2
/appletrain:train leave
/appletrain:train retract
```

5. 等待运行区空闲，再独立发车。不指定种子时，服务端会重新抽取并把种子写入记录。`run` 准备完停在原地，正速度才发车。下面每条调速命令之间留几秒观察。乘客可以自行走动和使用真实的座椅、餐盘、客房门。靠近吧凳或沙发至 1.5 格内，空手右键坐下，按潜行键起身。管理员可用 `/execute as 玩家名 at @s run appletrain:train board 2` 代乘客上车，离车时同样代执行 `leave`。普通玩家不需要工地权限。

```mcfunction
/appletrain:train run demo 42
/appletrain:train board 2
/appletrain:train speed 72
/appletrain:train speed 0
/appletrain:train status
/appletrain:train speed 36
```

6. 观察里程和车窗。1 格按 1 米计算，每个游戏 tick 行驶“公里时速 ÷ 72”格。速度范围为 0–360 km/h。车轮、窗景和里程表共用服务端确认的行程。行驶时车旁客户端在相邻采样之间插值，正常间隔最多 2 tick。网络卡顿时画面会等下一个读数。停车立即对齐位置，续行不会重置里程或改编组。到站和终点前最后 24 格自动减速。
7. 到 548 米等到状态为 `OPEN`，再从北侧下车。站台木桶在 `5 101 56`，内有一颗苹果。站台或门口有玩家、掉落物时不能发车。车上或站区仍有离线乘客时也会等待。所有人回车、取回物品后再次执行 `speed 36`，车门关闭、回收站台，最后停在 560 米。
8. 使用过 `board` 的人可以用 `leave` 返回上车前的位置。其他人经管理通道或由管理员送至空地。确认车内、车顶和站台都无人后再结束。

```mcfunction
/appletrain:train leave
/appletrain:train end
/appletrain:train status
```

预览用 `retract`，独立运行用 `end`，对局用 `/appletrain:stop`。这些入口共用一个主世界运行区。预览、独立运行不会切换对局选图，不分配角色、清背包或开计时器。控制台看到“已请求回收”后要等状态变为“运行区空闲”。

## 改造一节车厢

在主世界执行以下命令。进入工地会保存原维度、位置和朝向。工地入口在 `−8 81 −8`，四周有一小块平台。建造维度没有地形，建议用创造模式飞行。进入不会自动更改游戏模式。

```mcfunction
/appletrain:train workshop enter
/appletrain:train tool
/appletrain:train car info coach
```

默认演示车的原作与副本对应关系如下。工地世界与主世界的坐标分别计算。

| 模板 | 工地最小角 | 长×高×宽 | 主世界 X 范围 | 北侧外门 X |
| --- | --- | --- | --- | --- |
| engine | 0 80 0 | 16×7×9 | 0…15 | 5 |
| coach | 20 80 0 | 24×7×9 | 16…39 和 60…83 | 21 和 65 |
| dining | 48 80 0 | 20×7×9 | 40…59 | 45 |

要改客房或餐盘，直接编辑工地里的 `coach`。下一趟车会重读建筑，当前车保持不变。原锁名为 A，第二节和第四节的门分别变为“02 厢 A”和“04 厢 A”。同一节相同原锁名共用同一把钥匙。无锁门和站台外门不参与房间分配。

### 录入自己的车厢

- 手持控制器右键第一角，移动准星观察框线，再右键第二角锁定。反向、跨区块选择都包括两个角。潜行右键取消。每位管理员的选区独立，离线后需要重选。
- 假设新车厢命名为 `sleeper`，框选后执行 `/appletrain:train car save sleeper`。若已有登记，重新框选后用 `car update sleeper`。更新会保留原有标记的工地位置，标记落在新框外时检查会给出坐标。
- 执行 `car anchor sleeper` 后用控制器点选走廊地板。默认对齐最低非空气方块，包含车轮。演示车最低 Y=80，地板 Y=82，拼车高度 100。按最低点对齐时地板在 102，按地板对齐时车轮在 98。用 `car clearAnchor sleeper` 恢复默认。
- 执行 `car spawn sleeper` 后依次点选站立处的地板，记录上方一格与当前朝向。需有稳固的地板和两格净空，潜行右键结束。用 `car info sleeper` 查阅局部坐标，`car removeSpawn sleeper 1` 删除第一项。
- 标记同名时更新原标记。两位管理员同时改动同一个模板，后提交的人需要重新进入标记模式。模板名、方案名、线路名、标记名使用小写字母、数字、下划线、点和短横线，长度 1–48，首字符不能是点或短横线。
- 从车头沿 +X 紧贴排列，Z 最小值等于中心线减去宽度的一半向下取整。基准只决定高度。相邻节端面至少要有一组对齐的可站立开口。请检查通道是否贯通整节车厢，尤其不要把空气多框到两端。

每次标记命令后都要手持控制器点选方块。下面登记一盏灯和一个向北开的侧门。末尾三个数依次是宽度、高度和净空，单位为格。

```mcfunction
/appletrain:train car mark sleeper lamp device down 1 1 0
/appletrain:train car mark sleeper right side north 1 2 3
/appletrain:train car info sleeper
/appletrain:train workshop leave
```

端口和设备的标记用途有 `front`（west）、`rear`（east）、`side`（north 或 south）、`roof`（up）、`device`、`window`、`decoration`。门洞宽高 1–32，净空 0–32。使用 `car unmark sleeper lamp` 删除设备标记。标记为后续载具和设备保留，当前开站台门仍需实际的 AppleTrain 列车外门。

演示车还在贯通走廊的两端登记了 `end_window`。它只在整列车向外敞开的端口补上玻璃。中间的接缝保持畅通，工地原作不动。自建客车需要这个功能时，用 `car mark sleeper rear_glass end_window east 1 3 0` 点选车尾最外一格地板。车头端改用 `west`，另起标记名。宽度沿 +Z 计算，高度从地板上方算起，至少 2 格，净空参数固定填 0。整个窗洞须为空气且没有出生点。用 `car unmark sleeper rear_glass` 可取消。

离开工地时先检查原落脚处，再找附近可站立方块、大厅和主世界出生点。极端情况下在主世界出生点上方的空地放置应急落脚石。工地里失去 OP 权限会被送回安全位置。

## 多套方案和候选池

以下示例只依赖演示原作。在运行区空闲时逐组执行。位置从 1 开始，按顺序追加，重复设置同一位会替换这一位。候选池用空格分隔，每个位置独立、等概率抽一次。相同模板可在不同位置重复。

```mcfunction
/appletrain:train plan create map1 0 100 64
/appletrain:train slot set map1 1 fixed engine
/appletrain:train slot set map1 2 pool coach dining
/appletrain:train slot set map1 3 fixed dining
/appletrain:train slot set map1 4 fixed coach
/appletrain:train plan route map1 snow_line
/appletrain:train plan info map1
/appletrain:train check map1 42
```

按上面的顺序，种子 42 抽到 `engine coach dining coach`，共 84 格，车尾 X=83。种子 0 抽到 `engine dining dining coach`，共 80 格，车尾 X=79。用 `preview map1 0` 可试走短编组，离开后执行 `retract`。已做好卧铺时，可用 `slot set map1 2 pool coach sleeper` 替换第二位。即使没抽到卧铺，预检也会检查它与两端车厢的连接和最长占地。更改编组后要重新检查活动边界、站台和周围的空地。

- `plan copy map1 short` 另存一份。它与原方案共用模板，改位置和起点互不影响。
- `slot move short 3 2` 将第三位移到第二位。`slot remove short 4` 删除第四位，后续位置自动前移。
- `plan origin short 0 160 64` 更换主世界拼车点。`plan clearRoute short` 移除线路，只保留实体列车。
- `car list`、`scenery list`、`plan list`、`route list` 分别列出登记项，把 `list` 换为 `info 名称` 可查详细信息。
- `car refs coach` 与 `scenery refs snow` 可查引用。删除登记使用相应类别的 `delete 名称`。先解除选图、编组或线路引用，删除模板登记会保留原建筑。要保留副本以便回退，可先复制方案再改编组。

## 建造线路

### 登记景物

面向车头（−X）时，左侧在 +Z，右侧在 −Z。和车厢一样用控制器框选，局部坐标从选框最小角算起。沿线从选区的高 X 端进入、低 X 端离开。车头行驶里程为 s，片段结束里程为 e，则片段局部 X=0 显示在车头后方 s−e 格。玩家走动只改变视角。

以新建一段右侧路牌为例。工地上搭好长 32、高 8、宽 2 的片段，选好两个角后执行

```mcfunction
/appletrain:train scenery save my_signs layers
/appletrain:train scenery configure my_signs right 4 10 open open
/appletrain:train scenery info my_signs
```

`configure` 参数依次为名称、层、地板基准 Y、轨道中心 Z、入口和出口。基准和中心都是相对选框的偏移，可以落在框外。上例的路牌覆盖相对 Z=−10…−9。入口和出口是自定义接缝名。隧道入口可以用 `open bore`，内部用 `bore bore`，出口用 `bore open`。

| 用法 | 创建和后续设置 |
| --- | --- |
| 分层 | `scenery save 名称 layers`，再配置为 `track`、`left`、`right`、`far_left`、`far_right`。默认 `track`。 |
| 完整切片 | `scenery save 名称 slice`，再用 `configure` 设置 `slice` 和基准。可与单独的路基层组合。 |
| 站台 | 先定好 `slice` 的基准，再执行 `scenery station 名称 停车线 north` 或 `south`。重新执行 `configure` 会清除停车和开门设置。 |
| 修改 | 直接改原建筑，下趟会更新。更改选区时重新框选后用 `scenery update 名称`。用 `scenery mark` 登记静态装饰挂点，参数和 `car mark` 相同。 |

同一段各层用 `+` 相连，长度、入口和出口要一致，各层的实体方块应错开。`check 方案` 会在同一对图层首次重叠时列出两处工地坐标，随机线路也会检查未抽中的候选。刻意埋入雪地的柱脚可以保留，看到闪烁的表面时请移开重叠的方块。切片占用普通景物层，只能额外叠加 `track`。背景没有碰撞，不能用它承重。树叶、玻璃、雪和普通方块模型使用客户端资源包。特殊渲染器、动态机械、实体和容器内容不会随窗景发送。检查报告中若出现仅显示静态外观的提示，请核对列出的方块。

### 三条线路示例

默认 `demo` 已绑定固定线路 `snow_line`。下表从车头看，不同车窗之间相差各自到车头的距离。

| 行程（米） | 片段 |
| --- | --- |
| 0–128 | 四次 `snow+signs` |
| 128–160 | `tunnel_in` |
| 160–288 | 两次 `tunnel` |
| 288–320 | `tunnel_out` |
| 320–448 | 两次 `forest` |
| 448–560 | `station_track+station`。停车线在局部 X=12，故车头停在 560−12=548 米 |

以下命令创建可循环的观光线与随机线。先用 `route check` 查接缝，再对绑定后的方案执行 `check` 查实际建筑、净空和站台。检查任务之间须等前一项完成。

```mcfunction
/appletrain:train route create winter infinite
/appletrain:train route append winter snow+signs forest
/appletrain:train route check winter
/appletrain:train plan copy demo loop
/appletrain:train plan route loop winter
/appletrain:train check loop 42
```

```mcfunction
/appletrain:train route create varied random
/appletrain:train route append varied snow+signs forest|snow tunnel_in tunnel tunnel_out forest|snow+signs
/appletrain:train route check varied
/appletrain:train plan copy map1 choices
/appletrain:train plan route choices varied
/appletrain:train check choices 42
```

固定线路创建时填 `fixed`，按空格逐段排列。无限线路 `infinite` 还要求尾段能接回首段。仅 `random` 可用 `|` 分隔同一位置的备选项。服务端在发车前对所有相邻接缝做检查，然后在能接上的候选中一次抽定整条线路。使用 `route clear 名称` 清空片段后可以重新 `append`。修改已引用的线路会影响下次发车。

### 停靠条件和下车

以站台 `station` 为例，工地最小角为 `0 80 108`，尺寸 112×6×6。相同设置可用 `scenery configure station slice 0 10 open open` 和 `scenery station station 12 north` 重设。站台地板与车厢地板同高。边沿应紧贴车体最外侧，停车线之后的长度要容纳最长编组。每种可能的抽取至少要有一扇有效的侧门，门朝站台，门内外都要有地板和两格净空。

1. 距停车点不到 144 格时服务端提前查站区。背景只供观看。不要在预留站区放箱子或搭接其他建筑。
2. 停稳后先生成真实站台（`BUILDING`），核对侧门和落脚点，等待车旁客户端加载并确认（`WAITING`）。此时不能手动掰开受控外门。
3. 收到“站台可通行”（`OPEN`）才下车。普通地形、隧道和森林始终没有实体副本。站台上的容器来自本趟快照，拿走物品不会改掉原作。离站前带走要保留的物品，站台与车内容器的临时改动会随副本一起收回。
4. 回车后执行 `speed 36`。系统确认站台、门口和离线名单安全后关门，待站台回收完成（`LEAVING`）才恢复行驶。固定和随机线路到终点后只能结束或收回。

## 用同一方案开推理局

以下例子使用主世界地面顶面 Y=−60、车头地板 Y=100 的超平坦存档。其他世界先替换坐标。请确保大厅返回点有安全地面，活动边界包含所有候选和站台。对局模式会按原规则处理参赛者背包，试车请用 `preview` 或 `run`。

```mcfunction
/appletrain:mapVariables set spawnPosition -4.5 -60 4.5 0 0
/appletrain:mapVariables set readyArea 0 -61 0 6 -55 6
/appletrain:mapVariables set playArea -20 94 48 110 115 78
/appletrain:mapVariables set spectatorSpawnPosition 11.5 101 64.5 0 0
/appletrain:train select demo
```

让参加者以冒险模式站在准备区，例如 `2.5 -60 2.5`，再执行

```mcfunction
/appletrain:start appletrain:discovery appletrain:harpy_express_day 5
```

- `discovery` 至少 1 人，`loose_ends` 至少 2 人，`murder` 与 `secret_murder` 至少 6 人。保留原有暗杀模式抽取规则。夜间用 `appletrain:harpy_express_night`。最后一个参数为分钟。
- 右键大厅汽笛或使用 `/appletrain:gameSettings set autoStart 10` 也走同一发车流程。用 `/appletrain:gameSettings set autoStart 0` 关闭自动倒计时。独立运行占用场地期间不能开局。
- 完成拼车后再次检查准备人数和安全出生点。标记点不足时再用本节相邻空位。仍不足会撤回。没有标记不能开局。上车后分配角色和真实客房，按房间轮流共住。无房间时跳过对应钥匙和信件。默认发车速度为 130 km/h。淡入期间等待乘客上车，正式开局后再用 `speed` 调整。重设视觉效果不会重新发钥匙或改变编组。哈比列车预设下，可用 `/appletrain:setVisual time day`、`sundown`、`night` 切换参赛者视野中的昼夜，主世界时钟保持独立。
- 正常结束用 `/appletrain:stop`，强停用 `/appletrain:stop force`。等参赛者与旁观者离场、回收完成后可换方案。退出对局时已离线的玩家在下次连接时处理。工地管理员和活动区外的无关玩家不参与结算。
- `/appletrain:train unselect` 让下一局使用原有整图复制与出生规则。旧地图仍要配置自己的大厅、活动区和备份区域。已选模块化方案预检失败时会直接报错，不会执行旧地图复制。

## 用 K 建图

管理员按 K、手持列车控制器右键空气，或执行 `/appletrain:train editor`。按下面六步使用五个页面。小窗口的导航栏在上方，内容可用滚轮查看。

1. 在模板库筛选类型，选中 `dining` 检查尺寸、侧视图与引用。定位原作会进入管理员工地。复制登记会沿用同一片原建筑，想独立改建请先在空地建好另一份实体并重选范围。玩家车厢显示的是已审核副本，只读。
2. 在组件页选择标记类型，手持控制器右键工地目标。地板基准取该方块本身，出生点取它上方的脚部位置。图中的编号对应列表顺序，橙框表示接点，蓝框表示向外净空。潜行右键取消。保存登记和修改原建筑会影响共用它的后续组装。
3. 在编组页新建 `map1`，填车头地板中心 `0 100 64`。先加 `engine dining coach coach`，把第二节拖到第三位。选中第二位可加 `dining` 做候选。锁住固定位置后，拖动和插删都不能跨过它。命令 `slot lock map1 2` 每次切换第二位锁定状态。
4. 选择 `snow_line`，拖动里程查看首尾所在段。检查所有候选的长度上下限、出生点和房间数。预览时可指定某一位抽中哪个候选，实际发车仍使用种子。
5. 在发布页点车号，再点“#车号 接缝”只检查本节和前后相邻位置的所有候选。端面高差、出生点、标记等报错可点“定位错误”回到原作。用控制器改了基准或标记后，核对变化并点“重读原作”。局部检查不检查整列、场地或线路。
6. 点“检查全部”，试车、上车走过接缝。离开乘客区、收回预览再发布。编组和线路草稿按管理员分别保存，其他人已改版时可以重新载入或另存。恢复上一个发布版会先放进草稿，复核后再发布。正在运行的列车保持原编组。

[建图、试走和两人编辑冲突的截图](modular_train_journey_validation.md)

## 双线接驳与能源

先建好本手册开头的演示车，结束原行程。在工地空出从 (0, 80, 168) 起的新区域，执行一次扩展。旧存档的原建筑会保留。若缺少下述设备、门和车顶接点，请在空白世界用新版重建样例后对照补齐。

```mcfunction
/appletrain:train demo expand 0 80 168 0 100 64
/appletrain:train run express 42
/appletrain:train speed 130
/appletrain:train side start 1
/appletrain:train side status
```

扩展会登记 `express`、`freight` 和 `parallel`。主车运行在无站双线循环，车头朝西，餐车北门接货车南门。演示的主门为 (45, 101, 60)，对门为 (45, 101, 56)。在整条并行区的北侧为副车留出空间，包括前后进出距离。定长线路剩余需至少 768 米，副车最长 112 米。途经站台、隧道侵入副线、桥位有障碍时请先改线或清障。

1. `side start 1` 故意错开一格。等到 `MATCHED` 再请求 `side dock`，对齐检查会拒绝。执行 `side align`，再次同速且门差归零后 `side dock`。直接试走可以省略偏差参数。
2. 等待 `OPEN` 再过桥。站在餐车内 X=45.5、Z=61.5，向北前进。开启前的移动外观不能登车。两扇门、真实桥面和乘务员由服务端管理。
3. `side leave` 发起撤离，`side cancel` 可中止接驳。把乘客和物品带回主车，包括掉落物与离线乘客。桥未空时查 `side status`，不要手拆。完全驶离后用 `side return` 召回同一辆车。已取的货物不会刷新。
4. 自选方案可以用 `side approach freight 3 right 2 left 0`，依次指定副车方案、主车号与门名、副车号与门名、错位格数。端口设为 SIDE，门洞须面对副线。用 `side status` 查实际位置和阶段。

### 用 U 调度

运行就绪后执行 `power enable`，每趟单独启用。车上按 U 打开面板，或由管理员执行 `power panel`。默认管理员可调度，车内乘客可查看。执行 `power passengers true` 后，主车内存活且非旁观的乘客可调配和切换储能，对局还须是本局成员。断路操作保留给管理员。两人同时改动时，以服务端先通过的版本为准，另一人刷新后重新分配。

| 操作 | 示例的实际效果 |
| --- | --- |
| `power status` | 查版本、供给、总需求、分配、输出、缺口、限速、储能和卸货件数。 |
| `power preset all` | 原版 express 请求 115，超过供给 100 时拒绝，保留上次分配。 |
| `power preset unload` | 牵引 25，限速 81 km/h。每 40 tick 从末车北侧输入桶向东侧邻桶搬 1 件，缺桶、满载、断轴时停止。 |
| `power preset fast` | 牵引 40，限速 130，卸货不停。监控断供，供暖降至 10。 |
| `power preset travel` 或 `power preset off` | 前者停卸货，后者关闭所有负载。原速度请求仍由 `speed` 设置。 |
| `power device 1 alternator_a fail` | 一组发电机故障。操作可换成 `fix` 修复、`cut` 断路或 `connect` 接通。 |
| `power reserve true` 与 `power outage true` | 前者允许储能补缺口，后者模拟照明停电。分别传 `false` 恢复。原游戏停电和单独断电仍会影响灯。 |

预设会按**当前实际编组**计算。多编一节带灯客车后，每档可能多要 5 点。缺电时不可调档的设备需要足额分配才会启动。允许储能放电时，如果在线设备的分配总和仍高于发电量，停下的吊机不会反复从自身闲置配额充电重启。可以降低牵引或供暖、关闭一项负载，或切到行驶档停下吊机。在发电有余量时储能会补充。

设备按车号与 DEVICE 标记名登记。识别 `generator`、`alternator`、`battery`、`drive`、`lamp`、`medical`、`camera`、`heat` 和 `crane`，可用下划线加后缀区分同类。前缀 `tail_` 只在最后一节生效。名为 `lamp` 的标记控制同节同高同 Z 的霓虹灯柱。医疗、监控和供暖在示例中用工作灯指示输出。供能点数用于本模组调度，副车另有独立预算。

## 交战与维修

交战默认关闭，仅在独立运行中允许。用 `combat drill` 允许车内非旁观乘客按 G 射击。副车乘务员、尚未接通的空邮在 `combat hostile` 下会还击，每 80 tick 尝试一次。用 `combat peace` 停止交战。射线从眼睛出发，服务端检查最近遮挡，射程 48 格，玩家冷却 8 tick。演练也会留下真实缺损。

- 对准玻璃、普通小门、FRAGILE 标记或设备，可先从主车射击，再观察副车接通后的同一处。出生点地板、端面通路、接点和重要支撑受保护。容器不掉货，带容器的设备可能进入故障状态，使用 `power device` 修复。
- 执行 `combat log` 查看最近变更，记下所属车、车号和**车厢局部坐标**。例如用 `combat repair guest 2 12 4 8` 修复副车第 2 节的一扇窗。所属车可填 `main`、`guest` 或 `air`。双格门取下半部，恢复前先让开位置。
- 主车、副车和吊舱共用本趟的变更记录。撤离、重连或再次接驳不会补齐货物和玻璃。结束整趟再从原作生成会恢复初始状态。

## 外部设备与空邮

先执行 `compat status`。客户端和专用服使用[已验证的同一组版本](modular_train_journey_validation.md#版本和范围)。另行安装 Create 6.0.10 可用传动。空邮还需 Create Aeronautics bundled 1.3.3 和 Sable NeoForge 2.0.7。版本或接口不匹配时保留基础线路。以下均在 `run express 42` 中操作。

1. 先 `speed 130`、`power enable`。车尾吊机南侧留出 3 格、下方有地板、与其他传动网络分隔。在示例的 (77…79, 101, 66) 可安装 `compat motor fit`。若车尾无人且区块已卸载，命令会等方块和实体就绪，自动复查位置再安装。可用 `compat motor remove` 取消等待。等满 600 tick、发起玩家离线或失去 OP 权限时取消。重启服务端后不会继续未完成的安装。选卸货优先，`compat motor status` 读取电机、轴和齿轮状态。行驶档停转。断轴后先排除占用，`compat motor remove` 再安装。
2. 空邮仅在无站循环线开放。主车仍模拟行驶。餐车南缘 ROOF 接点需要 3 格净空，车顶和接入区必须可供实体移动。景物只供观看。执行 `compat air launch` 后用 `compat air status` 查看接点差和锁定进度。后续动作均接在 `compat air` 之后。
3. `pass` 超越、`trail` 落后、`climb` 升高、`match` 回到车顶接点。锁定稳定至少 10 tick 再 `dock`。等 `OPEN` 后，沿餐车梯子上车顶，从 X=48.5 处往南过桥。右键货桶领取本趟唯一的邮包。
4. `cancel` 撤桥后可再次接通。用 `leave` 或 `disable` 撤离并离场。让乘客走回屋顶，不要拆掉有人或货物的桥。离场后同一趟不能再领一架。更换依赖前先全部回车、确认桥和船已回收、拆掉传动、结束行程，停服备份世界。移除物理模组后无法维护它原有的子空间。

## 用 Y 造车与试跑

需要新版数据包提供的 `appletrain:yard` 和 `appletrain:trial`。先创建演示车头与 `snow_line`，扩展后可选 `parallel`。管理员执行 `yard grant Ada` 授权在线玩家。执行 `yard revoke Ada` 会取消资格、送回玩家，保留原作和提交。

### 玩家建造

1. 站在主世界的安全地面，离开运行区，放下手中拖动的物品，清空合成栏。按 Y 或执行 `/appletrain:yard`，选空工位、长度与起始车体。每人 3 个工位，首次建议带车壳、16 格长。服务器暂存背包、游戏模式、血量、饥饿和飞行状态。工位内为冒险模式，可飞行，使用面板建材，无需携带材料。
2. Y → 建材与标记，选材料后右键放置，潜行右键替换，左键拆除。切换到选角、地板基准或出生点工具后，右键标记，左键取消。选框从工位原点开始，长 12–24、高 7、宽 9。空的底角可点下方平台。改长度保留已搭的方块，超出选框的部分要移走。朝向从车头到车尾为 +X。
3. 本地地板 Y=2，走廊 Z=4，沿途净高 2 格，端面 3 格。北门下半部 (5, 3, 0) 到走廊须通畅。出生点点选车内地板。保留顶灯 (2, 6, 4)、四只车轮（X=2 和车长减 3，Z=1 和 7，Y=0）、车顶与外墙。只允许面板材料，不接受自带容器、外部设备或方块实体数据。
4. 自检后按“查看问题位置”跳到附近，检查红框，修好再测。试跑页从左至右添加 1–3 节自建车，可重复。车头自动加入，选择雪线或双线。全服共用一条独立试跑线，每次只接待一名作者。按 Y 调速、跳到指定车号或返回工位。雪线开门后能下车，回到车内再续行。试跑禁止建造和开箱。
5. 选择返回主世界恢复原背包。试跑掉线后有 600 个服务端 tick 的重连时间。超时回收试跑副本，再上线回工位。工位中的原作仍可继续编辑。

### 审核与换版

Y → 自检与试跑 → 提交快照。作品以作者 UUID、工位和递增版本登记，私人原作与公共副本分开。每名作者最多保存 48 份快照。首版限单人署名、同服分享。玩家可在“作品版本”看范围与撤回影响。

下例假设第一位作者、工位 1、初次提交，且 express 仍为 v1。实际以 `yard list`、`yard review` 返回的 ID 和方案版本为准。每次查看和批准须由同一管理员完成。

```mcfunction
/appletrain:train yard list
/appletrain:train yard review yard_1_1_v1 express 4
/appletrain:train yard approve yard_1_1_v1 express 4 1
```

- 审核列出作者、依赖、规格、差异和受影响范围。批准会复核整列和占地，等到出现新的方案版本再发车。首次批准把这一版加入指定位置的候选池。换版只替换该工位的旧候选。无法把许可复制到另一张图或另一个位置，锁定位置先用 `slot lock express 4` 解锁。
- 在本例中，`run express 0` 抽中玩家车，`run express 42` 仍抽中普通客车。发车时用 `status` 核对实际车号、作者与版本。作者改造后再提交，管理员依次 `yard review yard_1_1_v2 express 4`、`yard approve yard_1_1_v2 express 4 2`。如须退回，先看 `yard review yard_1_1_v1 express 4`，再 `yard rollback yard_1_1_v1 express 4 3`。旧版须曾在同图同位置获准且未撤回。
- 撤回前执行 `yard impact yard_1_1_v1`，确认后 `yard withdraw yard_1_1_v1`。已出发的车保持原样。只要候选池仍引用撤回版本，下一次出发就会被拒绝。在 K → 编组中选中第 4 位，点“移出失效候选”，再加入获准版本。只有一个候选时直接“替换固定”。命令也可以用 `slot set express 4 fixed coach`。原行程回收且引用清空后，再看一次影响才可 `yard delete yard_1_1_v1`。删除的编号保留，不能冒用。

## 排查与恢复

先执行 `/appletrain:train status`。记录选图、版本、模式、运行 UUID、种子、实际编组、速度、里程、当前及下一段、圈数、站台状态和最后一条错误。模板、选图、回程点、未完成的写入与本趟快照由主世界的 `data/appletrain_trains.dat` 保存。备份时正常停服并备份整个存档，包括维度、实体和玩家数据。单独恢复目录文件可能导致它与实际建筑不同步。

| 现象 | 操作 |
| --- | --- |
| 检查报告基准、出生点或门错误 | 到报告中的工地坐标检查原作。重选基准、删除无效出生点，补齐门的两半，检查地板承重和头顶空间。 |
| 拼车点有建筑或玩家、超出边界 | 使用 `plan origin` 另选空地，或让占用者离开后重试。检查最长车尾和侧面站台。确认边界时也要算上地板以下的车轮。 |
| 区块加载超时 | 查日志中的维度和区块坐标。等待区块生成或缩小范围，再重新检查。任务完成或取消时释放临时区块票，不会删除管理员自己的常加载设置。 |
| 一直在 `WAITING` | 检查两端乘客是否已收到最近的侧门及落脚点区块，确认客户端版本、资源加载和视距。长车避免把所有侧门都留在一端。门会保持关闭。 |
| 站台为 `BLOCKED` | 查看 `status` 的具体原因。确认所有人、掉落物和陌生建筑的位置，解除阻塞后可以用正速度跳过本站或结束。不要强开门。 |
| 拒绝发车或回收 | 检查站台、门槛、车内、车顶和离线名单。让离线乘客重连，所有人先回车再发车，或先离开全车范围再回收。 |
| 中断后显示 `RECOVERY` | 暂停场地编辑，备份并核对报出的世界坐标和方块归属。先由管理员移走或另存外来方块。确认安全后按类型重试 `retract`、`end`，对局仍活动时先 `/appletrain:stop force`。已无对应对局的残留运行可用 `end`。 |
| 生成演示建筑中断 | 重启后自动核对已登记的部分。若有人占用或方块被改，会保留现场。核实并移除阻塞后用 `/appletrain:train demo rollback` 继续回收。完成的演示原作不适用该命令。 |
| 读档保护 | 检查日志、版本和模组注册表，停服后从一致的备份恢复。不要删除记录文件后强行覆盖原区域。 |

车厢和可进入站台会保留读取时的方块实体、物品组件和仍与方块类型匹配的方块、流体计划刻。待副本放置完成后才从剩余延迟开始计时。工地上的玩家、动物、掉落物和座椅乘客都不会随模板复制。普通窗景只读取静态外观。

运行中的正常存档会恢复同一次抽取和行程。玩家数据写盘时会记录乘客占用，读档后需让落脚在车上或站台的乘客重新连接。拼车或回收中断会先核对再回收。开门状态重启后会重新等待就绪。站台生成或撤离中断时先关闭通路。回收以写入记录和当前方块类型为依据。服主命令或其他模组绕过事件直接替换为同种方块时，来源可能无法区分。运行期间请避免在副本内使用批量编辑工具。不要把独立旅行的副本作为永久仓库。

### 当前容量与调试

- 单模板最大 256×96×256，且体积不超过 262,144 格。单趟最多读取 64 种模板、合计 1,048,576 格，候选占地扫描最多 4,194,304 格。每组临时加载最多 256 个区块，等待最多 600 tick。
- 编组最多 32 位，每位最多 16 个不同候选。最大组合长度 512 格，最大组合体积 524,288 格。线路最多 256 段，随机段最多 16 个候选。
- 读取或场地检查每批 32,768 格，放置或回收每批最多 1,024 次写入。先在空地用 `check` 检查每个自制方案，复杂方块还应实际预览和回收。
- 客户端网格按 16×16×16 分块，每帧最多生成 4 个分块，批次累计达到 4 ms 后让出渲染线程。当前顶点缓冲预算为 64 MiB。先保证车体和近景清晰，再增加远景细节。
- 模块化对局保留客户端原有视距，普通乘客无需为窗景拉到 32 个区块。旧整车地图沿用原锁定设置。开启客户端 `ultraPerfMode` 并启用选项锁时，对局仍会锁到 2 个区块。服务端的 `forceServerViewDistance` 是独立配置。
- 默认服务端按玩家所在里程向前后各预加载 192 格，可用 JVM 参数 `-Dappletrain.scenePreload=192` 调整到 16–512。过小会看到边缘截断。客户端添加 `-Dappletrain.sceneStats=true` 后，日志 `[scene]` 记录首次就绪、释放、绘制和传输统计。用 F3+T 重载资源后应先释放旧网格。
