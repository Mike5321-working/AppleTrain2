package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.game.story.StoryBook;
import com.mike5321.appletrain.item.TrainToolItem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.List;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** Unified Setup & Launch Checklist home page (tab 0) and Rules & Tools page (tab 1). */
final class CreatorPanel extends ControlPanel {
    private final EditorPanel edit;
    private final ConsoleTools tools;
    private boolean showAdvancedCoords;

    CreatorPanel(ControlScreen screen, EditorPanel editor) {
        super(screen, "create", new CompoundTag(), "launch", "rules");
        edit = editor;
        tools = new ConsoleTools(this);
    }

    @Override String subtitle() {
        return switch (tab) {
            case 1 -> "全服规则 · 钥匙与门 · 演示工程";
            default -> {
                String sel = edit.data.getString("Selected");
                yield sel.isEmpty() ? "按四步清单快速开局" : "当前列车 · " + sel;
            }
        };
    }

    @Override void send(String op, String... values) { edit.send(op, values); }

    private void choosePublishedPlan() {
        List<String> list = strings(edit.data, "Plans");
        if (list.isEmpty()) return;
        String current = edit.data.getString("Selected");
        String initial = list.contains(current) ? current : list.getFirst();
        form("切换当前列车方案",
                "仅列出已发布方案。切换后将自动同步列车活动区与旁观点。",
                a -> send("selectPublished", a[0]),
                new Field("已发布方案", initial, list));
    }

    @Override void body(GuiGraphics g) {
        data = edit.data;
        if (data.getBoolean("Failed")) paragraph(g, data.getString("Status"), RED);
        if (tab == 0) launch(g);
        else rules(g);
    }

    private void rules(GuiGraphics g) {
        tools.rulesAndPlayersCommands(g);
        gap();
        tools.workshopDemo(g);
    }

