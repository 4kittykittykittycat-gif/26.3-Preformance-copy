package incari.client.unstable;

import com.mojang.logging.LogUtils;
import incari.client.singleplayer.WorkerWorlds;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.Logger;

/**
 * Start Your Journey: the mission world (the Law outpost map), opened if it's there and made if not, with no world
 * list between. A campaign system plugs in through {@link #setCampaign}: it hears each start before
 * the world opens, and may take it over. Game thread.
 */
public final class StoryWorld {

    /** The story world's folder in the saves. */
    public static final String FOLDER = incari.client.mission.Campaign.OUTPOST_MAP;

    /** Its name, as the game shows it. */
    public static final String NAME = "The Prison Book";

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The normal dimensions, with the overworld made from the mission map (incari.client.mission.MissionGenerator). */
    private static net.minecraft.world.level.levelgen.WorldDimensions missionDimensions(net.minecraft.core.HolderLookup.Provider registries) {
        net.minecraft.world.level.levelgen.WorldDimensions normal = WorldPresets.createNormalWorldDimensions(registries);
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> plains = registries
                .lookupOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS);
        java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.dimension.LevelStem>, net.minecraft.world.level.dimension.LevelStem> dimensions =
                new java.util.LinkedHashMap<>(normal.dimensions());
        net.minecraft.world.level.dimension.LevelStem overworld = dimensions.get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD);
        if (overworld != null) {
            dimensions.put(net.minecraft.world.level.dimension.LevelStem.OVERWORLD, new net.minecraft.world.level.dimension.LevelStem(
                    overworld.type(), new incari.client.mission.MissionGenerator(new net.minecraft.world.level.biome.FixedBiomeSource(plains))));
        }
        return new net.minecraft.world.level.levelgen.WorldDimensions(dimensions);
    }

    /** The hook for a campaign system: told of each start; true takes it over (nothing opens). */
    @FunctionalInterface
    public interface Campaign {
        boolean start(Minecraft minecraft, boolean worldExists);
    }

    private static Campaign campaign = (minecraft, exists) -> false;

    private StoryWorld() {}

    public static void setCampaign(Campaign campaign) {
        StoryWorld.campaign = campaign;
    }

    /** Opens the mission world (Mission 01, The Prison Book), or makes it from the mission map: adventure, no commands. */
    public static void start(Minecraft minecraft) {
        boolean exists = minecraft.getLevelSource().levelExists(FOLDER);
        if (campaign.start(minecraft, exists)) {
            return;
        }
        // As the world list would: the server's worker starts while the page opens the world.
        WorkerWorlds.prepare();
        if (exists) {
            LOGGER.info("Opening the story world");
            minecraft.createWorldOpenFlows().openWorld(FOLDER, () -> minecraft.gui.setScreen(new UnstableMenuScreen()));
            return;
        }
        LOGGER.info("Creating the story world");
        LevelSettings settings = new LevelSettings(
                NAME,
                GameType.ADVENTURE,
                LevelSettings.DifficultySettings.DEFAULT,
                false,
                WorldDataConfiguration.DEFAULT);
        minecraft
                .createWorldOpenFlows()
                .createFreshLevel(
                        FOLDER,
                        settings,
                        new WorldOptions(WorldOptions.randomSeed(), false, false),
                        StoryWorld::missionDimensions,
                        new UnstableMenuScreen());
    }
}
