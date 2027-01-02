package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.SoundType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.DeferredSoundType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Sound events and the vent shaft sound type.
 */
public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, AppleTrainMod.MOD_ID);

    // Vent shaft sound group events
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_VENT_SHAFT_BREAK = register("block.vent_shaft.break");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_VENT_SHAFT_STEP = register("block.vent_shaft.step");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_VENT_SHAFT_PLACE = register("block.vent_shaft.place");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_VENT_SHAFT_HIT = register("block.vent_shaft.hit");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_VENT_SHAFT_FALL = register("block.vent_shaft.fall");

    public static final SoundType VENT_SHAFT = new DeferredSoundType(
            1.0F, 1.0F,
            BLOCK_VENT_SHAFT_BREAK,
            BLOCK_VENT_SHAFT_STEP,
            BLOCK_VENT_SHAFT_PLACE,
            BLOCK_VENT_SHAFT_HIT,
            BLOCK_VENT_SHAFT_FALL
    );

    public static final DeferredHolder<SoundEvent, SoundEvent> TELEPHONE_RING = register("block.telephone.ring");

    // Block special sounds
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_CARGO_BOX_OPEN = register("block.cargo_box.open");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_CARGO_BOX_CLOSE = register("block.cargo_box.close");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_LIGHT_TOGGLE = register("block.light.toggle");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_PRIVACY_PANEL_TOGGLE = register("block.privacy_panel.toggle");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_SPACE_BUTTON_TOGGLE = register("block.space_button.toggle");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_BUTTON_TOGGLE_NO_POWER = register("block.button.toggle_no_power");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_DOOR_TOGGLE = register("block.door.toggle");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_SPRINKLER_RUN = register("block.sprinkler.run");
    public static final DeferredHolder<SoundEvent, SoundEvent> BLOCK_DOOR_LOCKED = register("block.door.locked");

    // Items
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_KEY_DOOR = register("item.key.door");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_LOCKPICK_DOOR = register("item.lockpick.door");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_KNIFE_PREPARE = register("item.knife.prepare");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_KNIFE_STAB = register("item.knife.stab");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_REVOLVER_CLICK = register("item.revolver.click");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_REVOLVER_SHOOT = register("item.revolver.shoot");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_DERRINGER_RELOAD = register("item.derringer.reload");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_BAT_HIT = register("item.bat.hit");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_CROWBAR_PRY = register("item.crowbar.pry");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_GRENADE_THROW = register("item.grenade.throw");
    public static final DeferredHolder<SoundEvent, SoundEvent> ITEM_GRENADE_EXPLODE = register("item.grenade.explode");

    // Ambience
    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_TRAIN_INSIDE = register("ambient.train.inside");
    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_TRAIN_OUTSIDE = register("ambient.train.outside");
    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_BLACKOUT = register("ambient.blackout");
    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_TRAIN_HORN = register("ambient.train.horn");

    // UI
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_PIANO = register("ui.piano");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_PIANO_WIN = register("ui.piano_win");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_PIANO_LOSE = register("ui.piano_lose");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_PIANO_STINGER = register("ui.piano_stinger");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_RISER = register("ui.riser");

    // Downed / Near-Death / Drag / Rescue (V8 FSD50K perspective-separated SFX)
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_BODY_FALL_1P = register("downed.body_fall_1p");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_BODY_FALL_3P = register("downed.body_fall_3p");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_GASP_WEAK = register("downed.gasp_weak");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_HEARTBEAT_EARLY = register("downed.heartbeat_early");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_HEARTBEAT_DEEP = register("downed.heartbeat_deep");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_TINNITUS_ONSET = register("downed.tinnitus_onset");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_DRAG_GRAB = register("downed.drag_grab");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_DRAG_PULL_1P = register("downed.drag_pull_1p");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_DRAG_PULL_3P = register("downed.drag_pull_3p");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_DRAGGER_STEP = register("downed.dragger_step");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_DRAG_DROP = register("downed.drag_drop");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_RESCUE_WRAP = register("downed.rescue_wrap");
    public static final DeferredHolder<SoundEvent, SoundEvent> DOWNED_RESCUE_UP = register("downed.rescue_up");

    public static final DeferredHolder<SoundEvent, SoundEvent> COLD_CHILL = register("cold.chill");
    public static final DeferredHolder<SoundEvent, SoundEvent> COLD_RELIEF = register("cold.relief");

    // Stamina / Exhaustion / Dizziness (CC0 FSD50K + sound-effects synthesis)
    public static final DeferredHolder<SoundEvent, SoundEvent> STAMINA_PANT = register("stamina.pant");
    public static final DeferredHolder<SoundEvent, SoundEvent> STAMINA_COUGH = register("stamina.cough");
    public static final DeferredHolder<SoundEvent, SoundEvent> STAMINA_DIZZY_PULSE = register("stamina.dizzy_pulse");

    // In-game Shove (layered foley synthesized via owoevan-dev/sfx-skill)
    public static final DeferredHolder<SoundEvent, SoundEvent> SHOVE_PUSH = register("shove.push");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHOVE_HIT = register("shove.hit");

    // Main Menu adaptive 3-layer seamless C-minor background music (composed via owoevan-dev/music-skill)
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_MENU_PIANO = register("music.menu.piano");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_MENU_SYNTH = register("music.menu.synth");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_MENU_SUSPENSE = register("music.menu.suspense");

    private ModSounds() {
    }

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(AppleTrainMod.id(name)));
    }

    public static void register(IEventBus modEventBus) {
        SOUNDS.register(modEventBus);
    }
}
