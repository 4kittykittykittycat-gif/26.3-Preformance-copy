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

    /**
     * How far the campaign is, from its own file: the mission the menu's button opens, whether that one's under
     * way, whether nothing's been played yet, and whether the chapter's finished.
     */
    static String progress(Minecraft minecraft) {
        int mission = 1;
        boolean begun = false, fresh = true, done = false;
        java.nio.file.Path file = minecraft.getLevelSource().getBaseDir().resolve(FOLDER).resolve("unstable-mission.json");
        try {
            if (java.nio.file.Files.isRegularFile(file)) {
                com.google.gson.JsonObject saved = com.google.gson.JsonParser.parseString(
                        java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                String stage = saved.has("stage") ? saved.get("stage").getAsString() : "BRIEF";
                switch (stage) {
                    case "BRIEF" -> {}
                    case "PASSED", "M2_BRIEF", "M2_CITY" -> mission = 2;
                    case "M2_DONE", "M3_BRIEF", "M3_PLAY" -> mission = 3;
                    case "M3_PASSED", "M4_BRIEF", "M4_PLAY", "M4_DONE" -> mission = 4;
                    default -> begun = true;
                }
                begun |= stage.equals("M2_CITY") || stage.equals("M3_PLAY") || stage.equals("M4_PLAY");
                fresh = stage.equals("BRIEF");
                if (stage.equals("M2_DONE") && saved.has("trades") && Integer.bitCount(saved.get("trades").getAsInt()) < 9) {
                    mission = 2; // saved when there were fewer shops
                    begun = true;
                }
                done = stage.equals("M4_DONE") || saved.has("finished") && saved.get("finished").getAsBoolean();
            }
        } catch (java.io.IOException | RuntimeException e) {
            LOGGER.warn("[Unstable] The campaign's file couldn't be read for the menu", e);
        }
        com.google.gson.JsonObject out = new com.google.gson.JsonObject();
        out.addProperty("mission", mission);
        out.addProperty("begun", begun);
        out.addProperty("fresh", fresh);
        out.addProperty("done", done);
        return out.toString();
    }

    /** Reset Save, asked three times by the page: the campaign's world and everything in it gone, as on the first day. */
    static void reset(Minecraft minecraft) {
        try {
            if (minecraft.getLevelSource().levelExists(FOLDER)) {
                try (net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess access =
                        minecraft.getLevelSource().createAccess(FOLDER)) {
                    access.deleteLevel();
                }
            }
            java.nio.file.Files.deleteIfExists(incari.client.mission.CampaignInventoryScreen.loadoutFile());
            LOGGER.info("[Unstable] Save reset: {}", minecraft.getLevelSource().levelExists(FOLDER) ? "the world is still there" : "nothing left");
        } catch (java.io.IOException e) {
            LOGGER.error("[Unstable] The save couldn't be reset", e);
        }
        MenuBridge menu = Unstable.bridge();
        if (menu != null) {
            menu.campaign(progress(minecraft));
        }
    }

    /** Opens the mission world (Mission 01, The Prison Book), or makes it from the mission map: adventure, no commands. */
    public static void start(Minecraft minecraft) {
        boolean exists = minecraft.getLevelSource().levelExists(FOLDER);
        java.nio.file.Path folder = minecraft.getLevelSource().getBaseDir().resolve(FOLDER);
        if (exists && !java.nio.file.Files.exists(folder.resolve("level.dat")) && !java.nio.file.Files.exists(folder.resolve("level.dat_old"))) {
            // The page was closed while the world was still being made: nothing in it to lose, and it would never open.
            LOGGER.warn("The story world was never finished; making it again");
            reset(minecraft);
            exists = false;
        }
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
