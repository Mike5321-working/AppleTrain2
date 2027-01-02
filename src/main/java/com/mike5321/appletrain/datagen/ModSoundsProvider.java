package com.mike5321.appletrain.datagen;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.data.PackOutput;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.common.data.ExistingFileHelper;
import net.neoforged.neoforge.common.data.SoundDefinitionsProvider;
import net.neoforged.neoforge.registries.DeferredHolder;

import static com.mike5321.appletrain.registry.ModSounds.*;

final class ModSoundsProvider extends SoundDefinitionsProvider {
    ModSoundsProvider(PackOutput output, ExistingFileHelper files) {
        super(output, AppleTrainMod.MOD_ID, files);
    }

    @Override
    public void registerSounds() {
        single(BLOCK_CARGO_BOX_CLOSE, "block/cargo_box/close");
        single(BLOCK_CARGO_BOX_OPEN, "block/cargo_box/open1");
        single(BLOCK_LIGHT_TOGGLE, "block/light_toggle");
        single(BLOCK_PRIVACY_PANEL_TOGGLE, "block/privacy_panel_toggle");
        single(BLOCK_SPACE_BUTTON_TOGGLE, "block/space_button_toggle");
        single(BLOCK_BUTTON_TOGGLE_NO_POWER, "block/toggle_no_power");
        single(BLOCK_DOOR_TOGGLE, "block/toggle_door");
        single(BLOCK_SPRINKLER_RUN, "block/sprinkler_run");
        single(BLOCK_DOOR_LOCKED, "block/door_locked");
        single(TELEPHONE_RING, "block/telephone_ring");

        variants(BLOCK_VENT_SHAFT_BREAK, "block.generic.break", "block/vent_shaft/break", 4);
        variants(BLOCK_VENT_SHAFT_PLACE, "block.generic.place", "block/vent_shaft/break", 4);
        variants(BLOCK_VENT_SHAFT_HIT, "block.generic.hit", "block/vent_shaft/step", 3);
        variants(BLOCK_VENT_SHAFT_STEP, "block.generic.footsteps", "block/vent_shaft/step", 3);
        variants(BLOCK_VENT_SHAFT_FALL, "block.vent_shaft.fall", "block/vent_shaft/step", 3);

        single(ITEM_KEY_DOOR, "item/key_door");
        single(ITEM_LOCKPICK_DOOR, "item/lockpick_door");
        single(ITEM_KNIFE_PREPARE, "item/knife_prepare");
        single(ITEM_KNIFE_STAB, "item/knife_stab");
        single(ITEM_REVOLVER_CLICK, "item/revolver_click");
        single(ITEM_REVOLVER_SHOOT, "item/revolver_shoot");
        single(ITEM_DERRINGER_RELOAD, "item/derringer_reload");
        variants(ITEM_BAT_HIT, "item.bat.hit", "item/bat_hit_", 4);
        single(ITEM_CROWBAR_PRY, "item/crowbar_pry");
        single(ITEM_GRENADE_THROW, "item/grenade_throw");
        single(ITEM_GRENADE_EXPLODE, "item/grenade_explode");

        single(AMBIENT_TRAIN_INSIDE, "ambient/train_inside");
        single(AMBIENT_TRAIN_OUTSIDE, "ambient/train_outside");
        single(AMBIENT_BLACKOUT, "ambient/blackout");
        single(AMBIENT_TRAIN_HORN, "ambient/train_horn");

        single(UI_PIANO, "ui/piano");
        single(UI_PIANO_WIN, "ui/piano_win");
        single(UI_PIANO_LOSE, "ui/piano_lose");
        single(UI_PIANO_STINGER, "ui/piano_stinger");
        single(UI_RISER, "ui/riser");

        variants(DOWNED_BODY_FALL_1P, "downed.body_fall", "downed/body_fall_", 3);
        variants(DOWNED_BODY_FALL_3P, "downed.body_fall", "downed/body_fall_3p_", 3);
        variants(DOWNED_GASP_WEAK, "downed.gasp_weak", "downed/gasp_weak_", 4);
        variants(DOWNED_HEARTBEAT_EARLY, "downed.heartbeat", "downed/heartbeat_early_", 3);
        variants(DOWNED_HEARTBEAT_DEEP, "downed.heartbeat", "downed/heartbeat_deep_", 3);
        variants(DOWNED_TINNITUS_ONSET, "downed.tinnitus", "downed/tinnitus_onset_", 2);
        variants(DOWNED_DRAG_GRAB, "downed.drag_grab", "downed/drag_grab_", 3);
        variants(DOWNED_DRAG_PULL_1P, "downed.drag_pull", "downed/drag_pull_", 4);
        variants(DOWNED_DRAG_PULL_3P, "downed.drag_pull", "downed/drag_pull_3p_", 4);
        variants(DOWNED_DRAGGER_STEP, "downed.dragger_step", "downed/dragger_step_", 4);
        variants(DOWNED_DRAG_DROP, "downed.drag_drop", "downed/drag_drop_", 3);
        variants(DOWNED_RESCUE_WRAP, "downed.rescue_wrap", "downed/rescue_wrap_", 3);
        variants(DOWNED_RESCUE_UP, "downed.rescue_up", "downed/rescue_up_", 2);
        single(COLD_CHILL, "cold/chill");
        single(COLD_RELIEF, "cold/relief");

        variants(STAMINA_PANT, "stamina.pant", "stamina/pant_", 4);
        variants(STAMINA_COUGH, "stamina.cough", "stamina/cough_", 4);
        variants(STAMINA_DIZZY_PULSE, "stamina.dizzy_pulse", "stamina/dizzy_pulse_", 3);

        variants(SHOVE_PUSH, "shove.push", "shove/push_", 3);
        variants(SHOVE_HIT, "shove.hit", "shove/hit_", 3);

        musicLayer(MUSIC_MENU_PIANO, "music/menu_piano");
        musicLayer(MUSIC_MENU_SYNTH, "music/menu_synth");
        musicLayer(MUSIC_MENU_SUSPENSE, "music/menu_suspense");
    }

    private void musicLayer(DeferredHolder<SoundEvent, SoundEvent> event, String path) {
        add(event, definition().with(sound(AppleTrainMod.id(path)).preload(true)));
    }

    private void single(DeferredHolder<SoundEvent, SoundEvent> event, String path) {
        add(event, definition().subtitle("subtitles." + event.getId().getPath()).with(sound(AppleTrainMod.id(path))));
    }

    private void variants(DeferredHolder<SoundEvent, SoundEvent> event, String subtitle, String prefix, int count) {
        var definition = definition().subtitle("subtitles." + subtitle);
        for (int i = 1; i <= count; i++) {
            definition.with(sound(AppleTrainMod.id(prefix + i)));
        }
        add(event, definition);
    }
}
