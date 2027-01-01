package com.mike5321.appletrain.game.story;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.item.HostBookItem;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState.GameStatus;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.train.TrainService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** One private reply per request. A handbook never stores a copy of the ledger. */
public final class HostDesk {
    private HostDesk() {}
    public static final int READ=0, REMIND=1, START=2;

    public static CompoundTag request(ServerPlayer host, int action, int target, long revision) {
        var out=new CompoundTag();
        if (!HostBookItem.eligible(host) || !host.getMainHandItem().is(ModItems.HOST_BOOK.get())) {
            out.putString("denied","请由未参演的管理员在主世界手持手册。");
            return out;
        }
        var level=host.serverLevel();
        var game=level.getData(ModAttachments.GAME_STATE);
        var trip=level.getData(ModAttachments.JOURNEY);
        if (game.getGameStatus()==GameStatus.INACTIVE) {
            if (TrainService.occupied(level)) {
                out.putString("transition","正在拼装或回收模块化列车…");
                return out;
            }
            var ready=GameFunctions.getReadyPlayerList(level);
            var names=ready.stream().map(p -> p.getGameProfile().getName()).sorted().toList();
            long key=trip.hostRevision();
            for (UUID id:ready.stream().map(ServerPlayer::getUUID).sorted().toList())
                key=31*key+id.hashCode();
            out.putLong("revision",key);
            out.putBoolean("lobby",true);
            out.putInt("chapter",trip.nextChapter());
            out.putInt("ready",ready.size());
            out.putString("names",String.join("、",names.stream().limit(128).toList()));
            out.putBoolean("inside",ready.contains(host));
            if (action==START) {
                int chapter=target/100-1, scene=target%100;
                boolean started=false;
                if (revision!=key || ready.contains(host) || chapter<0 || chapter>=3 || scene<0 || scene>12) {
                    out.putString("feedback","名单已变或配置无效。请站在准备区外重新确认。");
                } else if (!TrainGame.selected(level)) {
                    out.putString("feedback","未选定模块化列车方案，请先执行 /appletrain:train select <方案>。");
                } else if (scene==0 && ready.size()>=6 && ready.size()<=40) {
                    started=GameFunctions.startGame(level,ModGameModes.BAIYU,ModMapEffects.HARPY_EXPRESS_NIGHT,
                            GameConstants.getInTicks(ModGameModes.BAIYU.defaultStartTime,0));
                    if (!started) out.putString("feedback","列车正忙或无法准备，未开局。");
                } else if (scene==0) {
                    out.putString("feedback","准备人数不符，未开局。");
                } else {
                    started=GameFunctions.startRehearsal(level,new StoryBook.Rehearsal(chapter,scene));
                    if (!started) out.putString("feedback","准备人数不符或列车无法准备，未开局。");
                }
                if (started) {
                    trip.confirmHostRoster(ready,chapter);
                    out.remove("lobby");
                    out.putString("transition","正在拼装列车，等待人物卡发放…");
                }
            }
        } else if (game.getGameStatus()==GameStatus.ACTIVE && game.getGameMode()==ModGameModes.BAIYU) {
            if (action==REMIND)
                out.putString("feedback",trip.remind(level,target,revision));
            trip.writeHostReport(level,out);
        } else {
            out.putString("transition",game.getGameStatus()==GameStatus.STARTING ? "正在发车…" :
                    game.getGameStatus()==GameStatus.STOPPING ? "正在返回大厅…" : "当前未运行白榆线剧情。");
        }
        return out;
    }
}
