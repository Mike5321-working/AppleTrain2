package com.mike5321.appletrain.scenery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.chunk.ChunkAccess;

import static net.minecraft.world.level.block.Blocks.*;

/** A terrain pass, a vegetation pass and a civil engineering pass. All writes are chunk-local. */
final class ValleyBlocks {
    static final int RAIL = 112;
    static final int POOL = 65;
    private static final BlockState TRACK = net.minecraft.world.level.block.Blocks.RAIL.defaultBlockState()
            .setValue(RailBlock.SHAPE, RailShape.EAST_WEST);
    private static final BlockState FALL = WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8);
    private final SceneryPlan plan;
    private final ChunkAccess chunk;
    private final int minX, minZ;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final Block trim = optional("brass_casing", CUT_COPPER);
    private final Block beam = optional("industrial_iron_block", POLISHED_DEEPSLATE);
    private final Block window = optional("industrial_iron_window", LIGHT_BLUE_STAINED_GLASS);

    private static Block optional(String name, Block fallback) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create", name)).orElse(fallback);
    }

    ValleyBlocks(SceneryPlan plan, ChunkAccess chunk) {
        this.plan = plan;
        this.chunk = chunk;
        minX = chunk.getPos().getMinBlockX();
        minZ = chunk.getPos().getMinBlockZ();
    }

    static int terrain(SceneryPlan plan, int x, int z) {
        int y = RAIL + plan.ground(x, z);
        // Cut terraces for the mill and watchtower; the spillway has its own forebay.
        if (z >= 20 && z < 60) {
            for (var s : plan.sites()) {
                if (s.kind() != SceneryPlan.Landmark.SPILLWAY && Math.abs(x - s.x()) <= s.halfWidth() + 5
                        && z <= s.z() + s.halfDepth() + 2) y = Math.min(y, RAIL + s.baseY() - 1);
            }
        }
        return y;
    }

    void generate() {
        for (int x = minX; x < minX + 16; x++) {
            for (int z = minZ; z < minZ + 16; z++) column(x, z);
        }
        // Enumerate tree origins beyond each border; never load the owner chunk.
        for (int i = Math.floorDiv(minX - 5, 6); i <= Math.floorDiv(minX + 20, 6); i++) {
            for (int j = Math.floorDiv(minZ - 4, 6); j <= Math.floorDiv(minZ + 19, 6); j++) {
                if (plan.sample(i, j, 14) < .26) continue;
                int x = 6 * i + (int)(plan.sample(i, j, 15) * 5);
                int z = 6 * j + (int)(plan.sample(i, j, 16) * 5);
                tree(x, z);
            }
        }
        for (var s : plan.sites()) {
            if (Math.abs(s.x() - minX - 8) > s.halfWidth() + 12 || Math.abs(s.z() - minZ - 8) > 24) continue;
            switch (s.kind()) {
                case SPILLWAY -> spillway(s);
                case ENGINE_HOUSE -> factory(s);
                case LOOKOUT -> tower(s.x(), RAIL + s.baseY(), s.z(), 6, s.floors(), DARK_OAK_PLANKS);
            }
        }
        if (minX > 448 || minX + 15 < -448) return;
        for (int x = Math.max(-448, minX); x <= Math.min(448, minX + 15); x++) {
            for (int z : new int[]{-12, 12}) if (z + 3 >= minZ && z - 3 < minZ + 16) bridge(x, z);
        }
    }

    private void column(int x, int z) {
        int top = terrain(plan, x, z);
        var climate = plan.biome(x, z);
        boolean snow = climate == SceneryPlan.Biome.SNOW;
        int slope = Math.max(Math.abs(top - terrain(plan, x + 1, z)), Math.abs(top - terrain(plan, x, z + 1)));
        int layer = (int)(plan.noise(x, z, 28, 22) * 6);
        for (int y = chunk.getMinBuildHeight(); y <= top; y++) {
            Block rock = y < 48 ? DEEPSLATE : STONE;
            if (y == chunk.getMinBuildHeight()) rock = BEDROCK;
            else if (y == top && slope < 4) rock = top < POOL ? GRAVEL : snow ? SNOW_BLOCK : GRASS_BLOCK;
            else if (y >= top - 3 && slope < 4) rock = DIRT;
            else if (y > 46 && (y + layer) % 17 < 4) rock = snow ? CALCITE : TUFF;
            chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x & 15, y & 15, z & 15, rock.defaultBlockState(), false);
        }
        for (int y = top + 1; y <= POOL; y++) put(x, y, z, WATER.defaultBlockState());
        if (top >= POOL && slope < 3 && Math.abs(z) > 21 && Math.abs(z) < 46
                && plan.sample(x, z, 23) < .21 && plan.canPlant(x, z, 1)) {
            if (snow) put(x, top+1, z, SNOW.defaultBlockState());
            else if (climate == SceneryPlan.Biome.JUNGLE && plan.sample(x, z, 24) < .27)
                put(x, top+1, z, FLOWERING_AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
            else put(x, top+1, z, FERN.defaultBlockState());
        }
    }

    private void tree(int x, int z) {
        if (!plan.canPlant(x, z, 5)) return;
        int base = terrain(plan, x, z);
        if (base < POOL || Math.abs(terrain(plan, x + 1, z) - base) > 3) return;
        var climate = plan.biome(x, z);
        boolean snow = climate == SceneryPlan.Biome.SNOW;
        boolean jungle = climate == SceneryPlan.Biome.JUNGLE;
        int h = (jungle ? 14 : 7) + (int)(plan.sample(x, z, 17) * 8);
        BlockState leaves = (jungle ? JUNGLE_LEAVES : SPRUCE_LEAVES).defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int dy = 0; dy < (jungle ? 5 : h - 3); dy++) {
            int radius = jungle ? Math.min(4, Math.min(2 + dy, 6 - dy)) : Math.min(3, (dy + 2) / 3 + dy % 2);
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius + 1) continue;
                int y = base + h - dy;
                if (y <= terrain(plan, x + dx, z + dz)) continue;
                put(x + dx, y, z + dz, leaves);
                if (snow && empty(x + dx, y + 1, z + dz)) put(x + dx, y + 1, z + dz, SNOW.defaultBlockState());
            }
        }
        if (jungle) {
            for (int dx : new int[]{-3, 3}) {
                int branch = base + h - 8 - (int)(plan.sample(x + dx, z, 19)*5);
                box(Math.min(x, x+dx), branch, z, Math.max(x,x+dx), branch, z, JUNGLE_LOG);
                for (int j = -2; j <= 2; j++) for (int k = -2; k <= 2; k++) {
                    if (j*j+k*k <= 5) {
                        put(x+dx+j, branch+1, z+k, leaves);
                        if (j*j+k*k < 3) put(x+dx+j, branch+2, z+k, leaves);
                    }
                }
            }
        }
        box(x, base + 1, z, x, base + h - 2, z, jungle ? JUNGLE_LOG : SPRUCE_LOG);
    }

    private void bridge(int x, int z) {
        int span = Math.abs(Math.floorMod(x + 12, 24) - 12);
        box(x, RAIL - 2, z - 3, x, RAIL - 1, z + 3, STONE_BRICKS);
        box(x, RAIL - 1, z - 1, x, RAIL - 1, z + 1, (x & 1) == 0 ? DARK_OAK_PLANKS : GRAVEL);
        if (span <= 1) box(x, POOL - 14, z - 2, x, RAIL - 3, z + 2, DEEPSLATE_BRICKS);
        for (int side : new int[]{z - 3, z + 3}) {
            box(x, RAIL - 4 - (12 - span) * (12 - span) / 12, side, x, RAIL - 2, side, beam);
            if (span == 0 && x != 0) {
                box(x, RAIL, side, x, RAIL + 2, side, DARK_OAK_FENCE);
                put(x, RAIL + 3, side, LANTERN.defaultBlockState());
            }
        }
        put(x, RAIL, z, TRACK);
    }

    private void tower(int x, int y, int z, int r, int floors, Block wall) {
        int front = z - 5, top = y + 5 * floors;
        box(x - r, POOL - 12, front, x + r, y - 1, z + 5, DEEPSLATE_BRICKS);
        box(x - r, y, front, x + r, top, z + 5, wall);
        for (int j = y; j < top; j += 5) {
            box(x - r - 1, j, front - 1, x + r + 1, j, z + 6, beam);
            for (int k = x - r + 2; k < x + r; k += 3) {
                box(k, j + 1, front + 1, k + 1, j + 3, front + 1, OCHRE_FROGLIGHT);
                box(k, j + 1, front, k + 1, j + 3, front, window);
            }
        }
        for (int a : new int[]{x-r, x+r}) box(a, y, front-1, a, top, front-1, trim);
        for (int k = 0; k <= 5; k++) box(x-r-1, top+k, front-1+k, x+r+1, top+k, z+6-k, WEATHERED_CUT_COPPER);
    }

    private void factory(SceneryPlan.Site s) {
        int x = s.x(), z = s.z(), y = RAIL + s.baseY();
        tower(x-8, y, z, 9, s.floors(), BRICKS);
        tower(x+9, y, z, 7, s.floors()+1, BRICKS);
        for (int k = 0; k < 2; k++) {
            int p = x - 11 + 6 * k, top = y + 32 + 6 * k;
            box(p, y+16, z, p+2, top, z+2, BRICKS);
            for (int j = top-9; j <= top; j += 4) box(p,j,z,p+2,j,z+2,QUARTZ_BLOCK);
            put(p+1,top+1,z+1,CAMPFIRE.defaultBlockState());
        }
        wheel(x-7, y+7, z-7);
    }

    private void spillway(SceneryPlan.Site s) {
        int z = s.z(), base = RAIL + s.baseY();
        box(-27, POOL-12, z, 27, base+14, z+5, STONE_BRICKS);
        for (int side : new int[]{-1,1}) {
            tower(side*19, base, z, 7, s.floors() + (side > 0 ? 1 : 0), BRICKS);
            wheel(side*19, base+6, z-7);
            // Vertical penstocks and illuminated maintenance galleries under the machinery.
            for (int a : new int[]{side*13,side*25}) {
                box(a-1,POOL,z-7,a+1,base-1,z-5,WEATHERED_CUT_COPPER);
                for (int j=base-2; j>POOL; j-=7) box(a-1,j,z-8,a+1,j,z-5,trim);
            }
            for (int j = base-2; j > POOL; j-=8) {
                int mid = side*19;
                box(mid-4,j,z-7,mid+4,j,z-6,beam);
                for (int dx = -3; dx <= 3; dx += 3) {
                    box(mid+dx,j-4,z-6,mid+dx,j-2,z-6,OCHRE_FROGLIGHT);
                    box(mid+dx,j-4,z-7,mid+dx,j-2,z-7,window);
                }
            }
        }
        for (int gate = -1; gate <= 1; gate++) {
            int x = gate*7;
            box(x-3, POOL, z-3, x+3, base+14, z-1, DEEPSLATE_BRICKS);
            box(x-2, POOL, z-3, x+2, base+14, z-3, PRISMARINE_BRICKS);
            for (int j = base+13; j > POOL; j-=8) box(x-2,j,z-3,x+2,j,z-3,SEA_LANTERN);
            for (int dx = -2; dx <= 2; dx++) {
                for (int y = POOL + 1; y <= base+14; y++) put(x+dx, y, z-4, FALL);
                put(x+dx, base+15, z-4, WATER.defaultBlockState());
            }
            box(x-3,base+15,z-5,x+3,base+16,z-5,trim);
            box(x-3,base+17,z-4,x+3,base+17,z,beam);
            box(x-3,base+18,z-4,x+3,base+18,z-4,IRON_BARS);
            box(x-3,base+19,z-4,x+3,base+19,z-4,trim);
            for (int dx : new int[]{-3, 3}) {
                box(x+dx,base+16,z-5,x+dx,base+20,z-5,beam);
                put(x+dx,base+21,z-5,LANTERN.defaultBlockState());
            }
        }
        for (int x = -11; x <= 11; x += 7) box(x, POOL, z-5, x+1, base+18, z-4, POLISHED_ANDESITE);
    }

    private void wheel(int x, int y, int z) {
        for (int dx = -5; dx <= 5; dx++) for (int dy = -5; dy <= 5; dy++) {
            int r2 = dx*dx + dy*dy;
            if (r2 > 27 || (r2 < 17 && dx != 0 && dy != 0 && Math.abs(dx) != Math.abs(dy))) continue;
            put(x+dx, y+dy, z, (r2 >= 17 ? trim : DARK_OAK_PLANKS).defaultBlockState());
        }
        box(x-1,y-1,z-1,x+1,y+1,z,beam);
        BlockState motor = optional("creative_motor", AIR).defaultBlockState();
        BlockState gear = optional("large_cogwheel", AIR).defaultBlockState();
        BlockState pinion = optional("cogwheel", AIR).defaultBlockState();
        if (motor.hasProperty(BlockStateProperties.FACING) && gear.hasProperty(BlockStateProperties.AXIS)
                && pinion.hasProperty(BlockStateProperties.AXIS)) {
            put(x, y, z-1, motor.setValue(BlockStateProperties.FACING, Direction.NORTH));
            put(x, y, z-2, gear.setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
            put(x+1, y+1, z-2, pinion.setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
        }
    }

    private boolean empty(int x, int y, int z) {
        return x >= minX && x < minX+16 && z >= minZ && z < minZ+16 && chunk.getBlockState(cursor.set(x,y,z)).isAir();
    }

    private void put(int x, int y, int z, BlockState state) {
        if (x < minX || x >= minX+16 || z < minZ || z >= minZ+16) return;
        chunk.setBlockState(cursor.set(x,y,z), state, false);
        if (state.hasBlockEntity()) {
            // Vanilla's WorldGenRegion convention. Construct the actual entity only on chunk promotion.
            CompoundTag pending = new CompoundTag();
            pending.putString("id", "DUMMY");
            pending.putInt("x", x);
            pending.putInt("y", y);
            pending.putInt("z", z);
            chunk.setBlockEntityNbt(pending);
        }
    }

    private void box(int x0, int y0, int z0, int x1, int y1, int z1, Block block) {
        for (int x = Math.max(minX,x0); x <= Math.min(minX+15,x1); x++)
            for (int z = Math.max(minZ,z0); z <= Math.min(minZ+15,z1); z++)
                for (int y = y0; y <= y1; y++) chunk.setBlockState(cursor.set(x,y,z), block.defaultBlockState(), false);
    }
}
