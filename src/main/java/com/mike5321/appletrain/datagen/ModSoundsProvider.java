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
        single(ITEM_PSYCHO_ARMOUR, "item/psycho_armour");

        single(AMBIENT_TRAIN_INSIDE, "ambient/train_inside");
        single(AMBIENT_TRAIN_OUTSIDE, "ambient/train_outside");
        single(AMBIENT_PSYCHO_DRONE, "ambient/psycho_drone");
        single(AMBIENT_BLACKOUT, "ambient/blackout");
        single(AMBIENT_TRAIN_HORN, "ambient/train_horn");

        single(UI_SHOP_BUY, "ui/shop_buy");
        single(UI_SHOP_BUY_FAIL, "ui/shop_buy_fail");
        single(UI_PIANO, "ui/piano");
        single(UI_PIANO_WIN, "ui/piano_win");
        single(UI_PIANO_LOSE, "ui/piano_lose");
        single(UI_PIANO_STINGER, "ui/piano_stinger");
        single(UI_RISER, "ui/riser");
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