    private void launch(GuiGraphics g) {
        var draft = edit.data;
        var live = screen.dispatch().data;
        if (!live.getBoolean("Overworld")) {
            section(g, "当前位于建造世界", "场地设置与开局请在主世界操作");
            paragraph(g, "在建造世界建好车厢并完成编组发布后，返回主世界即可设置大厅与准备区并开局。", DIM);
            row(g, good("返回主世界", edit::leaveWorkshop),
                    act("去编辑车厢模板 ›", () -> screen.jump("edit", 0)),
                    act("去编组与发布 ›", () -> screen.jump("edit", 2)));
            return;
        }
        if (screen.running() || !"INACTIVE".equals(live.getString("Round"))) {
            section(g, "列车或对局运行中", "请先查看行车控制或结束本局");
            paragraph(g, "当前主世界正在运行列车或对局。可前往「行车控制」调速/离车，或直接结束本局回收场地。", GOLD);
            row(g, good("前往行车控制 ›", () -> screen.jump("dispatch", 0)));
            tools.stop(g);
            return;
        }

        boolean step1 = draft.getBoolean("Step1Ok");
        boolean step2 = draft.getBoolean("Step2Ok");
        boolean step3 = draft.getBoolean("Step3Ok");
        boolean step4 = draft.getBoolean("Step4Ok");
        boolean arenaReady = step1 && step2 && step3;
        List<String> published = strings(draft, "Plans");
        String selectedId = draft.getString("Selected");

        // Top hero action: zero-config one-click quick setup
        if (!arenaReady) {
            section(g, "⚡ 新手/新存档快速起步", "一键建车 + 设大厅 + 划准备区");
            paragraph(g, "不想逐项配置？站到主世界平地上点下方按钮，自动生成可运行列车、大厅返回点、准备区与活动区，并自动发放【标定杖】。", MINT);
            row(g, good("⚡ 一键初始化体验环境", () -> confirm("一键初始化体验环境",
                    published.isEmpty()
                            ? "将自动在建造世界生成 2 节标准体验车厢并发布方案，同时以你脚下为大厅、前方 4 格为准备区、上方空域为列车起点（不放置大厅方块）。确认继续？"
                            : "将选用已发布方案并把你脚下设为大厅、前方设为准备区，自动同步活动区。确认继续？",
                    () -> send("quickInit"))),
                    act("进入建造世界自建车厢 ›", () -> send("enter")));
            gap();
        }

        // Step 1: Train Plan
        section(g, (step1 ? "✓  ① 列车方案" : "✗  ① 列车方案"), draft.getString("Step1Text"));
        List<Action> s1 = new ArrayList<>();
        if (!published.isEmpty()) {
            s1.add(act(selectedId.isEmpty() ? "选择已发布列车" : "切换列车 · " + selectedId, this::choosePublishedPlan));
        }
        s1.add(act("去编组与发布 ›", () -> screen.jump("edit", 2)));
        s1.add(act("进入建造世界", () -> send("enter")));
        row(g, s1.toArray(Action[]::new));

        // Step 2: Train Origin & Auto PlayArea
        section(g, (step2 ? "✓  ② 列车起点与活动区" : "✗  ② 列车起点与活动区"), draft.getString("Step2Text"));
        List<Action> s2 = new ArrayList<>();
        s2.add(good("拿标定杖放起点", () -> send("giveWand", TrainToolItem.MODE_TRAIN_ORIGIN)));
        if (!selectedId.isEmpty()) {
            s2.add(act("一键同步活动区", () -> send("syncPlayArea")));
        }
        s2.add(act("显示场地线框 30 秒", () -> send("showArena")));
        row(g, s2.toArray(Action[]::new));

        // Step 3: Lobby & Ready Area
        section(g, (step3 ? "✓  ③ 大厅与准备区" : "✗  ③ 大厅与准备区"), draft.getString("Step3Text"));
        boolean preview = draft.getBoolean("Proposed");
        if (preview) {
            paragraph(g, "已按脚下生成推荐坐标（尚未保存）：大厅 " + draft.getString("Lobby")
                    + " · 准备区 " + draft.getString("ReadyArea"), GOLD);
            if (!draft.getString("MapIssue").isEmpty()) paragraph(g, draft.getString("MapIssue"), RED);
            row(g, good("保存推荐场地", () -> send("mapApply")),
                    call("重取脚下位置", "mapPreview"),
                    call("取消预览", "mapCancel"));
        } else {
            row(g, good("拿标定杖圈准备区", () -> send("giveWand", TrainToolItem.MODE_READY_AREA)),
                    good("拿标定杖设大厅点", () -> send("giveWand", TrainToolItem.MODE_LOBBY)),
                    act("按脚下预览布置", () -> send("mapPreview")));
        }
        if (live.getInt("AutoStart") > 0) {
            paragraph(g, "⚠ 当前已开启自动开局倒计时（" + live.getInt("AutoStart") + "s），改图或单人测试前建议先关闭。", RED);
            row(g, warn("关闭自动开局", () -> tools.confirmCommand("关闭自动开局", "全服改为手动开局。", "gameSettings set autoStart 0")));
        }

        // Step 4: Players & Unified Start
        int waiting = live.getInt("Waiting");
        int ignored = live.getInt("WaitingIgnored");
        section(g, (step4 ? "✓  ④ 准备区玩家与开局" : "✗  ④ 准备区玩家与开局"), draft.getString("Step4Text"));
        String selfState = live.getBoolean("InZone")
                ? (live.getBoolean("Eligible") ? "你在准备区内（已计入）" : "你在准备区内，但创造/旁观不计入人数")
                : "你在准备区外";
        paragraph(g, "准备区  " + draft.getString("ReadyArea") + "  ·  " + selfState,
                live.getBoolean("InZone") && !live.getBoolean("Eligible") ? GOLD : MINT);
        if (ignored > 0) {
            paragraph(g, "⚠ 检测到准备区内有 " + ignored + " 名创造/旁观玩家未计入人数，可点击下方一键切换为冒险模式。", GOLD);
        }
        List<Action> modeRow = new ArrayList<>();
        if (ignored > 0) {
            modeRow.add(good("把区内创造切冒险 (" + ignored + "人)", () -> send("readyToAdventure")));
        }
        if (live.getBoolean("Creative")) {
            modeRow.add(act("仅我切冒险模式", () -> confirm("切换为冒险模式",
                    "请先落地。你会失去创造飞行能力，站进准备区后即可计入开局人数。", () -> send("playMode"))));
        } else {
            modeRow.add(act("仅我恢复创造模式", () -> confirm("恢复创造模式",
                    "退出准备人数统计，恢复建造能力。", () -> send("buildMode"))));
        }
        modeRow.add(call("刷新状态", "refresh"));
        row(g, modeRow.toArray(Action[]::new));

        // Unified Start Buttons (Solo/Test + Rehearsal + Official + Free Ride)
        section(g, "选择模式并开局", arenaReady ? "所有模式共用当前列车：" + selectedId : "请先完成上方 ①②③ 项（或点一键初始化）");
        if (!draft.getString("MapIssue").isEmpty() && !preview) {
            paragraph(g, "⚠ " + draft.getString("MapIssue"), GOLD);
        }
        if (arenaReady) {
            row(g, good("▶ 单人/测试局 (1–40人)", () -> openPracticeDialog(selectedId, live.getInt("NextChapter"))),
                    act("▶ 单案试演 (3–4人)", () -> openRehearsalDialog(selectedId)),
                    good("▶ 正式局 (6–40人)", () -> openOfficialDialog(selectedId, live.getInt("NextChapter"))));
            row(g, act("自由试车（不限人数、不清背包）›", () -> screen.jump("dispatch", 0)),
                    act("⚡ 重新一键初始化", () -> confirm("重新初始化场地",
                            "以当前脚下重设大厅与准备区并同步活动区。", () -> send("quickInit"))));
        } else {
            row(g, act("自由试车（无需场地配置）›", () -> screen.jump("dispatch", 0)));
        }

        // Collapsible advanced manual coordinate editor
        gap();
        if (!showAdvancedCoords) {
            row(g, act("展开高级坐标与手动设置 ▾", () -> showAdvancedCoords = true));
        } else {
            section(g, "当前全服坐标明细", "下一局：" + (selectedId.isEmpty() ? "未选定" : selectedId));
            paragraph(g, "大厅  " + draft.getString("Lobby") + "   ·   旁观  " + draft.getString("Observer"), TEXT);
            paragraph(g, "准备区  " + draft.getString("ReadyArea"), TEXT);
            paragraph(g, "活动区  " + draft.getString("PlayArea"), TEXT);
            tools.mapCoordCommands(g);
            row(g, act("收起高级坐标 ▴", () -> showAdvancedCoords = false));
        }
    }

