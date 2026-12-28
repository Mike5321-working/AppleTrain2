package com.mike5321.appletrain.item;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModCosmetics;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.NotNull;

public class KnifeItem extends Item implements SkinnedItem {
    public static final ResourceLocation ITEM_ID = AppleTrainMod.id("knife");
    private static final ResourceLocation KNOCKBACK_MODIFIER_ID = AppleTrainMod.id("knife_knockback");

    public KnifeItem(Properties properties) {
        super(properties.attributes(createAttributes()));
    }

    public static ItemAttributeModifiers createAttributes() {
        return ItemAttributeModifiers.builder()
                .add(
                        Attributes.ATTACK_KNOCKBACK,
                        new AttributeModifier(KNOCKBACK_MODIFIER_ID, 0.5, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND
                )
                .build();
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        this.ensureOwnerComponent(stack, entity);
        super.inventoryTick(stack, level, entity, slotId, isSelected);
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(Level level, @NotNull Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.startUsingItem(hand);
        player.playSound(ModSounds.ITEM_KNIFE_PREPARE.get(), 1.0f, 1.0f);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int timeCharged) {
        if (livingEntity.isSpectator()) {
            return;
        }
        if (timeCharged >= this.getUseDuration(stack, livingEntity) - 10
                || !(livingEntity instanceof Player attacker)
                || !level.isClientSide) {
            return;
        }
        HitResult collision = getKnifeTarget(attacker);
        if (collision instanceof EntityHitResult entityHitResult) {
            Entity target = entityHitResult.getEntity();
            ClientHooks.onKnifeStabClient(attacker, target);
        }
    }

    public static HitResult getKnifeTarget(Player user) {
        return ProjectileUtil.getHitResultOnViewVector(
                user,
                entity -> entity instanceof Player target && GameplayHooks.isPlayerAliveAndSurvival(target),
                3f
        );
    }

    @Override
    public @NotNull UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.SPEAR;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 100;
    }

    @Override
    public ModCosmetics.ItemSkinsManager getSkinManager() {
        return ModCosmetics.KNIFE_SKINS_MANAGER;
    }

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack stack, ItemStack other, Slot slot, ClickAction action, Player player, SlotAccess access) {
        if (action == ClickAction.SECONDARY && other.isEmpty()) {
            ModCosmetics.cycleSkin(player, stack, this.getSkinManager());
            return true;
        }
        return false;
    }
}
