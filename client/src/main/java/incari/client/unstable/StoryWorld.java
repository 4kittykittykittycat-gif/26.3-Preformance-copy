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
 * Start Your Journey: the one story world, opened if it's there and made if not, with no world
 * list between. A campaign system plugs in through {@link #setCampaign}: it hears each start before
 * the world opens, and may take it over. Game thread.
 */
public final class StoryWorld {

    /** The story world's folder in the saves. */
    public static final String FOLDER = "unstable-story";

    /** Its name, as the game shows it. */
    public static final String NAME = "Unstable SMP";

    private static final Logger LOGGER = LogUtils.getLogger();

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

    /** Opens the story world, or makes it: survival, normal difficulty, no commands, a new seed. */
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
                GameType.SURVIVAL,
                LevelSettings.DifficultySettings.DEFAULT,
                false,
                WorldDataConfiguration.DEFAULT);
        minecraft
                .createWorldOpenFlows()
                .createFreshLevel(
                        FOLDER,
                        settings,
                        new WorldOptions(WorldOptions.randomSeed(), true, false),
                        WorldPresets::createNormalWorldDimensions,
                        new UnstableMenuScreen());
    }
}