    private void openPracticeDialog(String id, int defaultChapter) {
        int count = screen.dispatch().data.getInt("Waiting");
        if (count < 1 || count > 40) {
            form("准备区暂无有效玩家",
                    "单人/测试局需要准备区内至少 1 名冒险或生存模式玩家（当前 " + count + " 人）。"
                            + "若你在准备区内但处于创造模式，请先点「把区内创造切冒险」或「仅我切冒险模式」。",
                    unused -> {});
            return;
        }
        String chDefault = chapterLabel(defaultChapter);
        form("单人/低人数测试局 · " + id,
                "当前准备区 " + count + " 人。完整体验上车、发钥匙、发人物卡、行动与行车，不消耗正式章节进度。",
                a -> {
                    int minutes = Integer.parseInt(a[2]);
                    if (minutes < 1) {
                        form("局时无效", "请输入至少 1 分钟的正整数。", unused -> openPracticeDialog(id, defaultChapter));
                        return;
                    }
                    int chIdx = chapterIndex(a[0]);
                    confirm("确认开启测试局 · " + id,
                            a[0] + " · " + option(a[1]) + " · " + minutes + " 分钟 · 当前 " + count + " 人。请留在准备区等待上车。",
                            () -> send("mapStart", "practice", a[1], "" + minutes, "" + count, "" + chIdx));
                },
                new Field("章节", chDefault, "A · 第一章", "B · 第二章", "C · 第三章"),
                Field.options("时段", "night", "day", "sundown", "night"),
                Field.number("分钟", 10));
    }

