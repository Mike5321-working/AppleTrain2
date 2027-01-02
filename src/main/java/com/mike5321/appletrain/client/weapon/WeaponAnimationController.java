package com.mike5321.appletrain.client.weapon;

import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.util.ClientHooks;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * First-person and third-person procedural weapon animation controller:
 * <ul>
 *   <li><b>Guns (Revolver &amp; Derringer)</b>: crisp, restrained firing recoil across 1P hand/pistol,
 *       1P camera pitch/roll/FOV recovery, and 3P aiming arm, shoulder, and head absorption.</li>
 *   <li><b>Knife</b>: replaces vanilla {@code UseAnim.SPEAR} overhead javelin pose with a close-quarters
 *       low waist/rib coiled charge stance and a level horizontal forward thrust on release.</li>
 * </ul>
 */
public final class WeaponAnimationController {
    /** Matches {@code KnifeItem.releaseUsing}'s > 10 tick readiness threshold. */
    public static final float KNIFE_CHARGE_READY_TICKS = 10.0F;
    private static final int REVOLVER_RECOIL_TICKS = 9;
    private static final int DERRINGER_RECOIL_TICKS = 7;
    private static final int DRY_FIRE_TWITCH_TICKS = 3;
    private static final int KNIFE_STAB_RELEASE_TICKS = 7;
    private static final int KNIFE_ABORT_RELAX_TICKS = 4;

    private static final Map<UUID, GunRecoilState> GUN_RECOILS = new ConcurrentHashMap<>();
    private static final Map<UUID, KnifeAnimState> KNIFE_STATES = new ConcurrentHashMap<>();

    private static final IClientItemExtensions GUN_ITEM_EXTENSIONS = new IClientItemExtensions() {
        @Override
        public boolean applyForgeHandTransform(
                @NotNull PoseStack poseStack,
                @NotNull LocalPlayer player,
                @NotNull HumanoidArm arm,
                @NotNull ItemStack itemInHand,
                float partialTick,
                float equipProcess,
                float swingProcess
        ) {
            return applyGunFirstPersonTransform(poseStack, player, arm, partialTick, equipProcess, swingProcess);
        }
    };

    private static final IClientItemExtensions KNIFE_ITEM_EXTENSIONS = new IClientItemExtensions() {
        @Override
        public boolean applyForgeHandTransform(
                @NotNull PoseStack poseStack,
                @NotNull LocalPlayer player,
                @NotNull HumanoidArm arm,
                @NotNull ItemStack itemInHand,
                float partialTick,
                float equipProcess,
                float swingProcess
        ) {
            return applyKnifeFirstPersonTransform(poseStack, player, arm, itemInHand, partialTick, equipProcess);
        }
    };

    private WeaponAnimationController() {
    }

    public static void onRegisterClientExtensions(@NotNull RegisterClientExtensionsEvent event) {
        event.registerItem(GUN_ITEM_EXTENSIONS, ModItems.REVOLVER.get(), ModItems.DERRINGER.get());
        event.registerItem(KNIFE_ITEM_EXTENSIONS, ModItems.KNIFE.get());
    }

    public static void clear() {
        GUN_RECOILS.clear();
        KNIFE_STATES.clear();
    }

    // =========================================================================
    // CLIENT TICK & EVENT TRIGGERS
    // =========================================================================

    public static void tick(@Nullable ClientLevel level) {
        if (level == null) {
            clear();
            return;
        }

        Iterator<Map.Entry<UUID, GunRecoilState>> gunIt = GUN_RECOILS.entrySet().iterator();
        while (gunIt.hasNext()) {
            GunRecoilState state = gunIt.next().getValue();
            state.ageTicks++;
            if (state.ageTicks >= state.durationTicks) {
                gunIt.remove();
            }
        }

        for (Player player : level.players()) {
            tickPlayerKnifeState(player);
        }

        Iterator<Map.Entry<UUID, KnifeAnimState>> knifeIt = KNIFE_STATES.entrySet().iterator();
        while (knifeIt.hasNext()) {
            Map.Entry<UUID, KnifeAnimState> entry = knifeIt.next();
            Player p = level.getPlayerByUUID(entry.getKey());
            KnifeAnimState st = entry.getValue();
            if (p == null || (!st.wasUsingKnife && st.stabTicksLeft <= 0 && st.relaxTicksLeft <= 0)) {
                if (p == null) {
                    knifeIt.remove();
                }
            }
        }
    }

