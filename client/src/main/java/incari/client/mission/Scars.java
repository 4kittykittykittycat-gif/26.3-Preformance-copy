package incari.client.mission;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * What the council's explosions do to its floor, and the floor made whole again. A cart digs by the
 * game's own rule for a blast (the same rays, losing the same strength to the same blocks). The orbital
 * strike's 1,169 TNT were let off once by that rule on this floor (their landing places are
 * {@link Orbital}'s) and the hole they left is kept here, since working it out while playing would
 * stop a small computer for seconds. Server thread.
 */
final class Scars {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** How far down a cart may dig: many on one spot make a pit, not a shaft. */
    private static final int DEEPEST = 4;
    /** No cart breaks the floor farther out than this: the end's scenes are there. */
    private static final double CARTS = 86;
    private static final int REACH = 90, ACROSS = REACH * 2 + 1;
    /** A marker in the world's folder while the floor's broken, for after a reload. */
    private static final String MARK = "unstable-scars";
    /** Three bits a column, 181 by 181, how many blocks are gone from its top. */
    private static final String HOLE = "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";

    private final LongOpenHashSet broken = new LongOpenHashSet();
    private static byte[] hole = new byte[0];
    private boolean struck;
    private boolean marked;

    /** The floor's top block's y: people stand one above. */
    private static int floor() {
        return Mth.floor(Council.MIDDLE.y) - 1;
    }

    private static Path mark(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve(MARK);
    }

    private void breaks(ServerLevel level, BlockPos pos) {
        if (!this.marked) {
            this.marked = true;
            try {
                Files.writeString(mark(level), "1");
            } catch (IOException e) {
                LOGGER.warn("[Unstable] Couldn't mark the floor broken", e);
            }
        }
        this.broken.add(pos.asLong());
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /** One TNT's worth, by the game's rule. Returns how many blocks went. */
    int dig(ServerLevel level, Vec3 at, float power) {
        RandomSource random = level.getRandom();
        int cx = Mth.floor(at.x), cy = Mth.floor(at.y), cz = Mth.floor(at.z);
        final int half = 7, side = half * 2 + 1;
        // Each block's strength is asked for once, however many rays go through it.
        float[] strength = new float[side * side * side];
        boolean[] gone = new boolean[strength.length];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int xx = 0; xx < 16; xx++) {
            for (int yy = 0; yy < 16; yy++) {
                for (int zz = 0; zz < 16; zz++) {
                    if (xx != 0 && xx != 15 && yy != 0 && yy != 15 && zz != 0 && zz != 15) {
                        continue;
                    }
                    double dx = xx / 15.0F * 2.0F - 1.0F, dy = yy / 15.0F * 2.0F - 1.0F, dz = zz / 15.0F * 2.0F - 1.0F;
                    double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    dx = dx / length * 0.3;
                    dy = dy / length * 0.3;
                    dz = dz / length * 0.3;
                    float left = power * (0.7F + random.nextFloat() * 0.6F);
                    double x = at.x, y = at.y, z = at.z;
                    for (; left > 0.0F; left -= 0.22500001F) {
                        int ix = Mth.floor(x) - cx + half, iy = Mth.floor(y) - cy + half, iz = Mth.floor(z) - cz + half;
                        if (ix < 0 || iy < 0 || iz < 0 || ix >= side || iy >= side || iz >= side) {
                            break;
                        }
                        int i = (iy * side + iz) * side + ix;
                        float hard = strength[i];
                        if (hard == 0) {
                            BlockState state = level.getBlockState(pos.set(ix - half + cx, iy - half + cy, iz - half + cz));
                            hard = state.isAir() ? -1 : pos.getY() < floor() - DEEPEST + 1 ? 1.0E6F : state.getBlock().getExplosionResistance() + 0.3F;
                            strength[i] = hard;
                        }
                        if (hard > 0) {
                            left -= hard * 0.3F;
                            if (left > 0.0F) {
                                gone[i] = true;
                            }
                        }
                        x += dx;
                        y += dy;
                        z += dz;
                    }
                }
            }
        }
        int count = 0;
        for (int i = 0; i < gone.length; i++) {
            if (gone[i]) {
                pos.set(i % side - half + cx, i / side / side - half + cy, i / side % side - half + cz);
                if (Math.hypot(pos.getX() - Council.MIDDLE.x, pos.getZ() - Council.MIDDLE.z) < CARTS && !level.getBlockState(pos).hasBlockEntity()) {
                    this.breaks(level, pos.immutable());
                    count++;
                }
            }
        }
        return count;
    }

