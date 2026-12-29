package com.mike5321.appletrain.item;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.WeaponTargeting;
import com.mike5321.appletrain.registry.ModCosmetics;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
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
    public void releaseUsing(ItemStack stack, Level level, LivingEntity livingEntity, int remainingTicks) {
        if (!(livingEntity instanceof ServerPlayer attacker) || !WeaponTargeting.canFight(attacker)
                || !attacker.isUsingItem() || attacker.getUseItem() != stack
                || attacker.getItemInHand(attacker.getUsedItemHand()) != stack
                || remainingTicks != attacker.getUseItemRemainingTicks()
                || getUseDuration(stack, attacker) - remainingTicks <= 10
                || attacker.getCooldowns().isOnCooldown(this)) {
            return;
        }
        if (getKnifeTarget(attacker) instanceof EntityHitResult hit && hit.getEntity() instanceof Player target
                && WeaponTargeting.canFight(target)) {
            GameplayHooks.killPlayer(target, true, attacker, GameConstants.DeathReasons.KNIFE);
            level.playSound(null, target.getX(), target.getEyeY(), target.getZ(),
                    ModSounds.ITEM_KNIFE_STAB.get(), SoundSource.PLAYERS, 1.0f, 1.0f);
            attacker.swing(attacker.getUsedItemHand(), true);
            if (level.getData(ModAttachments.GAME_STATE).getGameMode() != ModGameModes.LOOSE_ENDS) {
                attacker.getCooldowns().addCooldown(this, GameConstants.ITEM_COOLDOWNS.getOrDefault(this, 0));
            }
        }
    }

    public static HitResult getKnifeTarget(Player user) {
        return WeaponTargeting.trace(user, 3);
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
