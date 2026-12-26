package incari.client.mission;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ShortOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * Where a crowd can walk, remembered cell by cell: the maps hardly ever change, so each cell's asked
 * of the world once. Everyone who follows the ground this way moves without the game's own collision
 * work, which is what lets hundreds be out. Server thread.
 */
final class Ground {

    /** Whether a cell can be stood in: 1 yes, 2 no. */
    private final Long2ByteOpenHashMap cells = new Long2ByteOpenHashMap();

    /** After blocks have changed (a door blown open). */
    void forget() {
        this.cells.clear();
        java.util.Arrays.fill(this.tops, UNKNOWN);
    }

    // Open ground, one height a column: what's under the sky at the council, craters and all.

    private static final int SPAN = 512;
    private static final float UNKNOWN = Float.NEGATIVE_INFINITY;
    private final float[] tops = new float[SPAN * SPAN];

    {
        java.util.Arrays.fill(this.tops, UNKNOWN);
    }

    /** The floor's changed round here. */
    void changed(Vec3 at, double radius) {
        this.cells.clear(); // or they'd go on standing where the floor was
        int r = net.minecraft.util.Mth.ceil(radius), cx = net.minecraft.util.Mth.floor(at.x), cz = net.minecraft.util.Mth.floor(at.z);
        for (int z = cz - r; z <= cz + r; z++) {
            for (int x = cx - r; x <= cx + r; x++) {
                this.tops[(z & SPAN - 1) * SPAN + (x & SPAN - 1)] = UNKNOWN;
            }
        }
    }