    private static void tickPlayerKnifeState(@NotNull Player player) {
        boolean usingKnife = isUsingKnife(player);
        KnifeAnimState state = KNIFE_STATES.get(player.getUUID());
        if (!usingKnife && state == null) {
            return;
        }
        if (state == null) {
            state = new KnifeAnimState();
            KNIFE_STATES.put(player.getUUID(), state);
        }

        if (usingKnife) {
            ItemStack useStack = player.getUseItem();
            int elapsed = Math.max(0, useStack.getUseDuration(player) - player.getUseItemRemainingTicks());
            state.wasUsingKnife = true;
            state.lastChargeElapsedTicks = elapsed;
            state.usedHand = player.getUsedItemHand();
            state.stabTicksLeft = 0;
            state.relaxTicksLeft = 0;
            state.relaxStartCharge = Mth.clamp(elapsed / KNIFE_CHARGE_READY_TICKS, 0.0F, 1.0F);
        } else {
            if (state.wasUsingKnife) {
                state.wasUsingKnife = false;
                boolean stillHoldingKnife = player.getItemInHand(state.usedHand).is(ModItems.KNIFE.get())
                        || player.getMainHandItem().is(ModItems.KNIFE.get());
                if (stillHoldingKnife && state.lastChargeElapsedTicks >= 6) {
                    state.stabDurationTicks = KNIFE_STAB_RELEASE_TICKS;
                    state.stabTicksLeft = KNIFE_STAB_RELEASE_TICKS;
                    state.stabStartCharge = Mth.clamp(state.lastChargeElapsedTicks / KNIFE_CHARGE_READY_TICKS, 0.55F, 1.0F);
                    state.relaxTicksLeft = 0;
                } else if (stillHoldingKnife && state.relaxStartCharge > 0.04F) {
                    state.relaxDurationTicks = KNIFE_ABORT_RELAX_TICKS;
                    state.relaxTicksLeft = KNIFE_ABORT_RELAX_TICKS;
                }
                state.lastChargeElapsedTicks = 0;
            } else {
                if (state.stabTicksLeft > 0) {
                    state.stabTicksLeft--;
                }
                if (state.relaxTicksLeft > 0) {
                    state.relaxTicksLeft--;
                }
            }
        }
    }

    /**
     * Triggered immediately on the local client when left-clicking a gun off cooldown.
     */
    public static void triggerLocalGunShot(@NotNull Player player, @NotNull ClientHooks.GunKind kind, boolean dryFire) {
        long gameTime = player.level().getGameTime();
        int duration = dryFire
                ? DRY_FIRE_TWITCH_TICKS
                : (kind == ClientHooks.GunKind.DERRINGER ? DERRINGER_RECOIL_TICKS : REVOLVER_RECOIL_TICKS);
        float sideSign = player.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        float jitter = (player.getRandom().nextFloat() - 0.5F) * 0.45F;
        GUN_RECOILS.put(player.getUUID(), new GunRecoilState(kind, dryFire, duration, sideSign, jitter, gameTime, true));
    }

