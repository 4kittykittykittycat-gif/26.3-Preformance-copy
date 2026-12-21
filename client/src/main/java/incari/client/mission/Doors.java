package incari.client.mission;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * The mission's metal shutters: boxes of blocks set or cleared a layer a tick (7 layers, 350 ms)
 * with chain sounds. Closing never fills a block an entity stands in: that layer waits a tick.
 * Coordinates are local, inclusive (MissionMap: world y = local y + 64). Server thread.
 */
final class Doors {

    /** A shutter: its box and what it's made of when shut. */
    record Door(int x0, int y0, int z0, int x1, int y1, int z1, BlockState shut) {
        AABB box() {
            return new AABB(this.x0, this.y0 + 64, this.z0, this.x1 + 1, this.y1 + 65, this.z1 + 1);
        }
    }

    /** Whether a world position is part of any mission door (bandits never mine these). */
    static boolean inAny(net.minecraft.core.BlockPos pos) {
        for (Door door : new Door[] {VAULT_ARCH, VAULT_WEST, VAULT_EAST}) {
            if (pos.getX() >= door.x0() && pos.getX() <= door.x1() && pos.getZ() >= door.z0() && pos.getZ() <= door.z1()
                    && pos.getY() >= door.y0() + 64 && pos.getY() <= door.y1() + 64) {
                return true;
            }
        }
        return false;
    }

    /** The vault's three ways out (Prison-Record.schem): the south arch and the two side passages. */
    static final Door VAULT_ARCH = new Door(-4, 1, 11, 4, 9, 11, Blocks.IRON_BARS.defaultBlockState());
    static final Door VAULT_WEST = new Door(-24, 1, -8, -24, 6, -3, Blocks.IRON_BARS.defaultBlockState());
    static final Door VAULT_EAST = new Door(24, 1, -8, 24, 6, -3, Blocks.IRON_BARS.defaultBlockState());

    private record Motion(Door door, boolean close, int[] layer) {}

    private final List<Motion> moving = new ArrayList<>();

    /** Starts a door moving; closing goes top down, opening bottom up (a shutter). */
    void move(Door door, boolean close) {
        this.moving.removeIf(m -> m.door == door);
        this.moving.add(new Motion(door, close, new int[] {0}));
    }

    /** Sets a door at once (setting up, restoring a checkpoint). */
    static void set(ServerLevel level, Door door, boolean shut) {
        for (int y = door.y0; y <= door.y1; y++) {
            layer(level, door, y, shut);
        }
    }

    boolean moving() {
        return !this.moving.isEmpty();
    }

    void tick(ServerLevel level) {
        for (Iterator<Motion> it = this.moving.iterator(); it.hasNext(); ) {
            Motion motion = it.next();
            Door door = motion.door;
            int count = door.y1 - door.y0 + 1;
            int index = motion.layer[0];
            int y = motion.close ? door.y1 - index : door.y0 + index;
            if (motion.close) {
                AABB slab = new AABB(door.x0, y + 64, door.z0, door.x1 + 1, y + 65, door.z1 + 1);
                if (!level.getEntities((net.minecraft.world.entity.Entity) null, slab, e -> e.isAlive() && !e.isSpectator()
                                && !(e instanceof net.minecraft.world.entity.Interaction))
                        .isEmpty()) {
                    continue;
                }
            }
            layer(level, door, y, motion.close);
            BlockPos middle = BlockPos.containing((door.x0 + door.x1) / 2.0, y + 64, (door.z0 + door.z1) / 2.0);
            level.playSound(null, middle, index % 2 == 0 ? SoundEvents.CHAIN_PLACE : SoundEvents.CHAIN_HIT, SoundSource.BLOCKS,
                    1.0F, motion.close ? 0.7F : 0.9F);
            if (index == 0) {
                level.playSound(null, middle, motion.close ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.IRON_DOOR_OPEN,
                        SoundSource.BLOCKS, 1.0F, 0.6F);
            }
            motion.layer[0]++;
            if (motion.layer[0] >= count) {
                it.remove();
            }
        }
    }

    private static void layer(ServerLevel level, Door door, int y, boolean shut) {
        BlockState state = shut ? door.shut : Blocks.AIR.defaultBlockState();
        for (int x = door.x0; x <= door.x1; x++) {
            for (int z = door.z0; z <= door.z1; z++) {
                BlockPos pos = new BlockPos(x, y + 64, z);
                // Bars join their neighbours and the walls, as if placed by hand.
                level.setBlock(pos, shut ? net.minecraft.world.level.block.Block.updateFromNeighbourShapes(state, level, pos) : state, 3);
            }
        }
    }
}