    /** The council plaza's floor in a column, or NaN off it. */
    double column(ServerLevel level, int x, int z) {
        int i = (z & SPAN - 1) * SPAN + (x & SPAN - 1);
        float known = this.tops[i];
        if (known == UNKNOWN) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, 0, z);
            int y = net.minecraft.util.Mth.floor(Council.MIDDLE.y);
            if (Math.abs(x - Council.MIDDLE.x) > 230 || Math.abs(z - Council.MIDDLE.z) > 230 || !level.isLoaded(pos)) {
                return Double.NaN;
            }
            known = Float.NaN;
            if (Council.wall(x, z)) {
                // The top of the great wall, over the gallery that's inside it.
                for (int at = y + 17; at > y + 8; at--) {
                    VoxelShape shape = level.getBlockState(pos.set(x, at, z)).getCollisionShape(level, pos);
                    if (!shape.isEmpty()) {
                        if (at < y + 17) {
                            known = (float) (at + shape.max(Direction.Axis.Y));
                        }
                        break;
                    }
                }
                if (!Float.isNaN(known)) {
                    this.tops[i] = known;
                    return known;
                }
            }
            // Open from head height down to the first thing that can be stood on (a crater's floor, the steps out of
            // the gate); where that's no way down, the stands and the steps up.
            if (GridPath.open(level, pos.set(x, y + 2, z)) && GridPath.open(level, pos.set(x, y + 1, z))) {
                for (int at = y; at > y - 24; at--) {
                    VoxelShape shape = level.getBlockState(pos.set(x, at, z)).getCollisionShape(level, pos);
                    if (!shape.isEmpty()) {
                        known = (float) (at + shape.max(Direction.Axis.Y));
                        break;
                    }
                }
            } else if (!Council.inside(x + 0.5, z + 0.5, 0)) {
                for (int at = y + 1; at < y + 26; at++) {
                    VoxelShape shape = level.getBlockState(pos.set(x, at, z)).getCollisionShape(level, pos);
                    if (!shape.isEmpty() && GridPath.open(level, pos.set(x, at + 1, z)) && GridPath.open(level, pos.set(x, at + 2, z))) {
                        known = (float) (at + shape.max(Direction.Axis.Y));
                        break;
                    }
                }
            }
            this.tops[i] = known;
        }
        return known;
    }

    /** A cell's floor height, or NaN where nobody can stand. */
    double floor(ServerLevel level, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        byte known = this.cells.get(key);
        BlockPos pos = new BlockPos(x, y, z);
        if (known == 0) {
            boolean loaded = level.isLoaded(pos);
            known = (byte) (loaded && GridPath.standable(level, pos) ? 1 : 2);
            if (loaded) {
                if (this.cells.size() > 160_000) {
                    this.cells.clear();
                }
                this.cells.put(key, known);
            }
        }
        if (known == 2) {
            return Double.NaN;
        }
        BlockPos below = pos.below();
        VoxelShape shape = level.getBlockState(below).getCollisionShape(level, below);
        return shape.isEmpty() ? y : y - 1 + shape.max(Direction.Axis.Y);
    }

    boolean stands(ServerLevel level, int x, int y, int z) {
        return !Double.isNaN(this.floor(level, x, y, z));
    }

    /** The floor in a column within a step up or three down, or NaN. */
    double under(ServerLevel level, int x, int y, int z) {
        for (int dy = 0; dy < 6; dy++) {
            int at = dy == 0 ? 0 : dy == 1 ? 1 : 1 - dy;
            double floor = this.floor(level, x, y + at, z);
            if (!Double.isNaN(floor)) {
                return floor;
            }
        }
        return Double.NaN;
    }

    /** One map of the ways to a place, shared by all who go there: made a slice a tick, then swapped in. */
    static final class Flow {
        private final Ground ground;
        private final int most;
        private Long2ShortOpenHashMap field = new Long2ShortOpenHashMap();
        private @Nullable Long2ShortOpenHashMap making;
        private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        private int rest;

        Flow(Ground ground, int most) {
            this.ground = ground;
            this.most = most;
            this.field.defaultReturnValue(Short.MAX_VALUE);
        }

        boolean ready() {
            return !this.field.isEmpty();
        }

        void clear() {
            this.field.clear();
            this.making = null;
            this.queue.clear();
        }

        void tick(ServerLevel level, BlockPos goal) {
            Long2ShortOpenHashMap next = this.making;
            if (next == null) {
                if (this.rest-- > 0) {
                    return;
                }
                this.rest = 6;
                BlockPos at = GridPath.ground(level, goal);
                if (at == null) {
                    return;
                }
                next = new Long2ShortOpenHashMap(this.most);
                next.defaultReturnValue(Short.MAX_VALUE);
                this.queue.clear();
                this.queue.enqueue(at.asLong());
                next.put(at.asLong(), (short) 0);
                this.making = next;
            }
            for (int budget = 700; budget > 0; budget--) {
                if (this.queue.isEmpty() || next.size() > this.most) {
                    this.field = next;
                    this.making = null;
                    return;
                }
                long key = this.queue.dequeueLong();
                int x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);
                short steps = (short) (next.get(key) + 1);
                for (int way = 0; way < 4; way++) {
                    int nx = x + (way == 0 ? 1 : way == 1 ? -1 : 0), nz = z + (way == 2 ? 1 : way == 3 ? -1 : 0);
                    // From there to here: a step up of one, or a drop of three, at most.
                    for (int ny = y - 1; ny <= y + 3; ny++) {
                        long to = BlockPos.asLong(nx, ny, nz);
                        if (!next.containsKey(to) && this.ground.stands(level, nx, ny, nz)) {
                            next.put(to, steps);
                            this.queue.enqueue(to);
                        }
                    }
                }
            }
        }

        /** Steps to the goal from a column near this height. */
        short steps(int x, int y, int z) {
            for (int dy = 0; dy < 6; dy++) {
                int at = dy == 0 ? 0 : dy == 1 ? 1 : 1 - dy;
                short steps = this.field.get(BlockPos.asLong(x, y + at, z));
                if (steps != Short.MAX_VALUE) {
                    return steps;
                }
            }
            return Short.MAX_VALUE;
        }

        /** Which way to go from here (or, {@code away}, to back off), or null where the map doesn't reach. */
        @Nullable Vec3 way(Vec3 me, boolean away) {
            int cx = net.minecraft.util.Mth.floor(me.x), cy = net.minecraft.util.Mth.floor(me.y + 0.55), cz = net.minecraft.util.Mth.floor(me.z);
            short here = this.steps(cx, cy, cz);
            short best = here;
            double bestX = 0, bestZ = 0;
            for (int way = 0; way < 8; way++) {
                int ox = way < 2 ? (way == 0 ? 1 : -1) : way < 4 ? 0 : (way & 1) == 0 ? 1 : -1;
                int oz = way < 2 ? 0 : way < 4 ? (way == 2 ? 1 : -1) : way < 6 ? 1 : -1;
                if (ox != 0 && oz != 0 && (this.steps(cx + ox, cy, cz) == Short.MAX_VALUE || this.steps(cx, cy, cz + oz) == Short.MAX_VALUE)) {
                    continue; // no cutting corners
                }
                short steps = this.steps(cx + ox, cy, cz + oz);
                if (away ? steps != Short.MAX_VALUE && (best == Short.MAX_VALUE || steps > best) : steps < best) {
                    best = steps;
                    bestX = cx + ox + 0.5 - me.x;
                    bestZ = cz + oz + 0.5 - me.z;
                }
            }
            return best == here ? null : new Vec3(bestX, 0, bestZ);
        }
    }
}
