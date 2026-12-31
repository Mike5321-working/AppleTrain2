package com.mike5321.appletrain.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.players.OldUsersConverter;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

public class PlayerBodyEntity extends LivingEntity {
    private static final EntityDataAccessor<Optional<UUID>> PLAYER =
            SynchedEntityData.defineId(PlayerBodyEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Boolean> ALREADY_PRONE =
            SynchedEntityData.defineId(PlayerBodyEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> CORPSE_STYLE =
            SynchedEntityData.defineId(PlayerBodyEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CORPSE_SIDE =
            SynchedEntityData.defineId(PlayerBodyEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> WALL_DIST =
            SynchedEntityData.defineId(PlayerBodyEntity.class, EntityDataSerializers.FLOAT);
    private static final UUID DEFAULT_BODY_UUID = UUID.fromString("25adae11-cd98-48f4-990b-9fe1b2ee0886");

    public PlayerBodyEntity(EntityType<? extends LivingEntity> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PLAYER, Optional.empty());
        builder.define(ALREADY_PRONE, false);
        builder.define(CORPSE_STYLE, 0);
        builder.define(CORPSE_SIDE, 1);
        builder.define(WALL_DIST, 0.65f);
    }

    @Override
    public @NotNull Iterable<ItemStack> getArmorSlots() {
        return Collections.emptyList();
    }

    @Override
    public @NotNull ItemStack getItemBySlot(EquipmentSlot slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public void setItemSlot(EquipmentSlot slot, ItemStack stack) {
    }

    @Override
    public @NotNull HumanoidArm getMainArm() {
        return HumanoidArm.RIGHT;
    }

    public void setPlayerUuid(UUID playerUuid) {
        this.entityData.set(PLAYER, Optional.of(playerUuid));
    }

    public UUID getPlayerUuid() {
        return this.entityData.get(PLAYER).orElse(DEFAULT_BODY_UUID);
    }

    public void setAlreadyProne(boolean alreadyProne) {
        this.entityData.set(ALREADY_PRONE, alreadyProne);
    }

    public boolean isAlreadyProne() {
        return this.entityData.get(ALREADY_PRONE);
    }

    public void setCorpseStyleId(int styleId) {
        this.entityData.set(CORPSE_STYLE, styleId);
    }

    public int getCorpseStyleId() {
        return this.entityData.get(CORPSE_STYLE);
    }

    public void setCorpseSide(int side) {
        this.entityData.set(CORPSE_SIDE, side >= 0 ? 1 : -1);
    }

    public int getCorpseSide() {
        return this.entityData.get(CORPSE_SIDE) >= 0 ? 1 : -1;
    }

    public void setWallDist(float wallDist) {
        this.entityData.set(WALL_DIST, wallDist);
    }

    public float getWallDist() {
        return this.entityData.get(WALL_DIST);
    }

    @Override
    public boolean isInvulnerable() {
        return true;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return !source.is(DamageTypes.GENERIC_KILL) && !source.is(DamageTypes.FELL_OUT_OF_WORLD);
    }

    @Override
    protected void doPush(Entity entity) {
    }

    @Override
    public void push(Entity entity) {
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 999999.0);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.getPlayerUuid() != null) {
            tag.putUUID("Player", this.getPlayerUuid());
        }
        tag.putBoolean("AlreadyProne", this.isAlreadyProne());
        tag.putInt("CorpseStyle", this.getCorpseStyleId());
        tag.putInt("CorpseSide", this.getCorpseSide());
        tag.putFloat("WallDist", this.getWallDist());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        UUID uuid;
        if (tag.hasUUID("Player")) {
            uuid = tag.getUUID("Player");
        } else {
            String name = tag.getString("Player");
            uuid = OldUsersConverter.convertMobOwnerIfNecessary(this.getServer(), name);
        }
        if (uuid != null) {
            this.setPlayerUuid(uuid);
        }
        this.setAlreadyProne(tag.getBoolean("AlreadyProne"));
        if (tag.contains("CorpseStyle")) {
            this.setCorpseStyleId(tag.getInt("CorpseStyle"));
        }
        if (tag.contains("CorpseSide")) {
            this.setCorpseSide(tag.getInt("CorpseSide"));
        }
        if (tag.contains("WallDist")) {
            this.setWallDist(tag.getFloat("WallDist"));
        }
    }
}
