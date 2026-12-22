package incari.client.mission;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/**
 * The mission world's terrain: the Law outpost map ({@link MissionMap}), far off Capital City with
 * its plains ({@link CityMap}), and nothing around them. No
 * decoration, carvers, structures or mobs: the map is the world. Registered as
 * {@code minecraft:unstable_mission} ({@code ChunkGenerators}), so the world reopens with it.
 */
public final class MissionGenerator extends ChunkGenerator {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final MapCodec<MissionGenerator> CODEC = RecordCodecBuilder.mapCodec(
            i -> i.group(BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource))
                    .apply(i, i.stable(MissionGenerator::new)));

    public MissionGenerator(BiomeSource biomes) {
        super(biomes);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(
            ChunkAccess chunk,
            Blender blender,
            RandomState randomState,
            StructureManager structureManager,
            BiomeManager biomeManager,
            @Nullable WorldGenRegion carverBiomeRegion,
            Set<Holder<Biome>> possibleBiomes) {
        try {
            this.fill(chunk);
        } catch (RuntimeException | Error e) {
            // The cause in words (a browser build's stack has no names), then the game's own report.
            StringBuilder why = new StringBuilder();
            for (Throwable t = e; t != null; t = t.getCause()) {
                why.append(" <- ").append(t.getClass().getName()).append(": ").append(t.getMessage());
            }
            LOGGER.error("[Unstable] The mission map failed in chunk {}{}", chunk.getPos(), why);
            throw e;
        }
        return CompletableFuture.completedFuture(chunk);
    }

    private void fill(ChunkAccess chunk) {
        MissionMap map = MissionMap.get();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        if (CityMap.covers(baseX, baseZ)) {
            CityMap city = CityMap.get();
            if (city != null) {
                city.fill(chunk);
            }
            return;
        }
        if (baseX + 15 < -MissionMap.HALF || baseX >= MissionMap.HALF || baseZ + 15 < -MissionMap.HALF || baseZ >= MissionMap.HALF) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        for (int y = MissionMap.MIN_Y; y < MissionMap.MIN_Y + MissionMap.HEIGHT; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = map.at(baseX + x, y, baseZ + z);
                    if (!state.isAir()) {
                        chunk.setBlockState(pos.set(x, y, z), state);
                        oceanFloor.update(x, y, z, state);
                        worldSurface.update(x, y, z, state);
                    }
                }
            }
        }
    }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager) {}

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {}

    @Override
    public int getGenDepth() {
        return 384;
    }

    @Override
    public int getSeaLevel() {
        return -63;
    }

    @Override
    public int getMinY() {
        return -64;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return 65;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor, RandomState randomState) {
        if (CityMap.covers(x & ~15, z & ~15)) {
            CityMap city = CityMap.get();
            return city == null ? 41 : city.top(x, z);
        }
        return MissionMap.get().top(x, z);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        MissionMap map = MissionMap.get();
        BlockState[] column = new BlockState[heightAccessor.getHeight()];
        for (int i = 0; i < column.length; i++) {
            int y = heightAccessor.getMinY() + i;
            column[i] = y >= MissionMap.MIN_Y && y < MissionMap.MIN_Y + MissionMap.HEIGHT ? map.at(x, y, z) : Blocks.AIR.defaultBlockState();
        }
        return new NoiseColumn(heightAccessor.getMinY(), column);
    }

    @Override
    public void addDebugScreenInfo(List<String> result, RandomState randomState, BlockPos feetPos,
            net.minecraft.world.level.levelgen.densityfunction.SamplerContext samplerContext) {
        result.add("Unstable mission map");
    }
}
