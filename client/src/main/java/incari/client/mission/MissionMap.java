package incari.client.mission;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/**
 * The Law outpost map ({@link MissionMapData}), decoded once, by world position. The map spans
 * x and z -250..249 and world y 50..121; outside it there's nothing (air). Its paths are world y 64.
 */
public final class MissionMap {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final int HALF = 250;
    public static final int SIZE = 500;
    /** World y of the map's lowest layer (local -14; the path surface, local 0, is world 64). */
    public static final int MIN_Y = 50;
    public static final int HEIGHT = 72;

    private static volatile @Nullable MissionMap instance;

    private final byte[] blocks;
    private final BlockState[] palette;

    private MissionMap(byte[] blocks, BlockState[] palette) {
        this.blocks = blocks;
        this.palette = palette;
    }

    public static MissionMap get() {
        MissionMap map = instance;
        if (map == null) {
            synchronized (MissionMap.class) {
                map = instance;
                if (map == null) {
                    map = decode();
                    instance = map;
                }
            }
        }
        return map;
    }

    private static MissionMap decode() {
        StringBuilder text = new StringBuilder();
        for (String part : MissionMapData.DATA) {
            text.append(part);
        }
        byte[] blocks;
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(text.toString())))) {
            blocks = in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("The mission map is damaged", e);
        }
        if (blocks.length != SIZE * SIZE * HEIGHT) {
            throw new IllegalStateException("The mission map has " + blocks.length + " blocks");
        }
        BlockState[] palette = new BlockState[MissionMapData.PALETTE.length];
        for (int i = 0; i < palette.length; i++) {
            try {
                palette[i] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, MissionMapData.PALETTE[i], false).blockState();
            } catch (CommandSyntaxException | RuntimeException e) {
                // A block this version doesn't know (a rename): stone in its place, never a crash.
                LOGGER.error("[Unstable] The mission map names an unknown block, using stone: {} ({})", MissionMapData.PALETTE[i], e.getMessage());
                palette[i] = Blocks.STONE.defaultBlockState();
            }
        }
        return new MissionMap(blocks, palette);
    }

    /** The map's block at a world position; air outside it. */
    public BlockState at(int x, int y, int z) {
        if (x < -HALF || x >= HALF || z < -HALF || z >= HALF || y < MIN_Y || y >= MIN_Y + HEIGHT) {
            return Blocks.AIR.defaultBlockState();
        }
        return this.palette[this.blocks[(x + HALF) + SIZE * ((z + HALF) + SIZE * (y - MIN_Y))] & 0xFF];
    }

    /** The world y above the column's highest block that isn't air. */
    public int top(int x, int z) {
        for (int y = MIN_Y + HEIGHT - 1; y >= MIN_Y; y--) {
            if (!this.at(x, y, z).isAir()) {
                return y + 1;
            }
        }
        return MIN_Y;
    }
}
