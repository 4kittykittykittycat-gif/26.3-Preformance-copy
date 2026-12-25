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
 * One of the campaign's great maps, streamed: Capital City (tools/city), the Law's prison and the
 * northern council (tools/maps). Each is packed into 64 x 64 tiles, and a chunk is written from its
 * tile when the server first needs it. The packed files are mounted at {@link #root} in the server's
 * worker; without them that part of the world is empty. They lie far apart in one world.
 */
final class Region {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int TILE = 64;
    private static final int KEPT = 6;

    /** Built by cosmic_gamerYT; its south wall and market street by tools/city. */
    static final Region CITY = new Region("/incari-city", 3200, 3200, 2611, 2724, 28);
    /** The Law's prison, with 500 blocks of land round it. */
    static final Region PRISON = new Region("/incari-prison", 8192, 8192, 1600, 1536, 14);
    /** The northern council, on its cliffs by the sea. */
    static final Region COUNCIL = new Region("/incari-council", 12288, 12288, 1024, 960, 52);
    static final Region[] ALL = {CITY, PRISON, COUNCIL};

    final String root;
    final int x;
    final int z;
    final int width;
    final int depth;
    /** World y of the packed tiles' layer 0. */
    final int base;

    private BlockState[] palette = new BlockState[0];
    private boolean read;
    private boolean missing;
    /** Tiles inflated lately: a tile makes sixteen chunks, usually asked for together. */
    private final Map<Integer, byte[]> tiles = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, byte[]> eldest) {
            return this.size() > KEPT;
        }
    };
    /** The banners' patterns and the signs' words, by chunk. */
    private final Map<Long, Map<BlockPos, String>> data = new HashMap<>();

    private Region(String root, int x, int z, int width, int depth, int base) {
        this.root = root;
        this.x = x;
        this.z = z;
        this.width = width;
        this.depth = depth;
        this.base = base;
    }

    static @Nullable Region at(int chunkMinX, int chunkMinZ) {
        for (Region region : ALL) {
            if (chunkMinX + 15 >= region.x && chunkMinX < region.x + region.width && chunkMinZ + 15 >= region.z && chunkMinZ < region.z + region.depth) {
                return region;
            }
        }
        return null;
    }

    static int u16(byte[] in, int at) {
        return (in[at] & 0xFF) << 8 | in[at + 1] & 0xFF;
    }

    private synchronized boolean ready() {
        if (this.read) {
            return true;
        }
        if (this.missing) {
            return false;
        }
        try {
            String[] names = Files.readString(Path.of(this.root, "palette.txt"), StandardCharsets.UTF_8).split("\n", -1);
            BlockState[] states = new BlockState[names.length];
            for (int i = 0; i < names.length; i++) {
                try {
                    states[i] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, "minecraft:" + names[i], false).blockState();
                } catch (CommandSyntaxException | RuntimeException e) {
                    LOGGER.error("[Unstable] {} names an unknown block, using stone: {} ({})", this.root, names[i], e.getMessage());
                    states[i] = Blocks.STONE.defaultBlockState();
                }
            }
            for (String line : Files.readString(Path.of(this.root, "be.txt"), StandardCharsets.UTF_8).split("\n", -1)) {
                String[] part = line.split(" ", 4);
                if (part.length == 4) {
                    // City entries carry the world's y, the newer maps' the map's own, above their base's layer.
                    int y = Integer.parseInt(part[1]) + (this == COUNCIL ? 64 : 0);
                    BlockPos pos = new BlockPos(this.x + Integer.parseInt(part[0]), y, this.z + Integer.parseInt(part[2]));
                    this.data.computeIfAbsent(net.minecraft.world.level.ChunkPos.pack(pos), k -> new HashMap<>()).put(pos, part[3]);
                }
            }
            this.palette = states;
            this.read = true;
            LOGGER.info("[Unstable] {}: {} kinds of block", this.root, names.length);
            return true;
        } catch (IOException | RuntimeException e) {
            this.missing = true;
            LOGGER.error("[Unstable] {} can't be read", this.root, e);
            return false;
        }
    }

    private synchronized byte @Nullable [] tile(int tx, int tz) {
        int key = tx * 1000 + tz;
        byte[] tile = this.tiles.get(key);
        if (tile == null) {
            try {
                tile = Files.readAllBytes(Path.of(this.root, "t", tx + "_" + tz));
            } catch (IOException e) {
                LOGGER.error("[Unstable] {}: tile {} {} can't be read", this.root, tx, tz, e);
                return null;
            }
            this.tiles.put(key, tile);
        }
        return tile;
    }

    /** Writes a chunk's blocks; its lights and heights follow as for any chunk being made. */
    void fill(ChunkAccess chunk) {
        if (!this.ready()) {
            return;
        }
        int baseX = chunk.getPos().getMinBlockX(), baseZ = chunk.getPos().getMinBlockZ();
        int localX = baseX - this.x, localZ = baseZ - this.z;
        byte[] tile = this.tile(localX / TILE, localZ / TILE);
        if (tile == null) {
            return;
        }
        int from = u16(tile, 0), height = u16(tile, 2);
        int area = TILE * TILE;
        int high = height * area;
        int inX = localX % TILE, inZ = localZ % TILE;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        for (int layer = 0; layer < height; layer++) {
            int y = this.base + from + layer;
            for (int dz = 0; dz < 16; dz++) {
                int row = 4 + layer * area + (inZ + dz) * TILE + inX;
                for (int dx = 0; dx < 16; dx++) {
                    int id = (tile[row + dx] & 0xFF) | (tile[high + row + dx] & 0xFF) << 8;
                    if (id == 0) {
                        continue;
                    }
                    BlockState state = this.palette[id];
                    chunk.setBlockState(pos.set(baseX + dx, y, baseZ + dz), state);
                    oceanFloor.update(dx, y, dz, state);
                    worldSurface.update(dx, y, dz, state);
                    if (CityMap.drawsItself(state)) {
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
                    if (chunk.getBlockState(at).hasBlockEntity()) { // not what was filled in for being out of sight
                        chunk.setBlockEntityNbt(tag);
                    }
                } catch (CommandSyntaxException e) {
                    LOGGER.warn("[Unstable] {}: the words at {} can't be read", this.root, at, e);
                }
            });
        }
    }

    /** The block the map has at a place in the world. */
    BlockState block(int worldX, int y, int worldZ) {
        int dx = worldX - this.x, dz = worldZ - this.z;
        byte[] tile = !this.ready() || dx < 0 || dz < 0 || dx >= this.width || dz >= this.depth ? null : this.tile(dx / TILE, dz / TILE);
        int layer = tile == null ? -1 : y - this.base - u16(tile, 0), height = tile == null ? 0 : u16(tile, 2);
        if (tile == null || layer < 0 || layer >= height) {
            return Blocks.AIR.defaultBlockState();
        }
        int at = 4 + layer * TILE * TILE + dz % TILE * TILE + dx % TILE;
        int id = tile[at] & 0xFF | (tile[at + height * TILE * TILE] & 0xFF) << 8;
        return id == 0 ? Blocks.AIR.defaultBlockState() : this.palette[id];
    }

    /** World y above the column's highest block. */
    int top(int worldX, int worldZ) {
        int dx = worldX - this.x, dz = worldZ - this.z;
        byte[] tile = dx < 0 || dz < 0 || dx >= this.width || dz >= this.depth ? null : this.tile(dx / TILE, dz / TILE);
        if (tile == null) {
            return this.base;
        }
        int from = u16(tile, 0), height = u16(tile, 2);
        int area = TILE * TILE;
        int column = 4 + dz % TILE * TILE + dx % TILE;
        for (int layer = height - 1; layer >= 0; layer--) {
            int at = column + layer * area;
            if (tile[at] != 0 || tile[at + height * area] != 0) {
                return this.base + from + layer + 1;
            }
        }
        return this.base;
    }
}
