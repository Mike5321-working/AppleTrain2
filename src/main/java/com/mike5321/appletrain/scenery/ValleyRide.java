package com.mike5321.appletrain.scenery;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Opt-in first-person preview. It does not start a round or advance the map's scrolling clock. */
public final class ValleyRide {
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("appletrain", "valley"));
    private static final String RETURN = "appletrain:valley_return";
    private static final String VEHICLE = "appletrain.valley_cart";
    private static final String WEST = "appletrain.westbound";
    private static final String PAUSE = "appletrain.hold";

    private ValleyRide() {}

    public static void register(IEventBus bus) {
        DeferredRegister<MapCodec<? extends ChunkGenerator>> generators =
                DeferredRegister.create(Registries.CHUNK_GENERATOR, "appletrain");
        generators.register("valley", () -> ValleyGenerator.CODEC);
        generators.register(bus);
        NeoForge.EVENT_BUS.addListener(ValleyRide::commands);
        NeoForge.EVENT_BUS.addListener(ValleyRide::drive);
    }

    private static void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("appletrain:ride");
        root.then(Commands.literal("exit").executes(c -> exit(c.getSource().getPlayerOrException())));
        root.then(Commands.literal("go").executes(c -> {
            var player = c.getSource().getPlayerOrException();
            if (!(player.getVehicle() instanceof Minecart cart) || !cart.getTags().contains(VEHICLE)) return 0;
            cart.removeTag(PAUSE);
            return 1;
        }));
        root.then(Commands.literal("pause").executes(c -> {
            ServerPlayer player = c.getSource().getPlayerOrException();
            if (!(player.getVehicle() instanceof Minecart cart) || !cart.getTags().contains(VEHICLE)) return 0;
            if (!cart.removeTag(PAUSE)) cart.addTag(PAUSE);
            return 1;
        }));
        for (String route : new String[]{"falls", "snow", "jungle", "mill"}) {
            root.then(Commands.literal(route).requires(source -> source.hasPermission(2))
                    .executes(c -> board(c.getSource().getPlayerOrException(), route)));
        }
        event.getDispatcher().register(root);
    }

    private static int board(ServerPlayer player, String route) {
        ServerLevel valley = player.serverLevel().getServer().getLevel(LEVEL);
        if (valley == null || !(valley.getChunkSource().getGenerator() instanceof ValleyGenerator)) {
            player.sendSystemMessage(Component.literal("AppleTrain • Valley dimension unavailable"));
            return 0;
        }
        boolean west = route.equals("jungle");
        int x = switch (route) {
            case "snow" -> -405;
            case "jungle" -> 405;
            case "mill" -> -295;
            default -> -2;
        };
        boolean overlook = route.equals("falls");
        int z = overlook || west ? 12 : -12;
        int y = ValleyBlocks.RAIL;
        if (!valley.getBlockState(new BlockPos(x, y, z)).is(net.minecraft.world.level.block.Blocks.RAIL)) {
            player.sendSystemMessage(Component.literal("AppleTrain • Missing station track"));
            return 0;
        }
        if (player.level().dimension() != LEVEL) {
            CompoundTag back = new CompoundTag();
            back.putString("world", player.level().dimension().location().toString());
            back.putDouble("x", player.getX());
            back.putDouble("y", player.getY());
            back.putDouble("z", player.getZ());
            back.putFloat("yaw", player.getYRot());
            back.putFloat("pitch", player.getXRot());
            player.getPersistentData().put(RETURN, back);
        }
        player.stopRiding();
        player.teleportTo(valley, x+.5, y+.2, z+.5, overlook ? 0f : west ? 15f : -15f, overlook ? 2f : 0f);
        if (player.level() != valley) return 0;
        player.fallDistance = 0;
        Minecart cart = new Minecart(valley, x+.5, y+.0625, z+.5);
        cart.addTag(VEHICLE);
        if (overlook) cart.addTag(PAUSE);
        if (west) cart.addTag(WEST);
        if (!valley.addFreshEntity(cart) || !player.startRiding(cart, true)) {
            cart.discard();
            exit(player);
            return 0;
        }
        player.sendSystemMessage(Component.literal("AppleTrain  /appletrain:ride go  •  /appletrain:ride pause  •  /appletrain:ride exit"));
        return 1;
    }

    private static void drive(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Minecart cart) || cart.level().isClientSide
                || cart.level().dimension() != LEVEL || !cart.getTags().contains(VEHICLE)) return;
        if (!cart.isVehicle()) {
            cart.discard();
            event.setCanceled(true);
            return;
        }
        if (cart.getX() > 425) cart.addTag(WEST);
        if (cart.getX() < -425) cart.removeTag(WEST);
        double speed = cart.getTags().contains(PAUSE) ? 0 : cart.getTags().contains(WEST) ? -.4 : .4;
        cart.setDeltaMovement(speed, 0, 0);
    }

    private static int exit(ServerPlayer player) {
        if (player.level().dimension() != LEVEL || !player.getPersistentData().contains(RETURN)) return 0;
        var back = player.getPersistentData().getCompound(RETURN);
        var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(back.getString("world")));
        var world = player.serverLevel().getServer().getLevel(key);
        if (world == null) return 0;
        player.stopRiding();
        player.teleportTo(world, back.getDouble("x"), back.getDouble("y"), back.getDouble("z"),
                back.getFloat("yaw"), back.getFloat("pitch"));
        if (player.level() != world) return 0;
        player.getPersistentData().remove(RETURN);
        return 1;
    }
}
