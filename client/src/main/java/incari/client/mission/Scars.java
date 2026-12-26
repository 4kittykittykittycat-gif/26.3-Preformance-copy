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
 * What the council's explosions do to its floor, and the floor made whole again. Nothing's worked out
 * while playing: an orbital strike's TNT was let off once by the game's own rule for a blast on this
 * floor (its landing places are {@link Orbital}'s), and so were eight TNT minecarts, and the holes they
 * left are kept here and stamped in. Server thread.
 */
final class Scars {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** How far down a cart may dig: many on one spot make a pit, not a shaft. */
    private static final int DEEPEST = 13;
    private static final int REACH = 40, ACROSS = REACH * 2 + 1;
    static final int AREA = 120;
    /** Where strikes land, from the middle: the scene's three first. */
    static final Vec3[] STRIKES = {
        new Vec3(-44, 0, 34), new Vec3(-50, 0, 0), new Vec3(-44, 0, -34),
        // Wemmbu's twenty in the battle, wherever the most of them are.
        new Vec3(-72, 0, -84), new Vec3(-72, 0, -46), new Vec3(-76, 0, -6), new Vec3(-72, 0, 40), new Vec3(-72, 0, 82),
        new Vec3(-34, 0, -88), new Vec3(-34, 0, -48), new Vec3(-34, 0, 46), new Vec3(-34, 0, 86), new Vec3(4, 0, -84),
        new Vec3(2, 0, -52), new Vec3(-6, 0, 4), new Vec3(2, 0, 54), new Vec3(4, 0, 86), new Vec3(38, 0, -84),
        new Vec3(46, 0, -52), new Vec3(40, 0, 2), new Vec3(46, 0, 50), new Vec3(38, 0, 82), new Vec3(-52, 0, 22)
    };
    /** How many of them are the scene's. */
    static final int SCENE = 3;
    /** Eight carts' holes, eleven by eleven: how deep each column goes. */
    private static final String[] CARTED = {
        "0000000000000000000000000011110000001111100000111221100001122210000011222110000011111000000111110000000000000000000000000",
        "0000000000000000000000001111110000011111110000111211100001122211000011121110000111111100001001100000000000000000000000000",
        "0000000000000000000000000111100000011111110000111211100001112211000011122110000111111100000111100000000000000000000000000",
        "0000000000000000000000000011110000011111100000111221100001122211000011122110000111111100000111110000000000000000000000000",
        "0000000000000000000000000111110000011111110000111211100001122211000011221110000011111100001011100000000000000000000000000",
        "0000000000000000000000000111110000011111110000112111100000122211000011121100000111111100000111110000000000000000000000000",
        "0000000000000000000000000111100000011111110000011221000001112211000011221110000111111100000011110000000000000000000000000",
        "0000000000000000000000001110110000011111110000111211100001122211000011221110000111111100000111100000000000000000000000000",
    };
    /** A marker in the world's folder while the floor's broken, for after a reload. */
    private static final String MARK = "unstable-scars";
    /**
     * Four strikes' holes, three bits a column, 81 by 81 each, how many blocks are gone from its top: what the
     * game's own blasts leave of stone when a strike's TNT goes off together, each one's rays cast, and
     * nothing smoothed. Plates, pits, and bits still standing.
     */
    private static final String HOLE = String.join("",
            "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");
    private static final int KINDS = 4;

    private final LongOpenHashSet broken = new LongOpenHashSet();
    private static byte[] hole = new byte[0];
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

    /** A cart's hole, one of eight, turned some way: down into the floor, and as far up into anything standing over it. */
    void dig(ServerLevel level, Vec3 at) {
        RandomSource random = level.getRandom();
        String hole = CARTED[random.nextInt(CARTED.length)];
        int turn = random.nextInt(4);
        BlockPos middle = BlockPos.containing(at);
        for (int i = 0; i < hole.length(); i++) {
            int down = hole.charAt(i) - '0', x = i % 11 - 5, z = i / 11 - 5;
            if (down == 0) {
                continue;
            }
            for (int t = 0; t < turn; t++) {
                int was = x;
                x = -z;
                z = was;
            }
            for (int dy = -down; dy < down; dy++) {
                BlockPos pos = middle.offset(x, dy, z);
                if (pos.getY() > floor() - DEEPEST && Council.inside(pos.getX(), pos.getZ(), 2) && !kept(pos.getX(), pos.getZ())
                        && !level.getBlockState(pos).isAir() && !level.getBlockState(pos).hasBlockEntity()) {
                    this.breaks(level, pos);
                }
            }
        }
    }

    /** How often each place has been struck. */
    private final int[] times = new int[STRIKES.length];
    /** What they've dug from each column between them, before {@link #soft}. */
    private final int[] sum = new int[SIDE * SIDE];
    static final int SIDE = AREA * 2 + 1;

    int times(int n) {
        return this.times[n];
    }

    /** Where nothing digs: the ground scenes stand on, before the gate and under the palace. */
    private static boolean kept(double x, double z) {
        return Math.hypot(x - Council.FINALE.x, z - Council.FINALE.z) < 22 || Math.hypot(x - Council.PARLEY.x, z - Council.PARLEY.z) < 14;
    }

    /** How often each place has been struck, a letter each. */
    String struck() {
        StringBuilder out = new StringBuilder();
        for (int many : this.times) {
            out.append((char) ('0' + many));
        }
        return out.toString();
    }

    /** One of the four holes, turned one of eight ways: no two strikes on a place leave the same. */
    private static int hole(int key, int dx, int dz) {
        if ((key >> 4 & 1) != 0) {
            int was = dx;
            dx = dz;
            dz = was;
        }
        for (int t = key >> 2 & 3; t > 0; t--) {
            int was = dx;
            dx = -dz;
            dz = was;
        }
        if (hole.length == 0) {
            byte[] packed = Base64.getDecoder().decode(HOLE), out = new byte[(ACROSS * ACROSS * 3 * KINDS + 7) / 8];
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
        int at = (key & 3) * 3 * ACROSS * ACROSS + (dz + REACH) * ACROSS + dx + REACH, depth = 0;
        for (int bit = 0; bit < 3; bit++, at += ACROSS * ACROSS) {
            depth |= (hole[at >> 3] >> 7 - (at & 7) & 1) << bit;
        }
        return depth;
    }

    /** Hole upon hole digs deeper, each a little less than the last; and never under where it all ends. */
    private static int soft(int sum, int dx, int dz) {
        return kept(Council.MIDDLE.x + dx + 0.5, Council.MIDDLE.z + dz + 0.5) || !Council.inside(Mth.floor(Council.MIDDLE.x) + dx, Mth.floor(Council.MIDDLE.z) + dz, 1) ? 0 : sum <= 5 ? sum : Math.min(13, 5 + (sum - 5) * 2 / 5);
    }

    /** Adds the nth place's hole, its {@code time}th there, as far as between two distances from its middle. */
    private static void lay(int[] sum, int n, int time, double from, double to) {
        int key = n * 7 + time * 13, cx = Mth.floor(STRIKES[n].x) + AREA, cz = Mth.floor(STRIKES[n].z) + AREA, most = Math.min(REACH, Mth.ceil(to));
        for (int dz = Math.max(-most, -cz); dz <= most && cz + dz < SIDE; dz++) {
            for (int dx = Math.max(-most, -cx); dx <= most && cx + dx < SIDE; dx++) {
                double r = dx * dx + dz * dz;
                if (r >= from * from && r < to * to) {
                    sum[(cz + dz) * SIDE + cx + dx] += hole(key, dx, dz);
                }
            }
        }
    }

    /** The nth place struck, the part of the hole between two distances from its middle; {@code from} 0 is where one begins. */
    void strike(ServerLevel level, int n, double from, double to) {
        if (from <= 0) {
            this.times[n]++;
            lay(this.sum, n, this.times[n] - 1, 0, REACH + 1);
        }
        // A section of the world at a time, the nearest first: each is only built again once.
        BlockPos middle = BlockPos.containing(Council.MIDDLE);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int cx = middle.getX() + Mth.floor(STRIKES[n].x), cz = middle.getZ() + Mth.floor(STRIKES[n].z);
        for (int sz = cz - REACH >> 4; sz <= cz + REACH >> 4; sz++) {
            for (int sx = cx - REACH >> 4; sx <= cx + REACH >> 4; sx++) {
                double r = Math.hypot(sx * 16 + 8 - cx, sz * 16 + 8 - cz);
                if (r < from || r >= to) {
                    continue;
                }
                for (int z = Math.max(sz << 4, cz - REACH); z <= Math.min((sz << 4) + 15, cz + REACH); z++) {
                    for (int x = Math.max(sx << 4, cx - REACH); x <= Math.min((sx << 4) + 15, cx + REACH); x++) {
                        int dx = x - middle.getX(), dz = z - middle.getZ();
                        if (Math.abs(dx) > AREA || Math.abs(dz) > AREA) {
                            continue;
                        }
                        int down = soft(this.sum[(dz + AREA) * SIDE + dx + AREA], dx, dz);
                        if (down == 0 || !level.getBlockState(pos.set(x, middle.getY(), z)).getCollisionShape(level, pos).isEmpty()) {
                            continue; // nothing, or something that stands there: its foot's left under it
                        }
                        for (; down > 0; down--) {
                            pos.set(x, middle.getY() - down, z);
                            if (!level.getBlockState(pos).isAir()) {
                                this.breaks(level, pos);
                            }
                        }
                    }
                }
            }
        }
    }

    /** The scene's three, whole (those that aren't yet). */
    void strikes(ServerLevel level) {
        for (int n = 0; n < SCENE; n++) {
            if (this.times[n] == 0) {
                this.strike(level, n, 0, 999);
            }
        }
    }

    /** After a reload: a yard that's been through it. */
    void wrecked(ServerLevel level) {
        for (int n = SCENE; n < STRIKES.length; n += 2) {
            this.strike(level, n, 0, 999);
        }
    }

    /** How deep every column is, {@link #SIDE} by {@link #SIDE} round the middle; {@code out}: how far the last on each place has got. */
    static int[] field(String times, double[] out) {
        int[] sum = new int[SIDE * SIDE];
        for (int n = 0; n < STRIKES.length; n++) {
            int many = n < times.length() ? times.charAt(n) - '0' : 0;
            for (int t = 0; t < many; t++) {
                lay(sum, n, t, 0, t == many - 1 ? out[n] : REACH + 1);
            }
        }
        for (int i = 0; i < sum.length; i++) {
            sum[i] = soft(sum[i], i % SIDE - AREA, i / SIDE - AREA);
        }
        return sum;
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
        java.util.Arrays.fill(this.times, 0);
        java.util.Arrays.fill(this.sum, 0);
        if (!this.marked && Files.exists(mark(level))) {
            // Broken before the page was reloaded: which blocks isn't known any more, so every one's looked at.
            BlockPos middle = BlockPos.containing(Council.MIDDLE);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -AREA; dx <= AREA; dx++) {
                for (int dz = -AREA; dz <= AREA; dz++) {
                    for (int dy = -14; dy <= 1; dy++) {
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
        if (level.getBlockState(pos) == was || level.getBlockState(pos).is(Blocks.BARRIER) || was.hasBlockEntity()) {
            return 0;
        }
        level.setBlock(pos, was, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        return 1;
    }
}
