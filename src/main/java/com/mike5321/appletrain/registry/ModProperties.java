package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.block.property.CouchArms;
import com.mike5321.appletrain.block.property.OrnamentShape;
import com.mike5321.appletrain.block.property.RailingShape;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;

public final class ModProperties {
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    public static final BooleanProperty INTERACTION_COOLDOWN = BooleanProperty.create("interaction_cooldown");
    public static final BooleanProperty LEFT = BooleanProperty.create("left");
    public static final BooleanProperty OPAQUE = BooleanProperty.create("opaque");
    public static final BooleanProperty RIGHT = BooleanProperty.create("right");
    public static final BooleanProperty SUPPORT = BooleanProperty.create("support");
    public static final BooleanProperty TOP = BooleanProperty.create("top");

    public static final EnumProperty<CouchArms> COUCH_ARMS = EnumProperty.create("arms", CouchArms.class);
    public static final EnumProperty<OrnamentShape> ORNAMENT_SHAPE = EnumProperty.create("shape", OrnamentShape.class);
    public static final EnumProperty<RailingShape> RAILING_SHAPE = EnumProperty.create("shape", RailingShape.class);

    private ModProperties() {
    }
}