    /**
     * Triggered when {@code ShootMuzzleS2CPayload} arrives for any player (remote or server-triggered).
     * Deduplicates against recent local client prediction so the local player never double-kicks.
     */
    public static void onShootMuzzle(@NotNull Player shooter) {
        long now = shooter.level().getGameTime();
        LocalPlayer local = Minecraft.getInstance().player;
        if (local != null && shooter.getUUID().equals(local.getUUID())) {
            GunRecoilState existing = GUN_RECOILS.get(shooter.getUUID());
            if (existing != null && existing.localPredicted && !existing.dryFire && Math.abs(now - existing.triggerGameTime) <= 6L) {
                return;
            }
        }

        ClientHooks.GunKind kind = shooter.getMainHandItem().is(ModItems.DERRINGER.get())
                ? ClientHooks.GunKind.DERRINGER
                : ClientHooks.GunKind.REVOLVER;
        int duration = kind == ClientHooks.GunKind.DERRINGER ? DERRINGER_RECOIL_TICKS : REVOLVER_RECOIL_TICKS;
        float sideSign = shooter.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        float jitter = (shooter.getRandom().nextFloat() - 0.5F) * 0.45F;
        GUN_RECOILS.put(shooter.getUUID(), new GunRecoilState(kind, false, duration, sideSign, jitter, now, false));
    }

    // =========================================================================
    // GUN RECOIL CURVES (1P HAND, 1P CAMERA, 3P ARM & TORSO)
    // =========================================================================

    /**
     * Clean, non-exaggerated recoil impulse curve:
     * fast rise peaking at u ~= 0.12 (~45ms) followed by smooth critically-damped recovery.
     */
    public static float evaluateRecoilEnvelope(float u) {
        if (u <= 0.0F || u >= 1.0F) {
            return 0.0F;
        }
        float peakU = 0.12F;
        if (u < peakU) {
            float a = u / peakU;
            return 1.0F - (1.0F - a) * (1.0F - a) * (1.0F - a);
        }
        float r = (u - peakU) / (1.0F - peakU);
        float decay = (float) Math.pow(1.0F - r, 2.15);
        // Subtle wrist settle dip near the end of recovery so the weapon feels weighted, not floaty
        float settleDip = Mth.sin(r * Mth.PI) * r * (1.0F - r) * 0.08F;
        return decay - settleDip;
    }

    private static @Nullable GunRecoilSample sampleGunRecoil(@NotNull LivingEntity entity, float partialTick) {
        GunRecoilState state = GUN_RECOILS.get(entity.getUUID());
        if (state == null) {
            return null;
        }
        // Add a small initial offset (0.28 ticks) so frame 0 immediately shows crisp firing impulse with muzzle flash
        float u = (state.ageTicks + partialTick + 0.28F) / (state.durationTicks + 0.28F);
        if (u >= 1.0F) {
            return null;
        }
        float env = evaluateRecoilEnvelope(Mth.clamp(u, 0.0F, 1.0F));
        return new GunRecoilSample(state, u, env);
    }

