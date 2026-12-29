package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.Journey;
import com.mike5321.appletrain.train.TrainBox;
import com.mike5321.appletrain.train.TrainNetwork;
import com.mike5321.appletrain.train.TrainControl;
import com.mike5321.appletrain.train.TrainTemplate;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;
import com.mike5321.appletrain.train.TrainView;
import com.mike5321.appletrain.train.Workshop;
import com.mike5321.appletrain.train.Yard;
import net.neoforged.neoforge.client.event.InputEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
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
    private static final KeyMapping YARD_KEY = new KeyMapping("key.appletrain.yard", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_Y, "category.appletrain.keybinds");
    private static final KeyMapping POWER_KEY = new KeyMapping("key.appletrain.power", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_U, "category.appletrain.keybinds");
    private static final KeyMapping FIRE_KEY = new KeyMapping("key.appletrain.fire", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G, "category.appletrain.keybinds");
    private static final KeyMapping EDIT_KEY = new KeyMapping("key.appletrain.editor", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K, "category.appletrain.keybinds");
    private @Nullable TrainTemplate marked;
    private final SideRenderer side = new SideRenderer();
    private final SceneRenderer scenery = new SceneRenderer();
    private BlockPos first, second, fault, corner;
    private @Nullable TrainBox envelope;
    private String mode = "SELECT";
    private boolean erasing, placing;

    private TrainClient() {}

    public static void register(IEventBus modBus) {
        TrainClient client = new TrainClient();
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(POWER_KEY));
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(FIRE_KEY));
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(EDIT_KEY));
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(YARD_KEY));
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
        first = second = fault = corner = null;
        envelope = null;
        marked = null;
        erasing = placing = false;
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
        if (packet.getString("Kind").equals("Yard")) {
            if (mc.screen instanceof YardScreen panel) panel.receive(packet);
            else if (packet.getBoolean("Open")) mc.setScreen(new YardScreen(packet));
            return;
        }
        if (Yard.building(level) && packet.getString("Kind").equals("YardTool")) {
            marked = TrainTemplate.load(packet.getCompound("Template"));
            envelope = TrainBox.load(packet.getCompound("Envelope"));
            fault = packet.contains("Fault") ? BlockPos.of(packet.getLong("Fault")) : null;
            corner = packet.contains("First") ? BlockPos.of(packet.getLong("First")) : null;
            first = marked.box().min();
            second = marked.box().max();
            mode = packet.getString("Mode");
            return;
        }
        if (packet.getString("Kind").equals("Power")) {
            if (mc.screen instanceof PowerScreen panel) panel.receive(packet);
            else if (packet.getBoolean("Open")) mc.setScreen(new PowerScreen(packet));
            return;
        }
        if (packet.getString("Kind").equals("Editor")) {
            if (mc.screen instanceof EditorScreen editor) editor.receive(packet);
            else if (packet.getBoolean("Open")) mc.setScreen(new EditorScreen(packet));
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
        if (!Yard.railway(level) || view == null || !packet.hasUUID("Run")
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
        if (mc.level == null || mc.player == null || (!event.isAttack() && !event.isUseItem())) return;
        if (Workshop.is(mc.level) && event.isUseItem()
                && mc.player.getItemInHand(event.getHand()).is(ModItems.TRAIN_CONTROLLER.get())) {
            // Keep the vanilla hit packet for the first click, suppress its repeats until release.
            if (placing) {
                event.setCanceled(true);
                event.setSwingHand(false);
            }
            placing = true;
            return;
        }
        if (!Yard.building(mc.level)) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.getHand() == InteractionHand.MAIN_HAND && mc.screen == null) {
            // Holding attack also fires on continued mining. Never dig through the next block
            // (or consume both corners of a selection) with one physical button press.
            if (event.isAttack()) {
                if (erasing) return;
                erasing = true;
            } else {
                if (placing) return;
                placing = true;
            }
            TrainControl.send(event.isAttack() ? "yard.erase" : "yard.use", 0);
        }
    }

    private void requestShot() {
        TrainView current = view();
        if (current != null && current.mode() == Journey.Mode.STANDALONE) TrainControl.send("fire", 0, current.run().toString());
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.keyAttack.isDown()) erasing = false;
        if (!mc.options.keyUse.isDown()) placing = false;
        while (YARD_KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null) TrainControl.send("yard", 0);
        }
        while (POWER_KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null) TrainControl.send("power", 0);
        }
        while (FIRE_KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null) requestShot();
        }
        while (EDIT_KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null) TrainControl.send("editor", 0);
        }
        scenery.tick(view());
        side.update(mc.level, view());
    }

    private static boolean editing(Minecraft mc) {
        return mc.level != null && mc.player != null && (Yard.building(mc.level)
                || Workshop.is(mc.level) && mc.player.isHolding(ModItems.TRAIN_CONTROLLER.get()));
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
            LevelRenderer.renderLineBox(event.getPoseStack(), buffers.getBuffer(RenderType.lines()),
                    box.bounds().inflate(0.005).move(-eye.x, -eye.y, -eye.z), 0.2f, 1f, second == null ? 0.4f : 1f, 1f);
            if (marked != null) drawMarkers(mc, event, marked, eye);
            if (envelope != null) {
                var lines = buffers.getBuffer(RenderType.lines());
                var pose = event.getPoseStack();
                Vec3 shift = eye.scale(-1);
                LevelRenderer.renderLineBox(pose, lines, envelope.bounds().inflate(.05).move(shift), .25f, .55f, 1f, 1f);
                var aisle = new TrainBox(box.min().offset(0, 3, 4), box.max().offset(0, -2, -4));
                LevelRenderer.renderLineBox(pose, lines, aisle.bounds().deflate(.03).move(shift), .21f, 1f, .5f, 1f);
                if (corner != null) LevelRenderer.renderLineBox(pose, lines, new AABB(corner).inflate(.04).move(shift), 1f, .9f, .2f, 1f);
                if (fault != null) LevelRenderer.renderLineBox(pose, lines, new AABB(fault).inflate(.06).move(shift), 1f, .15f, .12f, 1f);
            }
            buffers.endBatch(RenderType.lines());
        } else if (mc.level != null && Yard.railway(mc.level)) {
            TrainView view = view();
            if (view != null && view.nearby(event.getCamera().getPosition(), 96)) scenery.render(event, mc.level, view, side);
        }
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
            if (Yard.building(mc.level)) {
                String target = "";
                if (box != null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                    target = "    (" + box.local(hit.getBlockPos()).toShortString() + ")";
                }
                gui.drawString(mc.font, box == null ? "Y  打开造车面板" : mode + target, 6, 6, 0x78dfbe);
                gui.drawString(mc.font, "Y 面板   右键建造/标记   潜行替换   左键拆除/取消", 6, 20, 0xe9f2ee);
                if (fault != null) gui.drawString(mc.font, "待修正  " + fault.toShortString(), 6, 34, 0xff9986);
                return;
            }
            Component label = Component.translatable("appletrain.controller." + mode.toLowerCase(Locale.ROOT));
            gui.drawCenteredString(mc.font, label.copy().append(box == null ? "" : "  " + box.dimensions()),
                    gui.guiWidth() / 2, gui.guiHeight() - 60, 0x77ffff);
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
