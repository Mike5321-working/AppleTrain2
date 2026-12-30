package com.mike5321.appletrain.item;

import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.world.phys.Vec3;

public class RevolverItem extends PistolItem {
    public static final Vec3 DEFAULT_FLASH_OFFSET = new Vec3(0.1f, 0.275f, -0.25f);

    public RevolverItem(Properties properties) {
        super(properties);
    }

    @Override
    protected ClientHooks.GunKind getGunKind() {
        return ClientHooks.GunKind.REVOLVER;
    }
}