    private static boolean applyGunFirstPersonTransform(
            @NotNull PoseStack poseStack,
            @NotNull LocalPlayer player,
            @NotNull HumanoidArm arm,
            float partialTick,
            float equipProcess,
            float swingProcess
    ) {
        if (arm != player.getMainArm()) {
            return false;
        }
        GunRecoilSample sample = sampleGunRecoil(player, partialTick);
        if (sample == null || Math.abs(sample.envelope) < 1.0E-4F) {
            return false;
        }

        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        // Apply standard vanilla equip placement first
        if (swingProcess > 0.001F) {
            float sx = -0.4F * Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
            float sy = 0.2F * Mth.sin(Mth.sqrt(swingProcess) * Mth.TWO_PI);
            float sz = -0.2F * Mth.sin(swingProcess * Mth.PI);
            poseStack.translate(side * sx, sy, sz);
        }
        poseStack.translate(side * 0.56F, -0.52F + equipProcess * -0.6F, -0.72F);

        float env = sample.envelope;
        GunRecoilState st = sample.state;
        if (st.dryFire) {
            // Subtle tactile trigger click flinch without live-round muzzle flip
            poseStack.translate(0.0F, -0.006F * env, 0.015F * env);
            poseStack.mulPose(Axis.XP.rotationDegrees(-2.2F * env));
            return true;
        }

        boolean derringer = st.kind == ClientHooks.GunKind.DERRINGER;
        float kickBackZ = (derringer ? 0.064F : 0.092F) * env;
        float liftY = (derringer ? 0.024F : 0.036F) * env;
        float shiftX = side * (derringer ? -0.008F : -0.013F) * env;
        float pitchUpDeg = (derringer ? 13.8F : 18.5F) * env;
        float yawDeg = side * ((derringer ? -1.3F : -1.9F) + st.jitter * 1.4F) * env;
        float rollDeg = side * (derringer ? -2.2F : -3.1F) * env;

        poseStack.translate(shiftX, liftY, kickBackZ);
        // Pivot around the shooter's wrist/grip so the barrel flips cleanly upward
        poseStack.translate(0.0F, 0.055F, 0.075F);
        poseStack.mulPose(Axis.YP.rotationDegrees(yawDeg));
        poseStack.mulPose(Axis.ZP.rotationDegrees(rollDeg));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitchUpDeg));
        poseStack.translate(0.0F, -0.055F, -0.075F);
        return true;
    }

    public static float computeCameraPitchOffsetDegrees(@NotNull LocalPlayer player, float partialTick) {
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25F : 1.0F;
        float pitch = 0.0F;

        GunRecoilSample gun = sampleGunRecoil(player, partialTick);
        if (gun != null && !gun.state.dryFire) {
            float peakDeg = gun.state.kind == ClientHooks.GunKind.DERRINGER ? -2.15F : -3.15F;
            pitch += peakDeg * gun.envelope;
        }

        KnifePoseSample knife = sampleKnifePose(player, partialTick);
        if (knife.thrust > 0.01F) {
            // Subtle forward weight shift nod during close-quarters knife lunge
            pitch += 0.85F * knife.thrust;
        }
        return pitch * scale;
    }

    public static float computeCameraRollDegrees(@NotNull LocalPlayer player, float partialTick) {
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25F : 1.0F;
        float roll = 0.0F;

        GunRecoilSample gun = sampleGunRecoil(player, partialTick);
        if (gun != null && !gun.state.dryFire) {
            float peakRoll = gun.state.kind == ClientHooks.GunKind.DERRINGER ? 0.58F : 0.88F;
            roll += gun.state.sideSign * peakRoll * gun.envelope;
        }

        KnifePoseSample knife = sampleKnifePose(player, partialTick);
        if (knife.thrust > 0.01F) {
            float side = player.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;
            roll -= side * 0.48F * knife.thrust;
        }
        return roll * scale;
    }

    public static float computeCameraYawOffsetDegrees(@NotNull LocalPlayer player, float partialTick) {
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25F : 1.0F;
        GunRecoilSample gun = sampleGunRecoil(player, partialTick);
        if (gun == null || gun.state.dryFire) {
            return 0.0F;
        }
        float peakYaw = gun.state.kind == ClientHooks.GunKind.DERRINGER ? 0.22F : 0.34F;
        return (gun.state.sideSign * (0.6F + gun.state.jitter) * peakYaw * gun.envelope) * scale;
    }

    public static float computeFovMultiplier(@NotNull LocalPlayer player, float partialTick) {
        float mult = 1.0F;
        GunRecoilSample gun = sampleGunRecoil(player, partialTick);
        if (gun != null && !gun.state.dryFire && gun.envelope > 0.0F) {
            float punch = gun.state.kind == ClientHooks.GunKind.DERRINGER ? 0.0065F : 0.0095F;
            mult -= punch * gun.envelope;
        }
        KnifePoseSample knife = sampleKnifePose(player, partialTick);
        if (knife.charge > 0.01F) {
            mult -= 0.0045F * knife.charge;
        }
        if (knife.thrust > 0.01F) {
            mult += 0.0085F * knife.thrust;
        }
        return mult;
    }

    /**
     * Applies 3P aiming arm rotation + firing recoil inside {@code BipedGunPoseMixin} (supports all HumanoidModels).
     */
    public static void applyGunThirdPersonArmPose(
            @NotNull LivingEntity entity,
            @NotNull ModelPart rightArm,
            @NotNull ModelPart leftArm,
            @NotNull ModelPart head,
            boolean rightArmed
    ) {
        ModelPart arm = rightArmed ? rightArm : leftArm;
        float side = rightArmed ? 1.0F : -1.0F;
        arm.yRot = (-0.30F * side) + head.yRot;
        arm.xRot = (float) (-Math.PI / 2.0) + head.xRot + 0.10F;

        float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        GunRecoilSample sample = sampleGunRecoil(entity, partialTick);
        if (sample != null && !sample.state.dryFire) {
            float env = sample.envelope;
            boolean derringer = sample.state.kind == ClientHooks.GunKind.DERRINGER;
            float armKickRad = derringer ? 0.25F : 0.35F;
            arm.xRot -= armKickRad * env;
            arm.yRot += side * (derringer ? 0.045F : 0.065F) * env;
            arm.zRot += side * (derringer ? 0.055F : 0.080F) * env;
        }
    }

    // =========================================================================
    // KNIFE LOW CLOSE-QUARTERS CHARGE & THRUST (1P & 3P)
    // =========================================================================

    public static boolean isUsingKnife(@NotNull LivingEntity entity) {
        return entity.isUsingItem()
                && entity.getUseItemRemainingTicks() > 0
                && entity.getUseItem().is(ModItems.KNIFE.get());
    }

    public static @NotNull KnifePoseSample sampleKnifePose(@NotNull LivingEntity entity, float partialTick) {
        if (isUsingKnife(entity)) {
            ItemStack useStack = entity.getUseItem();
            float elapsed = Math.max(0.0F, useStack.getUseDuration(entity) - (entity.getUseItemRemainingTicks() - partialTick));
            float raw = Mth.clamp(elapsed / KNIFE_CHARGE_READY_TICKS, 0.0F, 1.0F);
            float charge = DownedPoseMath.smoothstep(0.0F, 1.0F, raw);
            // Subtle readiness settle pulse right as the 10-tick charge completes
            float lockPulse = 0.0F;
            if (elapsed >= KNIFE_CHARGE_READY_TICKS && elapsed < KNIFE_CHARGE_READY_TICKS + 4.5F) {
                float lu = (elapsed - KNIFE_CHARGE_READY_TICKS) / 4.5F;
                lockPulse = Mth.sin(lu * Mth.PI) * 0.035F;
            }
            float idleTension = elapsed > KNIFE_CHARGE_READY_TICKS
                    ? Mth.sin((elapsed - KNIFE_CHARGE_READY_TICKS) * 0.28F) * 0.012F
                    : 0.0F;
            boolean mainHand = entity.getUsedItemHand() == InteractionHand.MAIN_HAND;
            return new KnifePoseSample(Mth.clamp(charge + lockPulse, 0.0F, 1.04F), 0.0F, idleTension, mainHand);
        }

        KnifeAnimState st = KNIFE_STATES.get(entity.getUUID());
        if (st == null) {
            return KnifePoseSample.NONE;
        }
        boolean mainHand = st.usedHand == InteractionHand.MAIN_HAND;

        if (st.stabTicksLeft > 0) {
            float elapsed = (st.stabDurationTicks - st.stabTicksLeft) + partialTick;
            float u = Mth.clamp(elapsed / (float) st.stabDurationTicks, 0.0F, 1.0F);
            // 0..0.24: drive forward out of coiled waist pose; 0.24..1.0: smooth return to neutral carry
            float residualCharge = st.stabStartCharge * (1.0F - DownedPoseMath.smoothstep(0.0F, 0.20F, u));
            float thrust;
            if (u < 0.24F) {
                float a = u / 0.24F;
                thrust = 1.0F - (1.0F - a) * (1.0F - a);
            } else {
                float r = (u - 0.24F) / 0.76F;
                thrust = (float) Math.pow(1.0F - r, 1.85);
            }
            return new KnifePoseSample(residualCharge, thrust, 0.0F, mainHand);
        }

        if (st.relaxTicksLeft > 0) {
            float elapsed = (st.relaxDurationTicks - st.relaxTicksLeft) + partialTick;
            float u = Mth.clamp(elapsed / (float) st.relaxDurationTicks, 0.0F, 1.0F);
            float charge = st.relaxStartCharge * (1.0F - DownedPoseMath.smoothstep(0.0F, 1.0F, u));
            return new KnifePoseSample(charge, 0.0F, 0.0F, mainHand);
        }

        return KnifePoseSample.NONE;
    }

    private static boolean applyKnifeFirstPersonTransform(
            @NotNull PoseStack poseStack,
            @NotNull LocalPlayer player,
            @NotNull HumanoidArm arm,
            @NotNull ItemStack stack,
            float partialTick,
            float equipProcess
    ) {
        KnifePoseSample sample = sampleKnifePose(player, partialTick);
        HumanoidArm activeArm = sample.mainHand ? player.getMainArm() : player.getMainArm().getOpposite();
        if (arm != activeArm || (sample.charge <= 0.001F && sample.thrust <= 0.001F)) {
            return false;
        }

        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float c = sample.charge;
        float t = sample.thrust;
        float activeW = Mth.clamp(c + t, 0.0F, 1.0F);

        // Suppress equip bob while actively charging or stabbing
        float effEquip = equipProcess * (1.0F - activeW);
        poseStack.translate(side * 0.56F, -0.52F + effEquip * -0.6F, -0.72F);

        // Low close-quarters waist/rib coil -> level forward piercing thrust
        float dx = side * (-0.072F * c - 0.175F * t);
        float dy = -0.095F * c + 0.055F * t + sample.tension * 0.25F;
        float dz = 0.165F * c - 0.345F * t + sample.tension * 0.45F;

        float pitchDeg = -35.5F * c - 40.5F * t;
        float yawDeg = side * (11.0F * c + 14.5F * t);
        float rollDeg = side * (-10.0F * c - 5.5F * t);

        poseStack.translate(dx, dy, dz);
        poseStack.mulPose(Axis.YP.rotationDegrees(yawDeg));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitchDeg));
        poseStack.mulPose(Axis.ZP.rotationDegrees(rollDeg));
        return true;
    }

    /**
     * Applies 3P player torso, head, shoulder, and limb overlays at the tail of {@code PlayerModel.setupAnim}
     * for standing players (gun shoulder/torso recoil absorption + knife low coiled charge &amp; forward thrust).
     *
     * @return {@code true} if any model part was modified (so sleeves/jacket/hat should be re-copied).
     */
    public static boolean applyThirdPersonPlayerPose(
            @NotNull Player player,
            @NotNull PlayerModel<?> model,
            float partialTick
    ) {
        boolean modified = false;

        // 1. Gun 3P shoulder kickback, torso recoil absorption & off-hand balance twitch
        GunRecoilSample gun = sampleGunRecoil(player, partialTick);
        if (gun != null && !gun.state.dryFire && player.getMainHandItem().is(com.mike5321.appletrain.registry.ModItemTags.GUNS)) {
            modified = true;
            float env = gun.envelope;
            boolean rightMain = player.getMainArm() == HumanoidArm.RIGHT;
            float side = rightMain ? 1.0F : -1.0F;
            boolean derringer = gun.state.kind == ClientHooks.GunKind.DERRINGER;
            float scale = derringer ? 0.72F : 1.0F;

            ModelPart mainArm = rightMain ? model.rightArm : model.leftArm;
            ModelPart offArm = rightMain ? model.leftArm : model.rightArm;

            // Hip-hinged subtle backward torso rock so the waist never separates from the legs
            float bodyLean = -0.042F * scale * env;
            float hipShiftZ = 12.0F * Mth.sin(bodyLean);
            float hipDropY = 12.0F * (1.0F - Mth.cos(bodyLean));
            model.body.xRot += bodyLean;
            model.body.y += hipDropY;
            model.body.z -= hipShiftZ;
            model.body.yRot += side * 0.072F * scale * env;

            model.head.y += hipDropY;
            model.head.z -= hipShiftZ;
            model.head.xRot -= 0.082F * scale * env;

            mainArm.y = 2.0F + hipDropY - 0.25F * scale * env;
            mainArm.z = -hipShiftZ + 1.05F * scale * env;

            offArm.y = 2.0F + hipDropY;
            offArm.z = -hipShiftZ;
            offArm.xRot -= 0.075F * scale * env;
            offArm.zRot -= side * 0.045F * scale * env;
        }

        // 2. Knife 3P close-quarters low coiled charge & level forward stab
        KnifePoseSample knife = sampleKnifePose(player, partialTick);
        if (knife.charge > 0.001F || knife.thrust > 0.001F) {
            modified = true;
            float c = Mth.clamp(knife.charge, 0.0F, 1.0F);
            float t = Mth.clamp(knife.thrust, 0.0F, 1.0F);
            float poseW = Mth.clamp(c + t * 1.15F, 0.0F, 1.0F);

            HumanoidArm knifeArmSide = knife.mainHand ? player.getMainArm() : player.getMainArm().getOpposite();
            boolean rightKnife = knifeArmSide == HumanoidArm.RIGHT;
            float side = rightKnife ? 1.0F : -1.0F;

            ModelPart mainArm = rightKnife ? model.rightArm : model.leftArm;
            ModelPart offArm = rightKnife ? model.leftArm : model.rightArm;

            // Hip-hinged low poised torso lean + subtle shoulder coil -> untwist into forward stab
            float torsoLean = 0.075F * c + 0.115F * t;
            float hipShiftZ = 12.0F * Mth.sin(torsoLean);
            float hipDropY = 12.0F * (1.0F - Mth.cos(torsoLean));
            model.body.xRot = Mth.lerp(poseW, model.body.xRot, torsoLean);
            model.body.y = hipDropY;
            model.body.z = -hipShiftZ;
            model.body.yRot += side * (0.22F * c - 0.16F * t);

            model.head.y = hipDropY;
            model.head.z = -hipShiftZ;

            float aimPitch = Mth.clamp(model.head.xRot, -0.55F, 0.55F);
            // Charge: elbow drawn low & back beside waist (+0.26 rad); Thrust: crisp waist-to-ribs forward drive (-1.28 rad)
            float targetMainX = (0.26F + 0.25F * aimPitch + knife.tension * 0.4F) * c
                    + (-1.28F + 0.45F * aimPitch) * t;
            float targetMainY = side * (-0.18F * c - 0.10F * t) + model.head.yRot * (0.25F * c + 0.55F * t);
            float targetMainZ = side * (0.14F * c + 0.05F * t);

            mainArm.xRot = Mth.lerp(poseW, mainArm.xRot, targetMainX);
            mainArm.yRot = Mth.lerp(poseW, mainArm.yRot, targetMainY);
            mainArm.zRot = Mth.lerp(poseW, mainArm.zRot, targetMainZ);
            mainArm.y = 2.0F + hipDropY + 0.35F * c - 0.15F * t;
            mainArm.z = -hipShiftZ + 1.35F * c - 1.35F * t;

            // Off-hand subtle low close-quarters balance poise
            float offW = poseW * 0.78F;
            offArm.xRot = Mth.lerp(offW, offArm.xRot, -0.50F * c - 0.32F * t);
            offArm.yRot = Mth.lerp(offW, offArm.yRot, side * (0.25F * c + 0.14F * t));
            offArm.zRot = Mth.lerp(offW, offArm.zRot, side * (-0.09F * c - 0.14F * t));
            offArm.y = 2.0F + hipDropY;
            offArm.z = -hipShiftZ - 0.35F * c + 0.35F * t;
        }

        return modified;
    }

    /**
     * Smoothly flips the 3P held knife inside the player's palm from idle concealed reverse-grip
     * to a horizontal forward-pointing underhand thrust blade during charging and stabbing.
     */
    public static boolean applyKnifeThirdPersonItemTransform(
            @NotNull LivingEntity entity,
            boolean leftHand,
            @NotNull PoseStack poseStack
    ) {
        float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        KnifePoseSample sample = sampleKnifePose(entity, partialTick);
        HumanoidArm activeArm = sample.mainHand ? entity.getMainArm() : entity.getMainArm().getOpposite();
        boolean isActiveHand = (leftHand && activeArm == HumanoidArm.LEFT) || (!leftHand && activeArm == HumanoidArm.RIGHT);
        if (!isActiveHand || (sample.charge <= 0.001F && sample.thrust <= 0.001F)) {
            return false;
        }

        float c = Mth.clamp(sample.charge, 0.0F, 1.0F);
        float t = Mth.clamp(sample.thrust, 0.0F, 1.0F);
        float flip = Mth.clamp(c * 1.15F + t * 1.25F, 0.0F, 1.0F);
        // Compensate wrist pitch across coiled pullback (+15 deg) -> forward stab (-73 deg) so the blade stays level forward
        float wristRotDeg = Mth.lerp(Mth.clamp(t / Math.max(0.001F, c + t), 0.0F, 1.0F), -162.0F, -248.0F) * flip;

        poseStack.pushPose();
        poseStack.translate(0.0F, -0.10F * flip, 0.04F * flip);
        poseStack.mulPose(Axis.XP.rotationDegrees(wristRotDeg));
        poseStack.translate(0.0F, 0.10F * flip, -0.04F * flip);
        return true;
    }

    // =========================================================================
    // STATE RECORDS
    // =========================================================================

    private static final class GunRecoilState {
        final ClientHooks.GunKind kind;
        final boolean dryFire;
        final int durationTicks;
        final float sideSign;
        final float jitter;
        final long triggerGameTime;
        final boolean localPredicted;
        int ageTicks;

        GunRecoilState(
                ClientHooks.GunKind kind,
                boolean dryFire,
                int durationTicks,
                float sideSign,
                float jitter,
                long triggerGameTime,
                boolean localPredicted
        ) {
            this.kind = kind;
            this.dryFire = dryFire;
            this.durationTicks = durationTicks;
            this.sideSign = sideSign;
            this.jitter = jitter;
            this.triggerGameTime = triggerGameTime;
            this.localPredicted = localPredicted;
        }
    }

    private record GunRecoilSample(GunRecoilState state, float progress, float envelope) {
    }

    private static final class KnifeAnimState {
        boolean wasUsingKnife;
        int lastChargeElapsedTicks;
        InteractionHand usedHand = InteractionHand.MAIN_HAND;
        int stabTicksLeft;
        int stabDurationTicks = KNIFE_STAB_RELEASE_TICKS;
        float stabStartCharge = 1.0F;
        int relaxTicksLeft;
        int relaxDurationTicks = KNIFE_ABORT_RELAX_TICKS;
        float relaxStartCharge;
    }

    public record KnifePoseSample(float charge, float thrust, float tension, boolean mainHand) {
        public static final KnifePoseSample NONE = new KnifePoseSample(0.0F, 0.0F, 0.0F, true);
    }
}
