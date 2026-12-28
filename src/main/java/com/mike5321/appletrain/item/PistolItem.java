package com.mike5321.appletrain.item;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

public abstract class PistolItem extends Item implements AttackUseItem {
    public static final ResourceLocation ITEM_ID = AppleTrainMod.id("revolver");

    public PistolItem(Properties properties) {
        super(properties);
    }

    protected ClientHooks.GunKind getGunKind() {
        return ClientHooks.GunKind.PISTOL;
    }

    @Override
    public void triggerAttackUseClient(Player player) {
        ItemStack stack = player.getMainHandItem();
        if (!player.getCooldowns().isOnCooldown(stack.getItem())) {
            boolean used = stack.getOrDefault(ModDataComponents.USED.get(), false);
            HitResult collision = getGunTarget(player);
            int targetId = -1;
            if (collision instanceof EntityHitResult entityHitResult) {
                Entity target = entityHitResult.getEntity();
                targetId = target.getId();
            }
            if (!used) {
                player.setXRot(player.getXRot() - 4);
            }
            ClientHooks.onPistolShootClient(player, stack, this.getGunKind(), targetId);
        }
    }

    @Override
    public void triggerAttackUseServer(ServerPlayer player) {
    }

    public static HitResult getGunTarget(Player user) {
        return ProjectileUtil.getHitResultOnViewVector(
                user,
                entity -> entity instanceof Player target && GameplayHooks.isPlayerAliveAndSurvival(target),
                15f
        );
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }

    /**
     * Replaces Wathe's HeldItemRendererMixin NBT re-equip suppression using NeoForge's native IItemExtension hook.
     */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || !ItemStack.isSameItem(oldStack, newStack);
    }
}
