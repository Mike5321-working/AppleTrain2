package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.Journey;
import com.mike5321.appletrain.train.TrainBox;
import com.mike5321.appletrain.train.TrainNetwork;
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
    private final SceneRenderer scenery = new SceneRenderer();
    private BlockPos first, second;
    private String mode = "SELECT";

    private TrainClient() {}

    public static void register(IEventBus modBus) {
        TrainClient client = new TrainClient();
        TrainNetwork.installClient(client::receive);
        modBus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener(
                (ResourceManagerReloadListener) manager -> client.scenery.clear()));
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
        mode = "SELECT";
        scenery.clear();
    }

    private static @Nullable TrainView view() {
        var state = ClientStateCache.getTrainState();
        return state == null ? null : state.view();
    }

    private void receive(CompoundTag packet) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        if (Workshop.is(level) && packet.getString("Kind").equals("Selection")) {
            first = packet.contains("First") ? BlockPos.of(packet.getLong("First")) : null;
            second = packet.contains("Second") ? BlockPos.of(packet.getLong("Second")) : null;
            mode = packet.getString("Mode");
            return;
        }
        TrainView view = view();
        if (level.dimension() != Level.OVERWORLD || view == null || !packet.hasUUID("Run")
                || !view.run().equals(packet.getUUID("Run"))) return;
        if (packet.getString("Kind").equals("Manifest")) {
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

    private void tick(ClientTickEvent.Post event) {
        scenery.tick(view());
    }

    private static boolean editing(Minecraft mc) {
        return mc.level != null && Workshop.is(mc.level) && mc.player != null
                && mc.player.isHolding(ModItems.TRAIN_CONTROLLER.get());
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
            buffers.endBatch(RenderType.lines());
        } else if (mc.level != null && mc.level.dimension() == Level.OVERWORLD) {
            TrainView view = view();
            if (view != null && view.nearby(event.getCamera().getPosition(), 96)) scenery.render(event, mc.level, view);
        }
    }

    private void hud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.level == null) return;
        var gui = event.getGuiGraphics();
        if (editing(mc)) {
            TrainBox box = selection(mc);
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
        if (diagnostic != null) gui.drawString(mc.font, diagnostic, 6, 19, 0xffdd88);
    }
}
