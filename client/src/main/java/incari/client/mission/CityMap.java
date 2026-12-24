package incari.client.mission;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/** Capital City's place in the world ({@link Region#CITY}) and the points its people walk between (tools/city/pack.py). */
public final class CityMap {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** World x and z of the map's corner, a multiple of 64. */
    static final int ORIGIN = 3200;
    /** World x and z of the city's own corner (tools/city's coordinates). */
    static final int CITY = ORIGIN + 800;
    static final int WIDTH = 2611;
    static final int DEPTH = 2724;

    private static volatile @Nullable CityMap instance;
    private static boolean missing;

    /** Points people walk between: world x, world z, and each one's neighbours. */
    final int[] streetX;
    final int[] streetZ;
    final int[][] links;

    private CityMap() throws IOException {
        byte[] in = Files.readAllBytes(Path.of(Region.CITY.root, "streets.bin"));
        int count = Region.u16(in, 0);
        this.streetX = new int[count];
        this.streetZ = new int[count];
        this.links = new int[count][];
        int at = 2;
        for (int i = 0; i < count; i++) {
            this.streetX[i] = CITY + Region.u16(in, at);
            this.streetZ[i] = CITY + Region.u16(in, at + 2);
            this.links[i] = new int[in[at + 4]];
            at += 5;
            for (int j = 0; j < this.links[i].length; j++, at += 2) {
                this.links[i][j] = Region.u16(in, at);
            }
        }
        LOGGER.info("[Unstable] Capital City: {} street points", count);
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

    /**
     * Blocks the game draws from their block entity. The rest (furnaces, hoppers, beehives, daylight
     * sensors: thousands here) go without one, so none of them ticks.
     */
    static boolean drawsItself(BlockState state) {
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
}
