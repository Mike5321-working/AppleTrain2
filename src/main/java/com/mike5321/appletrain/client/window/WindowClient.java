package com.mike5321.appletrain.client.window;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.state.world.TrainState;
import com.mojang.brigadier.arguments.LongArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;

import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.registries.BuiltInRegistries;
import static com.mike5321.appletrain.client.window.WindowRoute.*;

/** Opt-in local scenery only. No commands, entities, or block edits are sent to a server. */
public final class WindowClient {
    private enum Mode { OFF, PREVIEW, LIVE, CABIN, REVIEW }
    private static Mode mode = Mode.OFF;
    private static WindowRenderer renderer;
    private static CabinPass cabinPass;
    private static ClientLevel level;
    private static long seed, ticks;
    private static boolean dual = true;
    private static int adjacentSide = 1;
    private static Vec3 anchor;
    private static double metres;
    private static int lastSpeed;
    private WindowClient() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(WindowClient::commands);
        NeoForge.EVENT_BUS.addListener(WindowClient::render);
    }

    private static void commands(RegisterClientCommandsEvent event) {
        var root = Commands.literal("atview");
        for (var option : new Mode[]{Mode.PREVIEW, Mode.LIVE}) {
            String name = option == Mode.PREVIEW ? "preview" : "live";
            root.then(Commands.literal(name)
                    .executes(c -> start(option, option == Mode.PREVIEW ? SAMPLE : ThreadLocalRandom.current().nextInt(1_000_000)))
                    .then(Commands.argument("seed", LongArgumentType.longArg())
                            .executes(c -> start(option, LongArgumentType.getLong(c, "seed")))));
        }
        var review = Commands.literal("review").executes(c -> review(Stop.START));
        for (Stop stop : Stop.values()) {
            review.then(Commands.literal(stop.command()).executes(c -> review(stop)));
        }
        root.then(review);
        root.then(Commands.literal("cabin")
                .executes(c -> startCabin(SAMPLE))
                .then(Commands.argument("seed", LongArgumentType.longArg())
                        .executes(c -> startCabin(LongArgumentType.getLong(c, "seed")))));
        root.then(Commands.literal("single").executes(c -> tracks(false)));
        root.then(Commands.literal("double").executes(c -> tracks(true)));
        root.then(Commands.literal("lane")
                .then(Commands.literal("1").executes(c -> lane(1)))
                .then(Commands.literal("2").executes(c -> lane(-1))));
        root.then(Commands.literal("off").executes(c -> { stop(); return 1; }));
        event.getDispatcher().register(root);
    }

    /** Review always starts on the same line so replays are comparable. */
    private static int review(Stop stop) {
        boolean inCar = seated() && Minecraft.getInstance().options.getCameraType().isFirstPerson();
        stop();
        mode = inCar ? Mode.CABIN : Mode.REVIEW;
        level = Minecraft.getInstance().level;
        ticks = stop.tick();
        seed = SAMPLE;
        dual = true;
        adjacentSide = 1;
        message((inCar ? "车厢视角 · 看南窗" : "全屏窗景") + "  ·  " + seed + "  ·  /atview off");
        return 1;
    }

    private static int lane(int side) {
        adjacentSide = side;
        message(side == 1 ? "1 号线 · 邻车在南侧" : "2 号线 · 邻车在北侧");
        return 1;
    }

    private static int tracks(boolean enable) {
        dual = enable;
        message(enable ? "双线会车已启用" : "单线风景已启用");
        return 1;
    }

    private static int start(Mode option, long routeSeed) {
        stop();
        level = Minecraft.getInstance().level;
        mode = option;
        seed = routeSeed;
        message((mode == Mode.PREVIEW ? "窗景预览" : "跟随 AppleTrain 发车") + "  ·  " + seed + "  ·  /atview off");
        return 1;
    }

    static boolean seated() {
        Minecraft mc=Minecraft.getInstance();
        if (mc.player==null || mc.player.getVehicle()==null) return false;
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(mc.player.getVehicle().getType());
        return id.toString().equals("create:carriage_contraption") || id.toString().equals("appletrain:seat");
    }

    private static int startCabin(long routeSeed) {
        if (!seated()) {
            message("请先坐上 Create 列车座椅或 AppleTrain 座位");
            return 0;
        }
        stop();
        level=Minecraft.getInstance().level;
        mode=Mode.CABIN;
        seed=routeSeed;
        message("车窗外景  ·  " + seed + "  ·  /atview off");
        return 1;
    }

    private static void message(String text) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(Component.literal(text),true);
    }

    static void stop() {
        if (cabinPass!=null) {
            cabinPass.close();
            cabinPass=null;
        }
        mode = Mode.OFF;
        anchor = null;
        level = null;
        ticks = 0;
        metres = 0;
        lastSpeed = 0;
        if (renderer != null) {
            renderer.close();
            renderer = null;
        }
    }

    public static void disconnect() {
        stop();
        dual = true;
        adjacentSide = 1;
    }

    public static boolean live() {
        return mode == Mode.LIVE && anchor != null && level == Minecraft.getInstance().level;
    }

    public static void tick(ClientLevel current, TrainState train) {
        if (mode == Mode.OFF) return;
        if (current != level) { stop(); return; }
        ticks++;
        if (mode == Mode.CABIN) {
            if (!seated()) stop();
            return;
        }
        if (mode == Mode.PREVIEW || mode == Mode.REVIEW) {
            if (ticks >= (mode == Mode.REVIEW ? REVIEW_SECONDS : PREVIEW_SECONDS) * 20L) stop();
            return;
        }
        var state = ClientStateCache.getGameState();
        if (train.modular() || state == null || !(state.getMapEffect() instanceof HarpyExpressTrainMapEffect)) {
            anchor = null;
            lastSpeed = 0;
            metres = 0;
            return;
        }
        if (anchor == null && train.getSpeed() > 0)
            anchor = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        metres = advance(metres,lastSpeed,.05);
        lastSpeed = train.getSpeed();
    }

    private static void render(RenderLevelStageEvent event) {
        if (mode == Mode.OFF) return;
        boolean preview = mode == Mode.PREVIEW || mode == Mode.REVIEW;
        boolean cabin = mode == Mode.CABIN;
        if (event.getStage() != ((preview || cabin) ? RenderLevelStageEvent.Stage.AFTER_LEVEL : RenderLevelStageEvent.Stage.AFTER_SKY)) return;
        Minecraft mc = Minecraft.getInstance();
        if (level != mc.level) { stop(); return; }
        if (!preview && !cabin && !live()) return;
        if (cabin && (!seated() || !mc.options.getCameraType().isFirstPerson()
                || event.getCamera().getEntity()!=mc.player)) return;
        double partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        double seconds = (ticks + partial) / 20.0;
        try {
            if (renderer == null) renderer = new WindowRenderer();
            if (cabin) {
                if (cabinPass==null) cabinPass=new CabinPass();
                cabinPass.draw(renderer,WindowRoute.cabin(seed,seconds,dual),
                        event.getProjectionMatrix(),event.getModelViewMatrix(),adjacentSide);
                return;
            }
            if (preview) {
                float aspect = (float)mc.getWindow().getWidth()/mc.getWindow().getHeight();
                Frame route = mode == Mode.REVIEW ? WindowRoute.cabin(seed,seconds,dual) : preview(seed,seconds,dual);
                renderer.render(route, WindowRenderer.sideView(aspect),false,0,0);
                return;
            }
            var train = ClientStateCache.getTrainState();
            if (train == null) return;
            Vec3 offset = event.getCamera().getPosition().subtract(anchor);
            // The legacy map faces -X. Convert from virtual mileage to carriage-local coordinates.
            double x = advance(metres,lastSpeed,partial/20) - offset.x;
            float snow = train.getSnowFlag() ? climate(seed,x,Region.ALPINE) : 0;
            float dusk = train.getTimeOfDay()==TrainState.TimeOfDay.SUNDOWN ? 1 : climate(seed,x,Region.AMBER);
            float night = train.getTimeOfDay()==TrainState.TimeOfDay.NIGHT ? 1 : 0;
            Frame f = new Frame(seed,x,seconds,snow,dusk,night,train.isFoggy()?.65f:0,dual);
            // Extend only the scenic far plane. Short game render distances must not clip the peaks.
            Matrix4f vp = new Matrix4f(event.getProjectionMatrix()).m22(-1.0001f)
                    .mul(event.getModelViewMatrix()).rotateY((float)Math.PI);
            renderer.render(f,vp,true,(float)Math.clamp(offset.y,-2,2),(float)Math.clamp(-offset.z,-3,3),adjacentSide);
        } catch (RuntimeException error) {
            AppleTrainMod.LOGGER.error("Window scenery disabled",error);
            stop();
            message("窗景渲染不可用，已恢复原有背景");
        }
    }
}
