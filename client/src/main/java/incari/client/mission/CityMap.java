package incari.client.mission;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Capital City and its plains (Merchant-Plains.litematic, built by cosmic_gamerYT; its market street
 * by tools/city/shops.py), streamed: {@code tools/city/pack.py} cut it into 64 x 64 tiles, and a chunk
 * is written from its tile when the server first needs it. The packed files are mounted at
 * {@link #ROOT} in the server's worker; without them this part of the world is empty. The map's own
 * corner is at world x and z {@link #ORIGIN}, the city's at {@link #CITY}; y is the map's.
 */
public final class CityMap {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Where the page's {@code unstable/mission/city.zip} is mounted. */
    public static final String ROOT = "/incari-city";
    /** World x and z of the map's corner, a multiple of 64. */
    static final int ORIGIN = 3200;
    /** World x and z of the city's own corner (tools/city's coordinates). */
    static final int CITY = ORIGIN + 800;
    static final int WIDTH = 2611;
    static final int DEPTH = 2724;
    /** The lowest layer (bedrock). */
    static final int BASE = 28;
    private static final int TILE = 64;
    private static final int KEPT = 6;

    private static volatile @Nullable CityMap instance;
    private static boolean missing;

    private final BlockState[] palette;
    /** Tiles inflated lately: a tile makes sixteen chunks, usually asked for together. */
    private final Map<Integer, byte[]> tiles = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, byte[]> eldest) {
            return this.size() > KEPT;
        }
    };
    /** The banners' patterns and the signs' words, by chunk. */
    private final Map<Long, Map<BlockPos, String>> data = new HashMap<>();
    /** Points people walk between: world x, world z, and each one's neighbours. */
    final int[] streetX;
    final int[] streetZ;
    final int[][] links;

    private CityMap() throws IOException {
        String[] names = Files.readString(Path.of(ROOT, "palette.txt"), StandardCharsets.UTF_8).split("\n", -1);
        this.palette = new BlockState[names.length];
        for (int i = 0; i < names.length; i++) {
            try {
                this.palette[i] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, "minecraft:" + names[i], false).blockState();
            } catch (CommandSyntaxException | RuntimeException e) {
                LOGGER.error("[Unstable] The city names an unknown block, using stone: {} ({})", names[i], e.getMessage());
                this.palette[i] = Blocks.STONE.defaultBlockState();
            }
        }
        for (String line : Files.readString(Path.of(ROOT, "be.txt"), StandardCharsets.UTF_8).split("\n", -1)) {
            String[] part = line.split(" ", 4);
            if (part.length == 4) {
                BlockPos pos = new BlockPos(ORIGIN + Integer.parseInt(part[0]), Integer.parseInt(part[1]), ORIGIN + Integer.parseInt(part[2]));
                this.data.computeIfAbsent(net.minecraft.world.level.ChunkPos.pack(pos), k -> new HashMap<>()).put(pos, part[3]);
            }
        }
        byte[] in = Files.readAllBytes(Path.of(ROOT, "streets.bin"));
        int count = u16(in, 0);
        this.streetX = new int[count];
        this.streetZ = new int[count];
        this.links = new int[count][];
        int at = 2;
        for (int i = 0; i < count; i++) {
            this.streetX[i] = CITY + u16(in, at);
            this.streetZ[i] = CITY + u16(in, at + 2);
            this.links[i] = new int[in[at + 4]];
            at += 5;
            for (int j = 0; j < this.links[i].length; j++, at += 2) {
                this.links[i][j] = u16(in, at);
            }
        }
        LOGGER.info("[Unstable] Capital City: {} kinds of block, {} street points", names.length, count);
    }

    private static int u16(byte[] in, int at) {
        return (in[at] & 0xFF) << 8 | in[at + 1] & 0xFF;
    }

    /** The map, or null where its files aren't mounted. */
    static @Nullable CityMap get() {
        CityMap map = instance;
        if (map == null && !missing) {
            synchronized (CityMap.class) {
                map = instance;
                if (map == null && !missing) {
                    try {
                        map = new CityMap();
                        instance = map;
                    } catch (IOException | RuntimeException e) {
                        missing = true;
                        LOGGER.error("[Unstable] Capital City's files can't be read", e);
                    }
                }
            }
        }
        return map;
    }

    static boolean covers(int chunkMinX, int chunkMinZ) {
        return chunkMinX + 15 >= ORIGIN && chunkMinX < ORIGIN + WIDTH && chunkMinZ + 15 >= ORIGIN && chunkMinZ < ORIGIN + DEPTH;
    }

    private synchronized byte @Nullable [] tile(int tx, int tz) {
        int key = tx * 1000 + tz;
        byte[] tile = this.tiles.get(key);
        if (tile == null) {
            try {
                tile = Files.readAllBytes(Path.of(ROOT, "t", tx + "_" + tz));
            } catch (IOException e) {
                LOGGER.error("[Unstable] The city's tile {} {} can't be read", tx, tz, e);
                return null;
            }
            this.tiles.put(key, tile);
        }
        return tile;
    }

    /** Writes a chunk's blocks; its lights and heights follow as for any chunk being made. */
    void fill(ChunkAccess chunk) {
        int baseX = chunk.getPos().getMinBlockX(), baseZ = chunk.getPos().getMinBlockZ();
        int localX = baseX - ORIGIN, localZ = baseZ - ORIGIN;
        byte[] tile = this.tile(localX / TILE, localZ / TILE);
        if (tile == null) {
            return;
        }
        int height = u16(tile, 0);
        int area = TILE * TILE;
        int high = 2 + height * area;
        int inX = localX % TILE, inZ = localZ % TILE;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        for (int layer = 0; layer < height; layer++) {
            int y = BASE + layer;
            for (int z = 0; z < 16; z++) {
                int row = 2 + layer * area + (inZ + z) * TILE + inX;
                for (int x = 0; x < 16; x++) {
                    int id = (tile[row + x] & 0xFF) | (tile[high - 2 + row + x] & 0xFF) << 8;
                    if (id == 0) {
                        continue;
                    }
                    BlockState state = this.palette[id];
                    chunk.setBlockState(pos.set(baseX + x, y, baseZ + z), state);
                    oceanFloor.update(x, y, z, state);
                    worldSurface.update(x, y, z, state);
                    if (drawsItself(state)) {
                        // As worldgen marks one: made with the chunk, so the client is told of it.
                        CompoundTag tag = new CompoundTag();
                        tag.putInt("x", pos.getX());
                        tag.putInt("y", y);
                        tag.putInt("z", pos.getZ());
                        tag.putString("id", "DUMMY");
                        chunk.setBlockEntityNbt(tag);
                    }
                }
            }
        }
        Map<BlockPos, String> extras = this.data.get(chunk.getPos().pack());
        if (extras != null) {
            extras.forEach((at, snbt) -> {
                try {
                    CompoundTag tag = TagParser.parseCompoundFully(snbt);
                    tag.putInt("x", at.getX());
                    tag.putInt("y", at.getY());
                    tag.putInt("z", at.getZ());
                    chunk.setBlockEntityNbt(tag);
                } catch (CommandSyntaxException e) {
                    LOGGER.warn("[Unstable] The city's block data at {} can't be read: {}", at, e.getMessage());
                }
            });
        }
    }

    /**
     * Blocks the game draws from their block entity. The rest (furnaces, hoppers, beehives, daylight
     * sensors: thousands here) go without one, so none of them ticks.
     */
    private static boolean drawsItself(BlockState state) {
        if (!state.hasBlockEntity()) {
            return false;
        }
        net.minecraft.world.level.block.Block block = state.getBlock();
        return block instanceof net.minecraft.world.level.block.ChestBlock
                || block instanceof net.minecraft.world.level.block.EnderChestBlock
                || block instanceof net.minecraft.world.level.block.AbstractBannerBlock
                || block instanceof net.minecraft.world.level.block.SignBlock
                || block instanceof net.minecraft.world.level.block.DecoratedPotBlock
                || block instanceof net.minecraft.world.level.block.AbstractSkullBlock
                || block instanceof net.minecraft.world.level.block.BedBlock
                || block instanceof net.minecraft.world.level.block.CampfireBlock;
    }

    /** World y above the column's highest block. */
    int top(int x, int z) {
        byte[] tile = this.tile((x - ORIGIN) / TILE, (z - ORIGIN) / TILE);
        if (tile == null) {
            return BASE;
        }
        int height = u16(tile, 0);
        int area = TILE * TILE;
        int column = 2 + ((z - ORIGIN) % TILE) * TILE + (x - ORIGIN) % TILE;
        for (int layer = height - 1; layer >= 0; layer--) {
            int at = column + layer * area;
            if (tile[at] != 0 || tile[at + height * area] != 0) {
                return BASE + layer + 1;
            }
        }
        return BASE;
    }
}
