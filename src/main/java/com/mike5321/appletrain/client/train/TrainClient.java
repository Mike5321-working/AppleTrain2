package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.Journey;
import com.mike5321.appletrain.train.TrainBox;
import com.mike5321.appletrain.train.TrainNetwork;
import com.mike5321.appletrain.train.TrainControl;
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
    private @Nullable TrainTemplate marked;
    private final SideRenderer side = new SideRenderer();
    private final SceneRenderer scenery = new SceneRenderer();
    private BlockPos first, second;
    private String mode = "SELECT";
    private boolean placing;
    private static int readyGuideTicks;

    static void showReadyZone() {
        readyGuideTicks = 20 * 30;
        Minecraft.getInstance().setScreen(null);
    }

    private TrainClient() {}

    public static void register(IEventBus modBus) {
        TrainClient client = new TrainClient();
        NeoForge.EVENT_BUS.addListener(client::build);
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
        if (packet.getString("Kind").equals("Dismiss")) {
            if (mc.screen instanceof ControlScreen) mc.setScreen(null);
            return;
        }
        if (Workshop.is(level) && packet.getString("Kind").equals("Selection")) {
            marked = packet.contains("Template") ? TrainTemplate.load(packet.getCompound("Template")) : null;
            first = packet.contains("First") ? BlockPos.of(packet.getLong("First")) : null;
            second = packet.contains("Second") ? BlockPos.of(packet.getLong("Second")) : null;
            mode = packet.getString("Mode");
            return;
        }
        TrainView view = view();
        if (level.dimension() != Level.OVERWORLD || view == null || !packet.hasUUID("Run")
                || !view.run().equals(packet.getUUID("Run"))) return;
        if (packet.getString("Kind").equals("Side")) {
            side.accept(level, view, packet);
        } else if (packet.getString("Kind").equals("Manifest")) {
            scenery.manifest(level, view, packet);
            if (!packet.contains("Landing") || view.platform() == null || view.stationEnd() != packet.getLong("StationEnd")) return;
            BlockPos feet = BlockPos.of(packet.getLong("Landing"));
            if (view.platform().contains(feet) && level.hasChunkAt(feet)
                    && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)
                    && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) {
                PacketDistributor.sendToServer(new TrainNetwork.Request(view.run(), "", view.stationEnd()));
            }
        } else if (packet.getString("Kind").equals("Blocks")) {
            scenery.receive(packet);
        }
    }

    private void build(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !event.isUseItem()) return;
        if (Workshop.is(mc.level)
                && ModItems.isWorkshopSelectionTool(mc.player.getItemInHand(event.getHand()))) {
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
        scenery.tick(view());
        side.update(mc.level, view());
    }

    private static boolean editing(Minecraft mc) {
        return mc.level != null && mc.player != null && Workshop.is(mc.level)
                && (ModItems.isWorkshopSelectionTool(mc.player.getMainHandItem())
                || ModItems.isWorkshopSelectionTool(mc.player.getOffhandItem()));
    }

    private @Nullable TrainBox selection(Minecraft mc) {
        if (first == null) return null;
        BlockPos end = second;
        if (end == null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            end = hit.getBlockPos();
        }
        return new TrainBox(first, end == null ? first : end);
    }

    private void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (editing(mc)) {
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
            if (readyGuideTicks > 0 && view == null && map != null) {
                Vec3 eye = event.getCamera().getPosition();
                var box = map.getReadyArea();
                var buffers = mc.renderBuffers().bufferSource();
                LevelRenderer.renderLineBox(event.getPoseStack(), buffers.getBuffer(RenderType.lines()),
                        box.move(eye.scale(-1)), .45f, 1f, .75f, 1f);
                buffers.endBatch(RenderType.lines());
                drawLabel(mc, event, box.getCenter(), eye, "准备区 · 冒险模式站进绿框", 0xff78dfbe);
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
        if (editing(mc)) {
            TrainBox box = selection(mc);
            BlockPos aimed = mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    ? hit.getBlockPos() : null;
            boolean holdingMarker = mc.player.getMainHandItem().is(ModItems.COMPONENT_MARKER.get());
            String stepLine;
            String detailLine = "";
            if (mode.equals("SELECT")) {
                if (holdingMarker) {
                    stepLine = marked == null
                            ? "右键已保存模板的方块自动选中并标注  ·  右键空气切换模板"
                            : "当前模板 " + marked.name() + " · 右键空气打开【车厢组件标记器】";
                    detailLine = "潜行右键取消高亮  ·  支持车厢地板/出生点/端口";
                } else if (first == null) {
                    stepLine = "① 右键方块定第 1 角  ·  右键空气打开【列车选区与模板器】";
                    detailLine = "虚空中可在模板器内新建空白羊毛框、生成骨架，或用脚下位置定角";
                } else if (second == null) {
                    stepLine = "② 移动准星查看范围，右键对角方块定第 2 角  ·  潜行右键取消";
                    detailLine = box == null ? "" : "当前预览 " + box.dimensions();
                } else {
                    stepLine = marked == null ? "③ 已锁定选区 " + (box == null ? "" : box.dimensions()) + "  ·  右键空气保存为车厢"
                            : "正在查看 " + marked.name() + " · " + marked.box().dimensions();
                    detailLine = marked != null ? "右键重新选角 · 右键空气打开模板器可放置羊毛边框" : "潜行右键取消 · 右键空气打开模板器保存或加羊毛边框";
                }
            } else {
                stepLine = Component.translatable("appletrain.controller." + mode.toLowerCase(Locale.ROOT)).getString();
                if (marked != null && aimed != null) {
                    BlockPos local = marked.box().local(aimed);
                        detailLine = "局部坐标 (" + local.toShortString() + ")  ·  潜行右键取消";
                } else {
                    detailLine = "右键目标方块确认  ·  潜行右键取消";
                }
            }
            String axisLine = "车厢方向：-X(西) 车头 ←→ +X(东) 车尾  |  北侧门 -Z · 南侧门 +Z";
            int boxW = Math.max(mc.font.width(stepLine), Math.max(mc.font.width(detailLine), mc.font.width(axisLine))) + 14;
            int boxH = detailLine.isEmpty() ? 32 : 44;
            gui.fill(4, 4, 4 + boxW, 4 + boxH, 0xb80b1c22);
            gui.fill(4, 4, 6, 4 + boxH, 0xff78dfbe);
            gui.drawString(mc.font, stepLine, 10, 8, 0xff78dfbe);
            int nextY = 21;
            if (!detailLine.isEmpty()) {
                gui.drawString(mc.font, detailLine, 10, nextY, 0xffe9f2ee);
                nextY += 12;
            }
            gui.drawString(mc.font, axisLine, 10, nextY, 0xffa2bdc2);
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
}
