package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;

/** Tray coordinates are in 1/600 model units. Angles cross the network in milliradians. */
public enum TrunkPiece {
    MEDKIT(205, 162, -230, 295, 196, 108),
    FIRECRACKER(175, 397, 480, 147, 195, 101),
    KEY(446, 247, -290, 221, 98, 19),
    LETTER(535, 192, 190, 302, 199, 38),
    CROWBAR(594, 404, -230, 470, 96, 37),
    WATER(936, 264, 310, 137, 373, 108);

    public static final List<TrunkPiece> ALL = List.of(values());
    public final int x, z, angle, width, depth, height;

    TrunkPiece(int x, int z, int angle, int width, int depth, int height) {
        this.x = x;
        this.z = z;
        this.angle = angle;
        this.width = width;
        this.depth = depth;
        this.height = height;
    }

    public String label() {
        return "appletrain.trunk." + name().toLowerCase(java.util.Locale.ROOT);
    }

    public record Position(int x, int z, int angle) {}

    public Position fit(int x, int z, int angle) {
        angle = Mth.clamp(angle, -3142, 3142);
        int a = (int)Math.ceil(extent(angle / 1000.0)) + 9;
        int b = (int)Math.ceil(extent(angle / 1000.0 + Math.PI / 2)) + 9;
        return new Position(Mth.clamp(x, a, 1120 - a), Mth.clamp(z, b, 580 - b), angle);
    }

    private double extent(double angle) {
        return (width * Math.abs(Math.cos(angle)) + depth * Math.abs(Math.sin(angle))) / 2;
    }

    // Test both objects' local axes so the bottom key is uncovered when the letters move away.
    boolean overlaps(Position a, TrunkPiece other, Position b) {
        double u = a.angle / 1000.0, v = b.angle / 1000.0;
        for (double axis : new double[]{u, u + Math.PI / 2, v, v + Math.PI / 2}) {
            double separation = Math.abs((a.x - b.x) * Math.cos(axis) + (a.z - b.z) * Math.sin(axis));
            if (separation >= .94 * (extent(u - axis) + other.extent(v - axis))) return false;
        }
        return true;
    }

    ItemStack create(String room) {
        ItemStack stack = switch (this) {
            case MEDKIT -> ModItems.MEDKIT.toStack();
            case FIRECRACKER -> ModItems.FIRECRACKER.toStack();
            case KEY -> ModItems.KEY.toStack();
            case LETTER -> ModItems.LETTER.toStack();
            case CROWBAR -> ModItems.CROWBAR.toStack();
            case WATER -> PotionContents.createItemStack(net.minecraft.world.item.Items.POTION, Potions.WATER);
        };
        if (this == KEY || this == LETTER) {
            stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(room)
                    .withStyle(style -> style.withItalic(false).withColor(0xFF8C00)))));
        }
        if (this == WATER) stack.set(DataComponents.ITEM_NAME, Component.translatable(label()));
        return stack;
    }
}
