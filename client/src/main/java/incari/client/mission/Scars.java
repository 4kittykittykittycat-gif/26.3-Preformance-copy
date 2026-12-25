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
    private static final int DEEPEST = 4;
    private static final int REACH = 40, ACROSS = REACH * 2 + 1, AREA = 120;
    /** Where strikes land, from the middle: the scene's three first. */
    static final Vec3[] STRIKES = {
        new Vec3(20, 0, 35), new Vec3(-40, 0, 0), new Vec3(20, 0, -35),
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
    /** Three bits a column, 81 by 81, how many blocks are gone from its top. */
    private static final String HOLE = "eNrdVV1MHFUUPndmYLaBMkNBuwRkBo3YqqGQaiBB2EUbQrRJ2ydJ1BR9IE2KKX2xkFBnaDQFi5ZEYxpTl0180aQxvBgxJe4QpJhoXGJNSoyRSYvFWJuuaSgL7M71nHtn1wdffVDvw51vzj33nO/8zQD8Y2v/X9D9m7C8tzYTwrJ00pMyLdvlC1Rak0lcDBV3th6VssHGmhPCUEOiXv/sWyE8NwOJnwUafh+MtED1CsB3cUKdZ0x7jdw0WK5Sf4+QfTwOZWM6IuuHDNT8uMcGMHzTPrB3C2U7Egz368cAlFawIfLcCAC7qiK9Pf2I8pMagNaOJALPf9TU8IC9Z0dK0MQ0wJsZ0zbdso8B+ofBhLjSjGaaQUm6ShajBJOVIiUXzERc2eWCgZ5yPdrTLlOWMEwAx4yXIO1nJ1mlpzyEifjc2xsdiD+2DjA/uuuSxq6tALSMeMj4+KoLD7wNY983N6ZdUFnkwYsQbUSDsWQEoGIQQB3wWcQFjqwnpqEaeiyMfsE8ABoYyOY1dKRBN4a3z4WFalupA4hA3AcFPqV6JfG8bxhR/H5gyh91GPL0LTCVJxJ48PjaJIDegTxq39WgsmoKX9VxO+I23KS0//4bYIyUf+Vgqa1fQj20AS/NBSQzN6FC/VAUVEsY8Iio6Mmvurt2m4S6k18ka0UTKC+2Lb8qEEv0d6myMQZKPmmRfdGrZA8nBYqMPtUeInCNYqeVh092bgL+g8sozozhFyKZL4yMejdoCmWbuZUwUj7ipATQeTC1Iq8vciMthsuIpdSbwpCV/wmODApZ7hvY4csbDPQhUlR5F1TlxKnjoQaZMRZ8KFnMYG31rSEov72Nd/RsxFSqA9RU0zTeJ7G4CkegPczJySgaq47hO/uaallPFn3yijMALRmcI9CwMTqyEZK1YblmyZWKZowLIjAH32QQlgt62hY8PdADgdTDQpfQLDDeQzcqUZAS8dyHHCyPbt9CTnrQh+hJRKyTZFU4AOC8gdtOivTOElm+glsg8kvKV3plPwG8MgYh63bpGAMzREpZJmTIYAg3z8Tz5hjFWYavQ+fxqO00bvWHUL3JwTyoCWSnbpwBGOfkKoaDY+aIsZFHbweFLABTveaLQkGTL/T0667OAmINdw/priVodt/4yJ8QdVSPzGYqZDfsWx1pld2Q5m2jEp06vX1BtpD1JV/ukz015dwI28pIZQv9tVJAoETh/7xYcbiYVxROF9FQAdivh78uVsmX4hJ94IiepRZyclIGR5174Q2LhzksMXi+TuZynm+Oy1bd3gjWhcGok+J8UQhjnOdvS2Rxvi6qUss5l81oLCIU86jnC0jdLqCGFCmK/yqnFZf2cNHl6AleULxDKKBjcSpm6AVCp4QTQuuCPhl8K2wgzn8RiGQyvg5EmwLtLliGs3SZslh3lRCFX3G54FgRFAKZGVpQYOjQFWsDia2JAdhyOH9mhqKbw/PMMil6mIegWSSsk/PLMrGtnG+ERXH49nL47dsIqkPZr+fD4qZyTli93pFY+OV8p8mYkeh5djas1DE2typRFF6WX1D8N8L+Yo+o3r+kbf8EPXLgzQ==";

    private final LongOpenHashSet broken = new LongOpenHashSet();
    private static byte[] hole = new byte[0];
    private int struck;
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
                if (pos.getY() > floor() - DEEPEST && Council.inside(pos.getX(), pos.getZ(), 2) && Math.hypot(pos.getX() - Council.FINALE.x, pos.getZ() - Council.FINALE.z) > 14
                        && !level.getBlockState(pos).isAir() && !level.getBlockState(pos).hasBlockEntity()) {
                    this.breaks(level, pos);
                }
            }
        }
    }

    /** Which have landed. */
    int struck() {
        return this.struck; // a bit for each
    }

    /** How deep a strike's hole is in a column, by its place from that strike's middle. */
    private static int depth(int dx, int dz) {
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

    /** The nth strike's hole, the part of it between two distances from its middle. */
    void strike(ServerLevel level, int n, double from, double to) {
        this.struck |= 1 << n;
        BlockPos middle = BlockPos.containing(Council.MIDDLE.add(STRIKES[n]));
        int most = Math.min(REACH, Mth.ceil(to));
        for (int dz = -most; dz <= most; dz++) {
            for (int dx = -most; dx <= most; dx++) {
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r < from || r >= to) {
                    continue;
                }
                for (int down = depth(dx, dz); down > 0; down--) {
                    BlockPos pos = middle.offset(dx, -down, dz);
                    if (!level.getBlockState(pos).isAir() && Council.inside(pos.getX(), pos.getZ(), 1)) {
                        this.breaks(level, pos);
                    }
                }
            }
        }
    }

    /** The scene's three, whole. */
    void strikes(ServerLevel level) {
        for (int n = 0; n < SCENE; n++) {
            this.strike(level, n, 0, REACH + 1);
        }
    }

    /** How deep the strikes' holes are in a column, by its place from the middle; {@code out}: how far each has got. */
    static int depth(double dx, double dz, double[] out) {
        int most = 0;
        for (int n = 0; n < STRIKES.length; n++) {
            double x = dx - STRIKES[n].x, z = dz - STRIKES[n].z;
            if (out[n] > 0 && x * x + z * z < out[n] * out[n]) {
                most = Math.max(most, depth(Mth.floor(x), Mth.floor(z)));
            }
        }
        return most;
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
        this.struck = 0;
        if (!this.marked && Files.exists(mark(level))) {
            // Broken before the page was reloaded: which blocks isn't known any more, so every one's looked at.
            BlockPos middle = BlockPos.containing(Council.MIDDLE);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -AREA; dx <= AREA; dx++) {
                for (int dz = -AREA; dz <= AREA; dz++) {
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
        if (level.getBlockState(pos) == was || level.getBlockState(pos).is(Blocks.BARRIER) || was.hasBlockEntity()) {
            return 0;
        }
        level.setBlock(pos, was, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        return 1;
    }
}