    private void openRehearsalDialog(String id) {
        int count = screen.dispatch().data.getInt("Waiting");
        List<String> cases = new ArrayList<>();
        for (int c = 0; c < 3; c++) {
            for (int n = 1; n <= 12; n++) {
                var r = new StoryBook.Rehearsal(c, n);
                cases.add(r.code() + " (" + r.cast().size() + "人)");
            }
        }
        String preferred = count == 3 ? "A04 (3人)" : "B02 (4人)";
        form("白榆线单案试演 · " + id,
                "当前准备区 " + count + " 人。准备区人数需与所选案件人数（3 或 4 人）完全一致。",
                a -> {
                    String code = a[0].substring(0, 3);
                    var trial = StoryBook.Rehearsal.parse(code);
                    int need = trial == null ? 4 : trial.cast().size();
                    if (count != need) {
                        form("试演人数不符", code + " 需要恰好 " + need + " 人，当前准备区 " + count + " 人。", unused -> openRehearsalDialog(id));
                        return;
                    }
                    confirm("确认开启试演 · " + code,
                            "列车 " + id + " · 案件 " + code + " · 当前 " + count + " 人。将清空参演者背包并发放试演人物卡。",
                            () -> send("mapStart", "rehearsal", code, "" + count));
                },
                new Field("试演案号", preferred, cases));
    }

    private void openOfficialDialog(String id, int defaultChapter) {
        int count = screen.dispatch().data.getInt("Waiting");
        int min = com.mike5321.appletrain.api.ModGameModes.BAIYU.minPlayerCount;
        if (count < min || count > 40) {
            form("正式局人数不足",
                    "白榆线正式局需要 " + min + "–40 人，当前准备区 " + count + " 人。人数不足 6 人请点「单人/测试局」或「单案试演」。",
                    unused -> {});
            return;
        }
        String chDefault = chapterLabel(defaultChapter);
        form("白榆线正式局 · " + id,
                "当前准备区 " + count + " 人。将拼车、传送准备区玩家并按规则清空背包分发人物卡。",
                a -> {
                    int minutes = Integer.parseInt(a[2]);
                    if (minutes < 1) {
                        form("局时无效", "请输入至少 1 分钟的正整数。", unused -> openOfficialDialog(id, defaultChapter));
                        return;
                    }
                    int chIdx = chapterIndex(a[0]);
                    confirm("确认开启正式局 · " + id,
                            a[0] + " · " + option(a[1]) + " · " + minutes + " 分钟 · 当前 " + count + " 人。请留在准备区直到上车。",
                            () -> send("mapStart", "journey", a[1], "" + minutes, "" + count, "" + chIdx));
                },
                new Field("章节", chDefault, "A · 第一章", "B · 第二章", "C · 第三章"),
                Field.options("时段", "night", "day", "sundown", "night"),
                Field.number("分钟", 10));
    }

    private static String chapterLabel(int idx) {
        return switch (Math.floorMod(idx, 3)) {
            case 1 -> "B · 第二章";
            case 2 -> "C · 第三章";
            default -> "A · 第一章";
        };
    }

    private static int chapterIndex(String label) {
        if (label.startsWith("B")) return 1;
        if (label.startsWith("C")) return 2;
        return 0;
    }
}
