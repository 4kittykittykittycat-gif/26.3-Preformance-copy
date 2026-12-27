package incari.client.unstable;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.sounds.SoundSource;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The Unstable SMP menu's side in the game. Once a tick ({@code IncariTicks}): the title screen
 * becomes {@link UnstableMenuScreen}, the page's menu shows while that screen does (and not under the
 * game's own loading overlay), and what the player picked there is done: Start Your Journey opens
 * the story world ({@link StoryWorld}), and Game Options shows the game's options ({@link MenuModel}). The menu's sound toggle
 * silences the game ({@link #soundGain}, from {@code SoundEngine}), and its skin goes on the player
 * ({@link LocalSkin}). Without a page menu ({@link MenuBridge#available}) none of this happens. Game
 * thread.
 */
public final class Unstable {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static @Nullable MenuBridge bridge;
    private static boolean muted;
    private static int skinVersion;
    private static boolean inWorld;
    private static boolean toldMissing;
    private static boolean shown;
    private static final MenuModel MODEL = new MenuModel();

    private Unstable() {}

    public static void install(MenuBridge menu) {
        bridge = menu;
    }

    /** The page's menu and HUD, if there is one. */
    public static @Nullable MenuBridge bridge() {
        return bridge;
    }

    /** How much smaller than it's shown the picture is drawn: 1 for not at all. */
    public static double picture() {
        MenuBridge page = bridge;
        double part = page == null ? 1 : page.picture();
        return part > 0.1 && part < 1 ? part : 1;
    }

    /** Whether the page's menu stands in for the title screen. */
    public static boolean active() {
        MenuBridge menu = bridge;
        return menu != null && menu.available();
    }

    /** Whether a key press on the menu binds a key ({@link MenuModel}): then it goes there. */
    static boolean keyPressed(com.mojang.blaze3d.platform.InputConstants.Key key) {
        if (!MODEL.capturing()) {
            return false;
        }
        MODEL.captured(key);
        return true;
    }

    /** The game's volume under the menu's sound toggle: 0 while it's off. */
    public static float soundGain() {
        return muted ? 0.0F : 1.0F;
    }

    /** What's being done while a world opens, for the page's loading screen. */
    public static void loading(String step) {
        MenuBridge menu = bridge;
        if (menu != null) {
            com.google.gson.JsonObject loading = new com.google.gson.JsonObject();
            loading.addProperty("load", step);
            menu.hud(loading.toString());
        }
    }

    public static void tick(Minecraft minecraft) {
        incari.client.mission.MissionClient.tick(minecraft);
        MenuBridge menu = bridge;
        if (menu == null || !menu.available()) {
            if (menu != null && !toldMissing) {
                toldMissing = true;
                LOGGER.warn("[Unstable] The page has no menu; keeping the title screen");
            }
            return;
        }
        Screen screen = minecraft.gui.screen();
        // The first start's accessibility screen would come before the title screen: the menu
        // comes first instead (the game's own options keep those settings).
        if (screen instanceof AccessibilityOnboardingScreen) {
            minecraft.options.onboardingAccessibilityFinished();
            screen = new TitleScreen();
        }
        if (screen instanceof TitleScreen) {
            screen = new UnstableMenuScreen();
            minecraft.gui.setScreen(screen);
        }
        boolean atMenu = screen instanceof UnstableMenuScreen && minecraft.gui.overlay() == null;
        menu.setVisible(atMenu);
        if (atMenu != shown) {
            shown = atMenu;
            // Coming back (from a world, the game's own screens or a reload): the pages may have changed.
            MODEL.invalidate();
            if (atMenu && minecraft.level == null) {
                menu.campaign(StoryWorld.progress(minecraft));
            }
        }
        if (atMenu) {
            MODEL.tick(minecraft, menu);
        } else if (minecraft.level == null && screen != null) {
            // Loading a world: the page's loading screen shows the game's own stage.
            com.google.gson.JsonObject loading = new com.google.gson.JsonObject();
            loading.addProperty("load", screen.getTitle().getString());
            menu.hud(loading.toString());
        }
        boolean playing = minecraft.level != null && minecraft.player != null;
        if (playing != inWorld) {
            inWorld = playing;
            // The browser checks (app-web ci-steps.txt) wait for these.
            LOGGER.info(playing ? "[Unstable] In a world" : "[Unstable] Left the world");
        }

        boolean mute = menu.muted();
        if (mute != muted) {
            muted = mute;
            minecraft.getSoundManager().refreshCategoryVolume(SoundSource.MASTER);
        }
        if (atMenu) {
            PlayerName.set(menu.playerName());
        }
        int version = menu.skinVersion();
        if (version != skinVersion) {
            skinVersion = version;
            LocalSkin.update(menu.skinData(), menu.skinSlim());
        }

        String backdrop = menu.takeBackdrop();
        if (!backdrop.isEmpty()) {
            Backdrop.update(backdrop);
        }

        if (screen instanceof incari.client.mission.CampaignInventoryScreen inventory) {
            // The browser check's inventory moves (the page's developer hook).
            String dev = menu.takeDev();
            if (dev.startsWith("inv ")) {
                inventory.dev(dev);
            }
        }
        String action = menu.takeAction();
        if (action.isEmpty()) {
            return;
        }
        boolean paused = screen instanceof incari.client.mission.PauseMenuScreen;
        if (!atMenu) {
            // In a world, the page's mission card: back to the main menu (saved already, never mid-frame).
            switch (action) {
                case "settings" -> {
                    if (paused) {
                        minecraft.gui.setScreen(new UnstableMenuScreen(true));
                    }
                }
                case "unpause" -> {
                    if (paused) {
                        minecraft.gui.setScreen(null);
                    }
                }
                case "card" -> {
                    if (paused) {
                        incari.client.mission.MissionClient.openCard();
                    }
                }
                case "mods" -> {
                    if (paused) {
                        incari.client.mods.Mods.open(minecraft, screen);
                    }
                }
                case "inventory" -> {
                    // In a world, the game's own inventory: every move is live and saved by the world.
                    net.minecraft.client.player.LocalPlayer player = minecraft.player;
                    if (player != null) {
                        minecraft.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(player));
                        LOGGER.info("[Unstable] Inventory opened in play");
                    }
                }
                default -> incari.client.mission.MissionClient.cardAction(action);
            }
            return;
        }
        switch (action) {
            case "paused" -> {
                if (minecraft.level != null) {
                    minecraft.gui.setScreen(new incari.client.mission.PauseMenuScreen());
                }
            }
            case "start" -> {
                // From a passed mission, the button says the next one's name: straight into it.
                incari.client.mission.MissionClient.goOn();
                StoryWorld.start(minecraft);
            }
            case "mods" -> incari.client.mods.Mods.open(minecraft, screen == null ? new UnstableMenuScreen() : screen);
            case "inventory" -> {
                incari.client.mission.CampaignInventoryScreen inventory =
                        new incari.client.mission.CampaignInventoryScreen(
                                screen == null ? new UnstableMenuScreen() : screen, StoryWorld.FOLDER, menu.canSave());
                minecraft.gui.setScreen(inventory);
                LOGGER.info("[Unstable] Inventory opened: {}", inventory.describe());
            }
            default -> LOGGER.warn("The menu asked for '{}', which the game doesn't know", action);
        }
    }
}
