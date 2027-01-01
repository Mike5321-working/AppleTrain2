package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.item.TrainToolItem;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.Journey;
import com.mike5321.appletrain.train.TrainBox;
import com.mike5321.appletrain.train.TrainControl;
import com.mike5321.appletrain.train.TrainNetwork;
import com.mike5321.appletrain.train.TrainTemplate;
import com.mike5321.appletrain.train.TrainView;
import com.mike5321.appletrain.train.Workshop;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** Client-only hooks. The server owns the selection, the odometer and the station interlock. */
public final class TrainClient {
    private static final AABB DEFAULT_TRAIN_REL = new AABB(0, -2, -4, 16, 5, 5);

    private @Nullable TrainTemplate marked;
    private final SideRenderer side = new SideRenderer();
    private final SceneRenderer scenery = new SceneRenderer();
    private BlockPos first, second;
    private String mode = "SELECT";
    private boolean placing;
    private static int readyGuideTicks;

    // Overworld wand live preview state synced via ArenaGuide
    private @Nullable BlockPos arenaFirst;
    private String previewPlanName = "";
    private @Nullable BlockPos previewOrigin;
    private AABB previewRelBox = DEFAULT_TRAIN_REL;

    static void showReadyZone() {
        readyGuideTicks = 20 * 30;
        Minecraft.getInstance().setScreen(null);
    }

    private TrainClient() {}

