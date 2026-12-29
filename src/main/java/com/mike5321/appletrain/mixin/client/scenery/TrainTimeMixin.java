package com.mike5321.appletrain.mixin.client.scenery;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.Journey;
import com.mike5321.appletrain.train.TrainService;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.LevelTimeAccess;
import org.spongepowered.asm.mixin.Mixin;

/** Change only the passenger's sky. The server clock and the client's normal daylight cycle keep advancing. */
@Mixin(ClientLevel.class)
public abstract class TrainTimeMixin implements LevelTimeAccess {
    // Iris uses ClientLevel.getDayTime for worldTime. Vanilla's sky uses LevelTimeAccess.dayTime.
    public long getDayTime() {
        return dayTime();
    }

    @Override
    public long dayTime() {
        ClientLevel level = (ClientLevel) (Object) this;
        var player = ClientStateCache.getLocalPlayer();
        if (player != null && player.level() == level) {
            var train = level.getData(ModAttachments.TRAIN_STATE);
            var view = train.view();
            if (view != null && view.mode() == Journey.Mode.GAME && TrainService.inRound(player)
                    && level.getData(ModAttachments.GAME_STATE).getMapEffect() instanceof com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect) {
                return train.getTimeOfDay().getDayTime();
            }
        }
        return level.getLevelData().getDayTime();
    }
}
