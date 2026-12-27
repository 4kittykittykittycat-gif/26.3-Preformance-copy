package incari.client.unstable;

/**
 * What the player calls themself, chosen on the menu: their name in every world opened from then on. Their
 * profile's ID stays the one the page starts the game with, so a new name is still the same player, with the
 * same save. Any thread.
 */
public final class PlayerName {

    private static volatile String name = "";

    private PlayerName() {}

    static void set(String chosen) {
        name = chosen;
    }

    /** Hook ({@code User.getName}): the chosen name, or the one the game was started with. */
    public static String or(String started) {
        String chosen = name;
        return chosen.isEmpty() ? started : chosen;
    }
}
