package com.mike5321.appletrain.game.view;

import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.gift.PlayerGiftService;
import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.network.PlayerInspectionView;
import com.mike5321.appletrain.network.PlayerInspectionView.Cue;
import com.mike5321.appletrain.network.PresentationView;
import com.mike5321.appletrain.network.ViewSyncS2CPayload;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.player.PlayerVarsState;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Server-authoritative face-to-face passenger inspection &amp; active document/prop presentation service
 * for Hold-F {@code RootSlot.VIEW} (Harpy Roadmap P6 / {@code 02-play.md}).
 * <ul>
 *   <li><b>Passive Inspection:</b> Projects public occupation nameplate, sanitized held items
 *       (hiding held notes and stripping poison/ledger tags), and qualitative external physiological
 *       states (shivering/hypothermia, breathless panting/coughing, post-revive weakness, injuries).
 *       Strictly masked on the server when {@link #hasEnoughLight(Player)} is false.</li>
 *   <li><b>Active Presentation:</b> Allows a passenger to show their calling card, letter,
 *       handwritten note, or ledger-verified Baiyu story proof prop face-to-face without transferring
 *       ownership. Immediately revoked on the server tick when distance exceeds 5 blocks, line-of-sight
 *       is obstructed, the source item changes, or either party becomes incapacitated.</li>
 * </ul>
 */
public final class PlayerViewService {
    public static final double MAX_RANGE_SQR = 25.0;

    private static final Map<ResourceKey<Level>, Map<UUID, Session>> SESSIONS = new HashMap<>();
    private static final Map<ResourceKey<Level>, Map<UUID, WatchedTarget>> WATCHERS = new HashMap<>();

    public record Outcome(boolean success, String message, @Nullable UUID sessionId) {}

    private static final class Session {
        final UUID id = UUID.randomUUID();
        final UUID presenterUuid;
        final String presenterName;
        final UUID audienceUuid;
        final String audienceName;
        final int kind;
        final int sourceSlot;
        final boolean baiyuCard;
        final ItemStack sourceSnapshot;
        final String @Nullable [] noteLinesSnapshot;
        final String categoryTag;
        final String title;
        final String subtitle;
        final List<String> lines;
        final String verificationLine;
        final ItemStack previewIcon;

        Session(ServerPlayer presenter, ServerPlayer audience, int kind, int sourceSlot,
                boolean baiyuCard, ItemStack sourceSnapshot, String @Nullable [] noteLinesSnapshot,
                String categoryTag, String title, String subtitle, List<String> lines,
                String verificationLine, ItemStack previewIcon) {
            this.presenterUuid = presenter.getUUID();
            this.presenterName = presenter.getGameProfile().getName();
            this.audienceUuid = audience.getUUID();
            this.audienceName = audience.getGameProfile().getName();
            this.kind = kind;
            this.sourceSlot = sourceSlot;
            this.baiyuCard = baiyuCard;
            this.sourceSnapshot = sourceSnapshot;
            this.noteLinesSnapshot = noteLinesSnapshot;
            this.categoryTag = categoryTag;
            this.title = title;
            this.subtitle = subtitle;
            this.lines = List.copyOf(lines);
            this.verificationLine = verificationLine;
            this.previewIcon = previewIcon;
        }

        boolean involves(UUID playerId) {
            return presenterUuid.equals(playerId) || audienceUuid.equals(playerId);
        }

        PresentationView toView(boolean incoming) {
            return new PresentationView(
                    id,
                    incoming ? presenterUuid : audienceUuid,
                    incoming ? presenterName : audienceName,
                    incoming,
                    kind,
                    incoming ? -1 : sourceSlot,
                    categoryTag,
                    title,
                    subtitle,
                    lines,
                    verificationLine,
                    previewIcon.isEmpty() ? ItemStack.EMPTY : previewIcon.copy()
            );
        }
    }

    private static final class WatchedTarget {
        final UUID targetUuid;
        PlayerInspectionView lastSnapshot;

        WatchedTarget(UUID targetUuid, PlayerInspectionView initial) {
            this.targetUuid = targetUuid;
            this.lastSnapshot = initial;
        }
    }

    private PlayerViewService() {
    }

    /** Shared ambient light threshold used by {@code RoleNameRenderer} and server passive inspection masking. */
    public static boolean hasEnoughLight(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        BlockPos eyePos = BlockPos.containing(player.getEyePosition());
        return player.level().getBrightness(LightLayer.BLOCK, eyePos) >= 3
                || player.level().getBrightness(LightLayer.SKY, eyePos) >= 10;
    }

    /** Returns true if a physical item stack can be actively presented face-to-face via Hold-F View. */
    public static boolean isPresentableItem(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return stack.is(ModItems.STORY_PROP.get())
                || stack.is(ModItems.LETTER.get())
                || stack.is(ModItems.NOTE.get());
    }

    public static boolean canInteract(@Nullable ServerPlayer a, @Nullable ServerPlayer b) {
        if (a == null || b == null || a == b || a.level() != b.level()) {
            return false;
        }
        GameState game = a.level().getData(ModAttachments.GAME_STATE);
        if (game.getFade() > 0) {
            return false;
        }
        PlayerDownedState aDowned = a.getData(ModAttachments.PLAYER_DOWNED);
        PlayerDownedState bDowned = b.getData(ModAttachments.PLAYER_DOWNED);
        return a.isAlive() && b.isAlive()
                && !a.isSpectator() && !b.isSpectator()
                && !a.isSleeping() && !b.isSleeping()
                && !aDowned.isIncapacitated() && !aDowned.isRescuingSomeone() && !aDowned.isDraggingSomeone()
                && !bDowned.isIncapacitated()
                && !b.isInvisibleTo(a)
                && a.distanceToSqr(b) <= MAX_RANGE_SQR
                && a.hasLineOfSight(b) && b.hasLineOfSight(a);
    }

    /** Sanitizes a visibly held item for passive inspection without leaking hidden notes, poison, or private lore. */
    public static ItemStack sanitizeVisibleHeldItem(@Nullable ItemStack raw) {
        if (raw == null || raw.isEmpty() || raw.is(ModItems.NOTE.get())) {
            return ItemStack.EMPTY;
        }
        ItemStack copy = raw.copyWithCount(Math.min(raw.getCount(), 64));
        copy.remove(ModDataComponents.POISONER.get());
        copy.remove(DataComponents.CUSTOM_DATA);
        copy.remove(DataComponents.LORE);
        return copy;
    }

    /** Projects a passive inspection snapshot of {@code target} as observed by {@code viewer}. */
    public static PlayerInspectionView buildInspection(ServerPlayer viewer, ServerPlayer target) {
        if (!hasEnoughLight(viewer)) {
            return PlayerInspectionView.obscured(target.getUUID());
        }
        String displayName = target.getDisplayName().getString();
        String roleBadge = viewer.serverLevel().getData(ModAttachments.JOURNEY).publicBadge(target);
        ItemStack mainHand = sanitizeVisibleHeldItem(target.getMainHandItem());
        ItemStack offHand = sanitizeVisibleHeldItem(target.getOffhandItem());
        List<Cue> cues = buildPhysiologicalCues(target);
        return new PlayerInspectionView(target.getUUID(), true, displayName, roleBadge, mainHand, offHand, cues);
    }

    private static List<Cue> buildPhysiologicalCues(ServerPlayer target) {
        List<Cue> cues = new ArrayList<>(4);
        PlayerDownedState downed = target.getData(ModAttachments.PLAYER_DOWNED);
        PlayerVarsState vars = target.getData(ModAttachments.PLAYER_VARS);
        float cold = vars.getCold();
        boolean warming = vars.isWarming();

        // 1. Post-rescue weakness or active dragging posture
        if (downed.isWeak() || downed.isRising()) {
            if (downed.isHypothermia() && cold >= ColdExposure.SEVERE && !warming) {
                cues.add(new Cue(PlayerInspectionView.SEVERITY_ALERT, "失温初醒",
                        "刚被搀扶救起仍处虚弱，浑身冰冷急需移步暖处。"));
            } else if (downed.isHypothermia()) {
                cues.add(new Cue(PlayerInspectionView.SEVERITY_NOTICE, "失温初醒",
                        "刚从失温中获救，脚步虚浮正在缓慢回神。"));
            } else {
                cues.add(new Cue(PlayerInspectionView.SEVERITY_ALERT, "虚弱初醒",
                        "刚被救起不久，气息微弱、步伐虚浮，尚在恢复。"));
            }
        } else if (downed.isDraggingSomeone()) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_NOTICE, "负重拖行",
                    "正吃力拖拽倒地乘客，步履沉重。"));
        }

        // 2. Cold exposure / shivering / rewarming
        if (cold >= ColdExposure.MAX && !warming) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_ALERT, "严重失温",
                    "唇色惨白、全身剧烈战栗，随时可能冻僵倒地。"));
        } else if (cold >= ColdExposure.SEVERE && !warming) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_ALERT, "刺骨严寒",
                    "眉梢结霜、身体剧烈发抖，行动明显受寒迟缓。"));
        } else if (cold >= ColdExposure.SHIVER && !warming) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_NOTICE, "寒冷发抖",
                    "牙齿打颤、双肩持续颤栗，正受寒气侵袭。"));
        } else if (cold >= ColdExposure.FROST && !warming) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_NOTICE, "受寒微颤",
                    "呼出浓白雾气，不时搓手驱寒并偶发颤栗。"));
        } else if (cold > ColdExposure.BREATH && !warming) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_NOTICE, "呼出白雾",
                    "呼吸间带着浅白寒雾，略感凉意。"));
        } else if (cold >= ColdExposure.FROST && warming) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_CALM, "正在回暖",
                    "颤抖渐止，正在暖处驱散体内积寒。"));
        } else if (cold > 0f && warming) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_CALM, "寒意渐退",
                    "气息回暖，身上寒意已基本消退。"));
        }

        // 3. Stamina depletion / breathless panting / exhaustion coughing
        float staminaRatio = GameFunctions.getPlayerStaminaRatio(target);
        boolean exhaustedLock = GameFunctions.isPlayerSprintExhausted(target);
        boolean penalty20 = GameFunctions.isPlayerInExhaustionPenaltyZone(target);
        if (exhaustedLock || penalty20) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_ALERT, "力竭气喘",
                    "胸口剧烈起伏，急促喘息并伴随阵阵力竭咳嗽。"));
        } else if (staminaRatio < GameConstants.SPRINT_PANT_THRESHOLD_RATIO) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_NOTICE, "呼吸急促",
                    "刚疾跑过，正在大口喘气平复呼吸。"));
        }

        // 4. Visible external injury (without exposing exact numerical HP)
        if (!downed.isWeak() && target.getHealth() < target.getMaxHealth() - 0.5f) {
            if (target.getHealth() <= 6.0f) {
                cues.add(new Cue(PlayerInspectionView.SEVERITY_ALERT, "明显外伤",
                        "衣襟带伤、神色痛楚，体力明显受损。"));
            } else {
                cues.add(new Cue(PlayerInspectionView.SEVERITY_NOTICE, "轻度挂彩",
                        "身上留有磕碰外伤痕迹。"));
            }
        }

        if (cues.isEmpty()) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_CALM, "神态平稳",
                    "呼吸均匀、举止如常，无明显寒冷或疲惫体征。"));
        }
        return List.copyOf(cues);
    }

    private static Map<UUID, Session> levelSessions(ServerLevel level) {
        return SESSIONS.computeIfAbsent(level.dimension(), k -> new LinkedHashMap<>());
    }

    private static Map<UUID, WatchedTarget> levelWatchers(ServerLevel level) {
        return WATCHERS.computeIfAbsent(level.dimension(), k -> new LinkedHashMap<>());
    }

    public static Outcome openInspection(ServerPlayer viewer, ServerPlayer target) {
        ServerLevel level = viewer.serverLevel();
        if (!canInteract(viewer, target)) {
            levelWatchers(level).remove(viewer.getUUID());
            return fail(viewer, "请与对方在五格内、视线无遮挡时面对面查看。");
        }
        PlayerInspectionView snapshot = buildInspection(viewer, target);
        levelWatchers(level).put(viewer.getUUID(), new WatchedTarget(target.getUUID(), snapshot));
        syncPlayer(viewer, "", snapshot);
        return new Outcome(true, "", null);
    }

    public static void closeInspection(ServerPlayer viewer) {
        Map<UUID, WatchedTarget> watchers = WATCHERS.get(viewer.serverLevel().dimension());
        if (watchers != null) {
            watchers.remove(viewer.getUUID());
        }
    }

    public static Outcome presentCard(ServerPlayer presenter, ServerPlayer audience) {
        ServerLevel level = presenter.serverLevel();
        if (!canInteract(presenter, audience)) {
            return fail(presenter, "请与对方保持在五格内、视线无遮挡时当面出示。");
        }
        JourneyState journey = level.getData(ModAttachments.JOURNEY);
        JourneyState.PresentedDocument storyCard = journey.buildCardPresentation(presenter);
        Session session;
        if (storyCard != null) {
            session = new Session(
                    presenter, audience, PresentationView.KIND_CARD, -1, true,
                    ItemStack.EMPTY, null,
                    storyCard.categoryTag(), storyCard.title(), storyCard.subtitle(),
                    storyCard.lines(), storyCard.verificationLine(), ItemStack.EMPTY
            );
        } else {
            String displayName = presenter.getDisplayName().getString();
            session = new Session(
                    presenter, audience, PresentationView.KIND_CARD, -1, false,
                    ItemStack.EMPTY, null,
                    "随车名片",
                    displayName + " 的随车名片",
                    "哈耳庇厄号快车 · 在乘旅客",
                    List.of(
                            "旅客署名：" + displayName,
                            "当面问候：“旅途顺遂，幸会同行。”"
                    ),
                    "✓ 当面出示名片 · 离开 5 格或遮挡视线立即收回",
                    ItemStack.EMPTY
            );
        }
        return installSession(level, presenter, audience, session);
    }

    public static Outcome presentSlot(ServerPlayer presenter, ServerPlayer audience, int slot) {
        ServerLevel level = presenter.serverLevel();
        if (!canInteract(presenter, audience)) {
            return fail(presenter, "请与对方保持在五格内、视线无遮挡时当面出示。");
        }
        int maxSlot = PlayerGiftService.maxGiftSlot(presenter);
        if (slot < 0 || slot >= maxSlot) {
            return fail(presenter, "该栏位无法用于当面出示。");
        }
        ItemStack stack = presenter.getInventory().getItem(slot);
        if (stack.isEmpty()) {
            return fail(presenter, "该栏位没有可出示的物件。");
        }
        if (stack.is(ModItems.STORY_PURSE.get())) {
            return fail(presenter, "白榆钱袋属于私人账目，不可对外出示。");
        }

        if (stack.is(ModItems.STORY_PROP.get())) {
            JourneyState journey = level.getData(ModAttachments.JOURNEY);
            JourneyState.PresentedDocument doc = journey.verifyAndBuildPropPresentation(presenter, audience, stack);
            if (doc == null) {
                return fail(presenter, "该剧情物件已失效或未登记在本趟账本中，请在钱物页补领。");
            }
            Session session = new Session(
                    presenter, audience, PresentationView.KIND_STORY_PROP, slot, false,
                    stack.copy(), null,
                    doc.categoryTag(), doc.title(), doc.subtitle(),
                    doc.lines(), doc.verificationLine(), doc.icon()
            );
            return installSession(level, presenter, audience, session);
        }

        if (stack.is(ModItems.LETTER.get())) {
            String title = stack.getHoverName().getString();
            List<String> lines = extractLetterLines(stack);
            ItemStack previewIcon = stack.copyWithCount(1);
            previewIcon.remove(DataComponents.LORE);
            previewIcon.remove(ModDataComponents.POISONER.get());
            previewIcon.remove(DataComponents.CUSTOM_DATA);
            Session session = new Session(
                    presenter, audience, PresentationView.KIND_LETTER, slot, false,
                    stack.copyWithCount(1), null,
                    "随身信件",
                    title,
                    "出示人：" + presenter.getDisplayName().getString() + "（原件当面展开，未移交）",
                    lines,
                    "✓ 信件原件当面阅览 · 未移交所有权，离开 5 格或遮挡视线立即收回",
                    previewIcon
            );
            return installSession(level, presenter, audience, session);
        }

        if (stack.is(ModItems.NOTE.get())) {
            PlayerNoteState note = presenter.getData(ModAttachments.PLAYER_NOTE);
            if (!note.isWritten()) {
                return fail(presenter, "便条尚无字迹，请先潜行右键便条写下内容后再当面出示。");
            }
            String[] rawLines = Arrays.copyOf(note.getLines(), 4);
            List<String> lines = formatNoteLines(rawLines);
            ItemStack previewIcon = new ItemStack(ModItems.NOTE.get());
            Session session = new Session(
                    presenter, audience, PresentationView.KIND_NOTE, slot, false,
                    stack.copyWithCount(1), rawLines,
                    "手写便条",
                    "手写便条",
                    "出示人：" + presenter.getDisplayName().getString() + "（当面递看，未张贴、未移交）",
                    lines,
                    "✓ 便条原稿当面阅览 · 未移交所有权，离开 5 格或遮挡视线立即收回",
                    previewIcon
            );
            return installSession(level, presenter, audience, session);
        }

        return fail(presenter, "仅支持当面出示名片、信件、手写便条或白榆剧情证明物。");
    }

    private static List<String> extractLetterLines(ItemStack letter) {
        ItemLore lore = letter.get(DataComponents.LORE);
        List<String> lines = new ArrayList<>();
        if (lore != null) {
            for (Component line : lore.lines()) {
                String text = line.getString().strip();
                if (!text.isEmpty()) {
                    lines.add(text);
                }
                if (lines.size() >= 8) {
                    break;
                }
            }
        }
        if (lines.isEmpty()) {
            lines.add("（信封已拆开，内页未附额外文字。）");
        }
        return List.copyOf(lines);
    }

    private static List<String> formatNoteLines(String[] rawLines) {
        List<String> lines = new ArrayList<>(4);
        for (String raw : rawLines) {
            String trimmed = raw == null ? "" : raw.strip();
            if (!trimmed.isEmpty()) {
                lines.add("“" + trimmed + "”");
            }
        }
        if (lines.isEmpty()) {
            lines.add("（空白便条）");
        }
        return List.copyOf(lines);
    }

    private static Outcome installSession(ServerLevel level, ServerPlayer presenter, ServerPlayer audience, Session next) {
        Map<UUID, Session> sessions = levelSessions(level);
        Session previous = sessions.put(presenter.getUUID(), next);
        if (previous != null && !previous.audienceUuid.equals(audience.getUUID())) {
            ServerPlayer oldAudience = level.getServer().getPlayerList().getPlayer(previous.audienceUuid);
            if (oldAudience != null && oldAudience.level() == level) {
                syncPlayer(oldAudience, presenter.getGameProfile().getName() + " 已收回先前的出示。");
            }
        }

        level.playSound(null, presenter.getX(), presenter.getEyeY(), presenter.getZ(),
                SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.55f, 1.08f);

        String feedback = "正在向 " + next.audienceName + " 当面出示「" + next.title + "」（离开 5 格或遮挡视线立即收回）。";
        syncPlayer(presenter, feedback);
        syncPlayer(audience, "");
        boolean sameTitleRepeat = previous != null
                && previous.audienceUuid.equals(audience.getUUID())
                && previous.kind == next.kind
                && Objects.equals(previous.title, next.title);
        if (!sameTitleRepeat) {
            audience.sendSystemMessage(Component.literal("§6当面出示 · §r" + next.presenterName
                    + " 正向你出示「" + next.title + "」，对准对方长按 [F] 选择「查看」即可阅览。"));
        }
        return new Outcome(true, feedback, next.id);
    }

    public static Outcome retract(ServerPlayer presenter) {
        ServerLevel level = presenter.serverLevel();
        Map<UUID, Session> sessions = SESSIONS.get(level.dimension());
        Session removed = sessions == null ? null : sessions.remove(presenter.getUUID());
        if (removed == null) {
            return fail(presenter, "当前没有正在展示的内容。");
        }
        String presenterMsg = "已收回向 " + removed.audienceName + " 出示的「" + removed.title + "」。";
        syncPlayer(presenter, presenterMsg);
        ServerPlayer audience = level.getServer().getPlayerList().getPlayer(removed.audienceUuid);
        if (audience != null && audience.level() == level) {
            syncPlayer(audience, removed.presenterName + " 已收回「" + removed.title + "」。");
        }
        return new Outcome(true, presenterMsg, removed.id);
    }

    /** Enforces immediate revocation on >5 blocks, LOS break, or source item mutation, plus live passive watch updates. */
    public static void tick(ServerLevel level) {
        Map<UUID, Session> sessions = SESSIONS.get(level.dimension());
        if (sessions != null && !sessions.isEmpty()) {
            List<Revoked> revoked = new ArrayList<>();
            Iterator<Session> it = sessions.values().iterator();
            while (it.hasNext()) {
                Session session = it.next();
                ServerPlayer presenter = level.getServer().getPlayerList().getPlayer(session.presenterUuid);
                ServerPlayer audience = level.getServer().getPlayerList().getPlayer(session.audienceUuid);
                String reason = validateActiveSession(level, presenter, audience, session);
                if (reason != null) {
                    it.remove();
                    revoked.add(new Revoked(session, reason));
                }
            }
            for (Revoked r : revoked) {
                notifyRevoked(level, r.session, r.reason);
            }
        }

        if (level.getGameTime() % 5 == 0) {
            Map<UUID, WatchedTarget> watchers = WATCHERS.get(level.dimension());
            if (watchers != null && !watchers.isEmpty()) {
                Iterator<Map.Entry<UUID, WatchedTarget>> it = watchers.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<UUID, WatchedTarget> entry = it.next();
                    ServerPlayer viewer = level.getServer().getPlayerList().getPlayer(entry.getKey());
                    ServerPlayer target = level.getServer().getPlayerList().getPlayer(entry.getValue().targetUuid);
                    if (viewer == null || target == null || viewer.level() != level || !canInteract(viewer, target)) {
                        it.remove();
                        continue;
                    }
                    PlayerInspectionView fresh = buildInspection(viewer, target);
                    if (!fresh.equals(entry.getValue().lastSnapshot)) {
                        entry.getValue().lastSnapshot = fresh;
                        syncPlayer(viewer, "", fresh);
                    }
                }
            }
        }
    }

    private record Revoked(Session session, String reason) {}

    private static @Nullable String validateActiveSession(ServerLevel level, @Nullable ServerPlayer presenter,
                                                          @Nullable ServerPlayer audience, Session session) {
        if (presenter == null || audience == null || presenter.level() != level || audience.level() != level) {
            return "一方已离开现场，出示视图已立即收回。";
        }
        if (!canInteract(presenter, audience)) {
            return "超出五格范围或视线受阻，出示视图已立即收回。";
        }
        if (session.kind == PresentationView.KIND_CARD) {
            if (session.baiyuCard) {
                JourneyState journey = level.getData(ModAttachments.JOURNEY);
                if (journey.buildCardPresentation(presenter) == null) {
                    return "本趟旅程状态已变更，出示的名片已收回。";
                }
            }
            return null;
        }
        int maxSlot = PlayerGiftService.maxGiftSlot(presenter);
        if (session.sourceSlot < 0 || session.sourceSlot >= maxSlot) {
            return "出示物件栏位已变动，出示视图已立即收回。";
        }
        ItemStack current = presenter.getInventory().getItem(session.sourceSlot);
        if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, session.sourceSnapshot)) {
            return "原展示物件已变动或收起，出示视图已立即收回。";
        }
        if (session.kind == PresentationView.KIND_STORY_PROP) {
            JourneyState journey = level.getData(ModAttachments.JOURNEY);
            if (!journey.isValidStoryPropFor(presenter, current) || current.getCount() != session.sourceSnapshot.getCount()) {
                return "剧情物件账本状态已更新，出示视图已立即收回。";
            }
        } else if (session.kind == PresentationView.KIND_NOTE) {
            PlayerNoteState note = presenter.getData(ModAttachments.PLAYER_NOTE);
            if (!note.isWritten() || !Arrays.equals(note.getLines(), session.noteLinesSnapshot)) {
                return "便条内容已变更，出示视图已立即收回。";
            }
        }
        return null;
    }

    private static void notifyRevoked(ServerLevel level, Session session, String reason) {
        ServerPlayer presenter = level.getServer().getPlayerList().getPlayer(session.presenterUuid);
        ServerPlayer audience = level.getServer().getPlayerList().getPlayer(session.audienceUuid);
        if (presenter != null && presenter.level() == level) {
            syncPlayer(presenter, reason);
        }
        if (audience != null && audience.level() == level) {
            syncPlayer(audience, reason);
        }
    }

    public static void onPlayerLeave(ServerPlayer player) {
        onPlayerLeave(player.serverLevel(), player.getUUID());
    }

    public static void onPlayerLeave(ServerLevel level, UUID playerId) {
        Map<UUID, WatchedTarget> watchers = WATCHERS.get(level.dimension());
        if (watchers != null) {
            watchers.remove(playerId);
            watchers.entrySet().removeIf(e -> e.getValue().targetUuid.equals(playerId));
        }
        Map<UUID, Session> sessions = SESSIONS.get(level.dimension());
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        List<Session> removed = new ArrayList<>();
        Iterator<Session> it = sessions.values().iterator();
        while (it.hasNext()) {
            Session s = it.next();
            if (s.involves(playerId)) {
                it.remove();
                removed.add(s);
            }
        }
        for (Session s : removed) {
            notifyRevoked(level, s, "一方已离开，出示视图已收回。");
        }
    }

    public static void reset(ServerLevel level) {
        Map<UUID, WatchedTarget> watchers = WATCHERS.remove(level.dimension());
        if (watchers != null) {
            watchers.clear();
        }
        Map<UUID, Session> sessions = SESSIONS.remove(level.dimension());
        if (sessions != null && !sessions.isEmpty()) {
            sessions.clear();
            for (ServerPlayer player : level.players()) {
                syncPlayer(player, "");
            }
        }
    }

    public static void clearAll() {
        SESSIONS.clear();
        WATCHERS.clear();
    }

    public static void syncPlayer(ServerPlayer player, String feedback) {
        WatchedTarget watched = null;
        Map<UUID, WatchedTarget> watchers = WATCHERS.get(player.serverLevel().dimension());
        if (watchers != null) {
            watched = watchers.get(player.getUUID());
        }
        PlayerInspectionView inspection = null;
        if (watched != null) {
            ServerPlayer target = player.serverLevel().getServer().getPlayerList().getPlayer(watched.targetUuid);
            if (target != null && target.level() == player.level() && canInteract(player, target)) {
                inspection = buildInspection(player, target);
                watched.lastSnapshot = inspection;
            } else {
                watchers.remove(player.getUUID());
            }
        }
        syncPlayer(player, feedback, inspection);
    }

    private static void syncPlayer(ServerPlayer player, String feedback, @Nullable PlayerInspectionView inspection) {
        if (player.connection == null || !player.connection.hasChannel(ViewSyncS2CPayload.TYPE)) {
            return;
        }
        Map<UUID, Session> sessions = SESSIONS.get(player.serverLevel().dimension());
        List<PresentationView> views = new ArrayList<>();
        if (sessions != null) {
            UUID id = player.getUUID();
            for (Session s : sessions.values()) {
                if (s.presenterUuid.equals(id)) {
                    views.add(s.toView(false));
                } else if (s.audienceUuid.equals(id)) {
                    views.add(s.toView(true));
                }
            }
        }
        PacketDistributor.sendToPlayer(player, new ViewSyncS2CPayload(
                List.copyOf(views),
                inspection,
                feedback == null ? "" : feedback
        ));
    }

    public static int activeSessionCount(ServerLevel level) {
        Map<UUID, Session> sessions = SESSIONS.get(level.dimension());
        return sessions == null ? 0 : sessions.size();
    }

    private static Outcome fail(ServerPlayer actor, String reason) {
        syncPlayer(actor, reason);
        return new Outcome(false, reason, null);
    }
}
