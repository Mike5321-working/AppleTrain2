package com.mike5321.appletrain.item;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import java.util.List;

/** The client handles use before vanilla's spectator restriction. Authority stays on the server. */
public final class HostBookItem extends Item {
    public HostBookItem() {
        super(new Properties().stacksTo(1));
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.appletrain.host_book.usage").withStyle(ChatFormatting.GOLD));
    }

    public static boolean eligible(ServerPlayer player) {
        var level=player.serverLevel();
        var game=level.getData(ModAttachments.GAME_STATE);
        return player.createCommandSourceStack().hasPermission(2) && level==level.getServer().overworld()
                && (!game.isRunning() || (game.getRole(player)==null
                && (game.getGameMode()!=ModGameModes.BAIYU || level.getData(ModAttachments.JOURNEY).card(player.getUUID())==null)));
    }

    public static int equip(ServerPlayer p) {
        if (!eligible(p)) {
            p.sendSystemMessage(Component.literal("仅限主世界中未参演的管理员使用。"));
            return 0;
        }
        var inv=p.getInventory();
        var book=ModItems.HOST_BOOK.get();
        if (!p.getMainHandItem().is(book)) {
            int index=-1;
            for (int i=0;i<inv.getContainerSize();i++) {
                if (inv.getItem(i).is(book)) { index=i; break; }
            }
            ItemStack manual=index<0 ? new ItemStack(book) : inv.getItem(index);
            if (index<0 && !p.getMainHandItem().isEmpty()) {
                index=inv.getFreeSlot();
                if (index<0) {
                    p.sendSystemMessage(Component.literal("请先腾出一个背包空位。"));
                    return 0;
                }
            }
            if (index>=0) inv.setItem(index,p.getMainHandItem());
            p.setItemInHand(InteractionHand.MAIN_HAND,manual);
            p.inventoryMenu.broadcastChanges();
        }
        p.sendSystemMessage(Component.literal("主持人手册已放到主手。站在准备区外，右键打开。旁观时也可右键。"));
        return 1;
    }

    /** Normal round cleanup still removes everything except one existing operator handbook. */
    public static void clearForLobby(ServerPlayer player) {
        var inv=player.getInventory();
        ItemStack saved=ItemStack.EMPTY;
        if (player.createCommandSourceStack().hasPermission(2)) {
            for (int i=0;i<inv.getContainerSize();i++) {
                if (inv.getItem(i).is(ModItems.HOST_BOOK.get())) {
                    saved=inv.getItem(i).copyWithCount(1);
                    break;
                }
            }
        }
        inv.clearContent();
        if (!saved.isEmpty()) player.setItemInHand(InteractionHand.MAIN_HAND,saved);
    }
}