    boolean struck() {
        return this.struck;
    }

    /** How deep the strike's hole is in a column, by its place from the middle. */
    static int depth(int dx, int dz) {
        if (Math.abs(dx) > REACH || Math.abs(dz) > REACH) {
            return 0;
        }
        if (hole.length == 0) {
            byte[] packed = Base64.getDecoder().decode(HOLE), out = new byte[(ACROSS * ACROSS * 3 + 7) / 8];
            Inflater inflater = new Inflater();
            inflater.setInput(packed);
            try {
                inflater.inflate(out);
            } catch (DataFormatException e) {
                LOGGER.error("[Unstable] The crater can't be read", e);
            } finally {
                inflater.end();
            }
            hole = out;
        }
        int at = (dz + REACH) * ACROSS + dx + REACH, depth = 0;
        for (int bit = 0; bit < 3; bit++, at += ACROSS * ACROSS) {
            depth |= (hole[at >> 3] >> 7 - (at & 7) & 1) << bit;
        }
        return depth;
    }

    /** The strike's hole, the part of it between two distances from the middle. */
    int strike(ServerLevel level, double from, double to) {
        this.struck = true;
        BlockPos middle = BlockPos.containing(Council.MIDDLE);
        int most = Math.min(REACH, Mth.ceil(to)), count = 0;
        for (int dz = -most; dz <= most; dz++) {
            for (int dx = -most; dx <= most; dx++) {
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r < from || r >= to) {
                    continue;
                }
                for (int down = depth(dx, dz); down > 0; down--) {
                    BlockPos pos = middle.offset(dx, -down, dz);
                    if (!level.getBlockState(pos).isAir()) {
                        this.breaks(level, pos);
                        count++;
                    }
                }
            }
        }
        return count;
    }

    /** Every block back as the map has it. */
    void heal(ServerLevel level) {
        long began = System.nanoTime();
        int count = 0;
        long[] keys = this.broken.toLongArray();
        java.util.Arrays.sort(keys); // side by side, so the map's tiles are each read once
        for (long key : keys) {
            count += put(level, BlockPos.of(key));
        }
        this.broken.clear();
        this.struck = false;
        if (!this.marked && Files.exists(mark(level))) {
            // Broken before the page was reloaded: which blocks isn't known any more, so every one's looked at.
            BlockPos middle = BlockPos.containing(Council.MIDDLE);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -REACH; dx <= REACH; dx++) {
                for (int dz = -REACH; dz <= REACH; dz++) {
                    for (int dy = -9; dy <= 1; dy++) {
                        count += put(level, pos.setWithOffset(middle, dx, dy, dz).immutable());
                    }
                }
            }
            this.marked = true;
        }
        if (this.marked) {
            this.marked = false;
            try {
                Files.deleteIfExists(mark(level));
            } catch (IOException e) {
                LOGGER.warn("[Unstable] Couldn't clear the floor's mark", e);
            }
            LOGGER.info("[Unstable] The council's floor is whole again: {} blocks in {} ms", count, (System.nanoTime() - began) / 1_000_000);
        }
    }

    private static int put(ServerLevel level, BlockPos pos) {
        BlockState was = Region.COUNCIL.block(pos.getX(), pos.getY(), pos.getZ());
        if (level.getBlockState(pos) == was || was.hasBlockEntity()) {
            return 0;
        }
        level.setBlock(pos, was, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        return 1;
    }
}