    public static void register(IEventBus modBus) {
        TrainClient client = new TrainClient();
        NeoForge.EVENT_BUS.addListener(client::build);
        NeoForge.EVENT_BUS.addListener(client::onScroll);
        TrainNetwork.installClient(client::receive);
        modBus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener(
                (ResourceManagerReloadListener) manager -> { client.scenery.clear(); client.side.release(); }));
        NeoForge.EVENT_BUS.addListener(client::render);
        NeoForge.EVENT_BUS.addListener(client::hud);
        NeoForge.EVENT_BUS.addListener(client::tick);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> client.reset());
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel().isClientSide()) client.reset();
        });
    }

    private void reset() {
        first = second = null;
        marked = null;
        placing = false;
        readyGuideTicks = 0;
        mode = "SELECT";
        arenaFirst = null;
        previewPlanName = "";
        previewOrigin = null;
        previewRelBox = DEFAULT_TRAIN_REL;
        scenery.clear();
        side.clear();
    }

    private static @Nullable TrainView view() {
        var state = ClientStateCache.getTrainState();
        return state == null ? null : state.view();
    }

    private void receive(CompoundTag packet) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        Minecraft mc = Minecraft.getInstance();
        String kind = packet.getString("Kind");
        if (kind.equals("Console")) {
            mc.setScreen(new ControlScreen(packet));
            return;
        }
        if (kind.equals("Editor") || kind.equals("Dispatch")) {
            if (mc.screen instanceof ControlScreen console) console.receive(kind, packet);
            return;
        }
        if (kind.equals("Dismiss")) {
            if (mc.screen instanceof ControlScreen) mc.setScreen(null);
            return;
        }
        if (kind.equals("ArenaGuide")) {
            arenaFirst = packet.contains("First") ? BlockPos.of(packet.getLong("First")) : null;
            int ticks = packet.getInt("ShowTicks");
            if (ticks > 0) readyGuideTicks = Math.max(readyGuideTicks, ticks);
            if (packet.contains("PlanName") && packet.contains("Origin")) {
                previewPlanName = packet.getString("PlanName");
                previewOrigin = BlockPos.of(packet.getLong("Origin"));
                previewRelBox = new AABB(
                        packet.getDouble("MinX"), packet.getDouble("MinY"), packet.getDouble("MinZ"),
                        packet.getDouble("MaxX"), packet.getDouble("MaxY"), packet.getDouble("MaxZ"));
            } else {
                previewPlanName = "";
                previewOrigin = null;
                previewRelBox = DEFAULT_TRAIN_REL;
            }
            return;
        }
        if (Workshop.is(level) && kind.equals("Selection")) {
            marked = packet.contains("Template") ? TrainTemplate.load(packet.getCompound("Template")) : null;
            first = packet.contains("First") ? BlockPos.of(packet.getLong("First")) : null;
            second = packet.contains("Second") ? BlockPos.of(packet.getLong("Second")) : null;
            mode = packet.getString("Mode");
            return;
        }
        TrainView view = view();
        if (level.dimension() != Level.OVERWORLD || view == null || !packet.hasUUID("Run")
                || !view.run().equals(packet.getUUID("Run"))) return;
        if (kind.equals("Side")) {
            side.accept(level, view, packet);
        } else if (kind.equals("Manifest")) {
            scenery.manifest(level, view, packet);
            if (!packet.contains("Landing") || view.platform() == null || view.stationEnd() != packet.getLong("StationEnd")) return;
            BlockPos feet = BlockPos.of(packet.getLong("Landing"));
            if (view.platform().contains(feet) && level.hasChunkAt(feet)
                    && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)
                    && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) {
                PacketDistributor.sendToServer(new TrainNetwork.Request(view.run(), "", view.stationEnd()));
            }
        } else if (kind.equals("Blocks")) {
            scenery.receive(packet);
        }
    }

    private void onScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || mc.level == null) return;
        if (!mc.player.isShiftKeyDown()) return;
        ItemStack held = heldWand(mc);
        if (held.isEmpty()) return;
        double delta = event.getScrollDeltaY();
        if (Math.abs(delta) < 0.01) return;
        event.setCanceled(true);
        TrainControl.send("wand.cycle", 0, delta > 0 ? "-1" : "1");
    }

    private void build(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !event.isUseItem()) return;
        boolean inWandDim = Workshop.is(mc.level) || mc.level.dimension() == Level.OVERWORLD;
        if (inWandDim && ModItems.isTrainWand(mc.player.getItemInHand(event.getHand()))) {
            // Keep the vanilla hit packet for the first click, suppress its repeats until release.
            if (placing) {
                event.setCanceled(true);
                event.setSwingHand(false);
            }
            placing = true;
        }
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (readyGuideTicks > 0) readyGuideTicks--;
        if (!mc.options.keyUse.isDown()) placing = false;
        while (ClientStateCache.CONSOLE_KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null && mc.level != null) {
                TrainControl.send("console.open", 0);
            }
        }
        scenery.tick(view());
        side.update(mc.level, view());
    }

    private static ItemStack heldWand(Minecraft mc) {
        if (mc.player == null) return ItemStack.EMPTY;
        if (ModItems.isTrainWand(mc.player.getMainHandItem())) return mc.player.getMainHandItem();
        if (ModItems.isTrainWand(mc.player.getOffhandItem())) return mc.player.getOffhandItem();
        return ItemStack.EMPTY;
    }

    private static boolean editingWorkshop(Minecraft mc) {
        return mc.level != null && mc.player != null && Workshop.is(mc.level) && !heldWand(mc).isEmpty();
    }

    private static boolean editingOverworld(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.level.dimension() == Level.OVERWORLD && !heldWand(mc).isEmpty();
    }

    private @Nullable TrainBox selection(Minecraft mc) {
        if (first == null) return null;
        BlockPos end = second;
        if (end == null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            end = hit.getBlockPos();
        }
        return new TrainBox(first, end == null ? first : end);
    }

    private static @Nullable BlockPos aimedOverworldPick(Minecraft mc) {
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockPos clicked = hit.getBlockPos();
        return mc.level.getBlockState(clicked).getCollisionShape(mc.level, clicked).isEmpty()
                ? clicked : clicked.relative(hit.getDirection());
    }

    private void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (editingWorkshop(mc)) {
            TrainBox box = selection(mc);
            if (box == null) return;
            Vec3 eye = event.getCamera().getPosition();
            var buffers = mc.renderBuffers().bufferSource();
            var pose = event.getPoseStack();
            LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()),
                    box.bounds().inflate(0.005).move(-eye.x, -eye.y, -eye.z), 0.2f, 1f, second == null ? 0.4f : 1f, 1f);
            if (marked != null) drawMarkers(mc, event, marked, eye);
            drawWorkshopGuides(mc, event, box, eye);
            buffers.endBatch(RenderType.lines());
        } else if (mc.level != null && mc.level.dimension() == Level.OVERWORLD) {
            TrainView view = view();
            var map = ClientStateCache.getMapVariables();
            ItemStack wand = heldWand(mc);
            boolean showOverlays = view == null && map != null && (!wand.isEmpty() || readyGuideTicks > 0);
            if (showOverlays) {
                Vec3 eye = event.getCamera().getPosition();
                var buffers = mc.renderBuffers().bufferSource();
                var pose = event.getPoseStack();
                var lines = buffers.getBuffer(RenderType.lines());

                // 1. Saved Ready Area (mint green)
                var readyBox = map.getReadyArea();
                LevelRenderer.renderLineBox(pose, lines, readyBox.move(eye.scale(-1)), .45f, 1f, .75f, 1f);

                // 2. Saved Lobby Spawn Point (gold 1x2 pillar)
                BlockPos lobbyPos = BlockPos.containing(map.getSpawnPos().pos);
                AABB lobbyPillar = new AABB(lobbyPos).expandTowards(0, 1, 0).deflate(.05);
                LevelRenderer.renderLineBox(pose, lines, lobbyPillar.move(eye.scale(-1)), 1f, .80f, .35f, 1f);

                // 3. Saved Play Area (soft cyan)
                var playBox = map.getPlayArea();
                LevelRenderer.renderLineBox(pose, lines, playBox.move(eye.scale(-1)), .35f, .75f, 1f, .7f);

                // 4. Live Wand Cursor Preview
                BlockPos pick = !wand.isEmpty() ? aimedOverworldPick(mc) : null;
                String owMode = !wand.isEmpty() ? TrainToolItem.overworldMode(wand) : "";
                AABB ghostTrain = null;
                if (pick != null) {
                    if (TrainToolItem.MODE_READY_AREA.equals(owMode)) {
                        if (arenaFirst != null) {
                            int minX = Math.min(arenaFirst.getX(), pick.getX());
                            int minY = Math.min(arenaFirst.getY(), pick.getY());
                            int minZ = Math.min(arenaFirst.getZ(), pick.getZ());
                            int maxX = Math.max(arenaFirst.getX(), pick.getX());
                            int maxY = Math.max(arenaFirst.getY(), pick.getY());
                            int maxZ = Math.max(arenaFirst.getZ(), pick.getZ());
                            if (maxY - minY < 2) maxY = minY + 3;
                            AABB preview = AABB.encapsulatingFullBlocks(new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ));
                            LevelRenderer.renderLineBox(pose, lines, preview.inflate(.02).move(eye.scale(-1)), .2f, 1f, .45f, 1f);
                        } else {
                            LevelRenderer.renderLineBox(pose, lines, new AABB(pick).inflate(.02).move(eye.scale(-1)), .2f, 1f, .55f, 1f);
                        }
                    } else if (TrainToolItem.MODE_LOBBY.equals(owMode)) {
                        AABB preview = new AABB(pick).expandTowards(0, 1, 0).inflate(.02);
                        LevelRenderer.renderLineBox(pose, lines, preview.move(eye.scale(-1)), 1f, .9f, .3f, 1f);
                    } else if (TrainToolItem.MODE_TRAIN_ORIGIN.equals(owMode)) {
                        ghostTrain = previewRelBox.move(pick.getX(), pick.getY(), pick.getZ());
                        LevelRenderer.renderLineBox(pose, lines, ghostTrain.inflate(.02).move(eye.scale(-1)), .25f, .95f, 1f, 1f);
                    }
                }
                buffers.endBatch(RenderType.lines());

                drawLabel(mc, event, readyBox.getCenter(), eye, "准备区 · 冒险模式站进绿框", 0xff78dfbe);
                drawLabel(mc, event, lobbyPillar.getCenter().add(0, 1.1, 0), eye, "大厅返回点", 0xffffcd7b);
                if (previewOrigin != null) {
                    drawLabel(mc, event, Vec3.atCenterOf(previewOrigin).add(0, 2.2, 0), eye,
                            "当前列车起点 · " + previewPlanName, 0xff58bde9);
                }
                if (ghostTrain != null) {
                    double midY = ghostTrain.maxY + 1.0;
                    double midZ = (ghostTrain.minZ + ghostTrain.maxZ) * 0.5;
                    drawLabel(mc, event, new Vec3(ghostTrain.minX, midY, midZ), eye, "← 预览车头 (-X)", 0xff78dfbe);
                    drawLabel(mc, event, new Vec3(ghostTrain.maxX, midY, midZ), eye, "预览车尾 (+X) →", 0xffffcd7b);
                }
            }
            if (view != null && view.nearby(event.getCamera().getPosition(), 96)) scenery.render(event, mc.level, view, side);
        }
    }

    private void drawLabel(Minecraft mc, RenderLevelStageEvent event, Vec3 worldPos, Vec3 eye, String text, int colour) {
        if (worldPos.distanceToSqr(eye) > 96 * 96) return;
        var buffers = mc.renderBuffers().bufferSource();
        var pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(worldPos.x - eye.x, worldPos.y - eye.y, worldPos.z - eye.z);
        pose.mulPose(event.getCamera().rotation());
        pose.scale(.028f, -.028f, .028f);
        mc.font.drawInBatch(text, -mc.font.width(text) / 2f, 0, colour, false, pose.last().pose(),
                buffers, net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, 0xb011252d, 0xf000f0);
        pose.popPose();
    }

    private void drawWorkshopGuides(Minecraft mc, RenderLevelStageEvent event, TrainBox box, Vec3 eye) {
        double midY = box.max().getY() + 1.35;
        double midZ = (box.min().getZ() + box.max().getZ() + 1) * 0.5;
        drawLabel(mc, event, new Vec3(box.min().getX(), midY, midZ), eye, "← 车头 (-X)", 0xff78dfbe);
        drawLabel(mc, event, new Vec3(box.max().getX() + 1, midY, midZ), eye, "车尾 (+X) →", 0xffffcd7b);
    }

    private void drawMarkers(Minecraft mc, RenderLevelStageEvent event, TrainTemplate template, Vec3 eye) {
        var buffers = mc.renderBuffers().bufferSource();
        var pose = event.getPoseStack();
        TrainBox box = template.box();
        int index = 0;
        if (template.anchor() != null) {
            LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()),
                    new AABB(box.world(template.anchor())).inflate(.015).move(eye.scale(-1)), 1f, .7f, .1f, 1f);
        }
        for (var spawn : template.spawns()) {
            AABB outline = new AABB(box.world(spawn.feet())).expandTowards(0, 1, 0).deflate(.05);
            LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), outline.move(eye.scale(-1)), .3f, 1f, .4f, 1f);
        }
        for (var m : template.markers()) {
            index++;
            BlockPos pos = box.world(m.pos());
            if (pos.getCenter().distanceToSqr(eye) > 64 * 64) continue;
            Direction face = m.facing();
            AABB aperture = new AABB(pos).expandTowards(face.getAxis() == Direction.Axis.X ? 0 : m.width() - 1,
                    m.height() - 1, face.getAxis() == Direction.Axis.X ? m.width() - 1 : 0);
            LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), aperture.inflate(.02).move(eye.scale(-1)), 1f, .68f, .2f, 1f);
            if (m.clearance() > 0) {
                AABB outside = aperture.move(face.getStepX(), face.getStepY(), face.getStepZ())
                        .expandTowards(Vec3.atLowerCornerOf(face.getNormal()).scale(m.clearance() - 1));
                LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), outside.move(eye.scale(-1)), .3f, .85f, 1f, 1f);
            }
            String label = "#" + index + " " + m.name() + " " + face + "  Y" + pos.getY();
            pose.pushPose();
            pose.translate(pos.getX() + .5 - eye.x, pos.getY() + m.height() + .14 - eye.y, pos.getZ() + .5 - eye.z);
            pose.mulPose(event.getCamera().rotation());
            pose.scale(.025f, -.025f, .025f);
            mc.font.drawInBatch(label, -mc.font.width(label) / 2f, 0, 0xffffda96, false, pose.last().pose(),
                    buffers, net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, 0xa011252d, 0xf000f0);
            pose.popPose();
        }
    }

    private void hud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.level == null) return;
        var gui = event.getGuiGraphics();
        if (editingOverworld(mc)) {
            ItemStack wand = heldWand(mc);
            String owMode = TrainToolItem.overworldMode(wand);
            String modesBar = (TrainToolItem.MODE_READY_AREA.equals(owMode) ? "【圈选准备区】" : "圈选准备区")
                    + "  |  " + (TrainToolItem.MODE_LOBBY.equals(owMode) ? "【设大厅返回点】" : "设大厅返回点")
                    + "  |  " + (TrainToolItem.MODE_TRAIN_ORIGIN.equals(owMode) ? "【放列车起点】" : "放列车起点");
            String stepLine = switch (owMode) {
                case TrainToolItem.MODE_LOBBY -> "右键地面方块设为大厅返回点（局结束回到此处）";
                case TrainToolItem.MODE_TRAIN_ORIGIN -> "瞄准空域右键设置列车车头起点，并自动同步活动区与旁观点";
                default -> arenaFirst == null
                        ? "① 右键方块定准备区第 1 角（自动延展至 4 格高）"
                        : "② 已定第 1 角 @" + arenaFirst.toShortString() + " · 右键对角完成圈选（潜行右键取消）";
            };
            String tipLine = "潜行+滚轮 / 潜行右键空气切模式  ·  右键空气或按 K 打开【列车总控台】";
            drawWandHudBox(mc, gui, modesBar, stepLine, tipLine);
            return;
        }
        if (editingWorkshop(mc)) {
            TrainBox box = selection(mc);
            BlockPos aimed = mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    ? hit.getBlockPos() : null;
            String modesBar = ("SELECT".equals(mode) ? "【框选车厢】" : "框选车厢")
                    + "  |  " + ("ANCHOR".equals(mode) ? "【点地板基准】" : "点地板基准")
                    + "  |  " + ("SPAWN".equals(mode) ? "【点出生点】" : "点出生点")
                    + "  |  " + ("MARKER".equals(mode) ? "【查/标组件】" : "查/标组件");
            String stepLine;
            if ("SELECT".equals(mode)) {
                if (first == null) stepLine = "① 右键方块定第 1 角 · 右键空气打开【列车总控台】生成车厢或羊毛框";
                else if (second == null) stepLine = "② 右键对角定第 2 角" + (box == null ? "" : " · 当前 " + box.dimensions()) + " · 潜行右键取消";
                else stepLine = "③ 已锁定选区 " + (box == null ? "" : box.dimensions()) + " · 右键空气打开总控台保存为车厢";
            } else {
                stepLine = switch (mode) {
                    case "ANCHOR" -> "右键已保存车厢的【走廊地板】设定拼接高度基准";
                    case "SPAWN" -> "依次右键已保存车厢内的【可站立地板】添加玩家出生点";
                    default -> "右键已保存车厢打开组件标记页（或点选目标方块放置标记）";
                };
                if (marked != null && aimed != null) {
                    BlockPos local = marked.box().local(aimed);
                    stepLine += " · 局部 (" + local.toShortString() + ")";
                }
            }
            String axisLine = "潜行+滚轮切模式 · 车厢方向：-X(西) 车头 ←→ +X(东) 车尾 · 右键空气/按 K 开总控台";
            drawWandHudBox(mc, gui, modesBar, stepLine, axisLine);
            return;
        }
        TrainView view = view();
        if (view == null || !view.nearby(mc.player.position(), 8)) return;
        if (view.mode() != Journey.Mode.GAME) {
            String text = String.format(Locale.ROOT, "%s  %d km/h  %.1f m", view.route(), view.speed(),
                    mc.level.getData(ModAttachments.TRAIN_STATE).displayDistance(mc.getTimer().getGameTimeDeltaPartialTick(true)));
            gui.drawString(mc.font, text, 6, 6, 0xffffff);
        }
        var diagnostic = scenery.diagnostic();
        if (!side.status().isEmpty()) gui.drawString(mc.font, side.status(), 6, diagnostic != null ? 31 : 19, 0xffdd88);
        if (diagnostic != null) gui.drawString(mc.font, diagnostic, 6, 19, 0xffdd88);
    }

    private static void drawWandHudBox(Minecraft mc, net.minecraft.client.gui.GuiGraphics gui,
                                       String line1, String line2, String line3) {
        int boxW = Math.max(mc.font.width(line1), Math.max(mc.font.width(line2), mc.font.width(line3))) + 16;
        int boxH = 44;
        gui.fill(4, 4, 4 + boxW, 4 + boxH, 0xc00b1c22);
        gui.fill(4, 4, 6, 4 + boxH, 0xff78dfbe);
        gui.drawString(mc.font, line1, 10, 8, 0xffffcd7b);
        gui.drawString(mc.font, line2, 10, 21, 0xff78dfbe);
        gui.drawString(mc.font, line3, 10, 34, 0xffa2bdc2);
    }
}
