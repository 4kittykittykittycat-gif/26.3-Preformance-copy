package incari.client.unstable;

/**
 * The page's Unstable SMP menu, as the game sees it: shown over the game while {@link UnstableMenuScreen}
 * is, and polled once a tick for what the player picked. The browser build gives one (app-web
 * {@code WebMenuBridge}); elsewhere there is none, and the vanilla title screen stays. Game thread.
 */
public interface MenuBridge {

    /** Whether the page has the menu; without it the game keeps its own title screen. */
    boolean available();

    /** Shows the menu over the game, or hides it and lets its resources go. */
    void setVisible(boolean visible);

    /** What the player picked since the last call ({@code start}), or "". */
    String takeAction();

    /** The Game Options pages' events since the last call, as a JSON array ({@link MenuModel}), or "". */
    String takeEvents();

    /** Whether the page shows Game Options, and so wants its pages ({@link #putModel}). */
    boolean wantsModel();

    /** Gives the page the Game Options pages and their values, as JSON ({@link MenuModel}). */
    void putModel(String json);

    /** The menu's sound toggle: off silences the game too. */
    boolean muted();

    /** The name the player's chosen, or "" before they have. */
    default String playerName() {
        return "";
    }

    /** Changes each time the player uploads or removes a skin. */
    int skinVersion();

    /** The uploaded skin's PNG as base64 (64x64, or legacy 64x32), or "" for none. */
    String skinData();

    /** Whether the uploaded skin has slim (Alex) arms. */
    boolean skinSlim();

    /** The mission HUD the page draws over the game, as JSON (incari.client.mission.MissionClient); "{}" for none. */
    void hud(String json);

    /** The main menu's difficulty: 0 Easy, 1 Medium, 2 Hard; -1 when the page has none. */
    int difficulty();

    /** A developer command the page queued (the browser check's mission run), or "". Never from a menu. */
    String takeDev();

    /** The menu's picture as a PNG in Base64, once, when the page has it; "" otherwise. */
    default String takeBackdrop() {
        return "";
    }

    /** Whether this tab keeps what's written (false in a second tab, which only reads). */
    default boolean canSave() {
        return true;
    }

    /**
     * A file of the campaign's beside the page ({@code unstable/mission/<name>}), as base64: "" while it's still on
     * its way (ask again), "-" where there is none.
     */
    default String asset(String name) {
        return "-";
    }

    /** How much smaller than it's shown the picture is drawn, 1 for not at all (ease.ts). */
    default double picture() {
        return 1;
    }

    /** Minutes since midnight where the player is. */
    default int minutes() {
        return (int) (System.currentTimeMillis() / 60000 % 1440);
    }

    /** How far the campaign is ({@link StoryWorld#progress}), for the menu's own words. */
    default void campaign(String json) {}
}
