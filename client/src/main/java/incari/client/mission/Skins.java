package incari.client.mission;

/** Who wears what: profile names carry a skin's number ({@link MissionSkins} draws it), and everyone has a name of their own. */
final class Skins {

    /** The sheet's own skins (tools/skins): the traders' first, then everyone else's. */
    static final int TRADERS = 9, PEOPLE = 212;

    private static final String[] FIRST = {
        "Milo", "June", "Otis", "Wren", "Theo", "Ivy", "Hugo", "Nell", "Remy", "Opal", "Felix", "Dara", "Silas", "Maeve", "Arlo", "Tess",
        "Jonas", "Cleo", "Rufus", "Lena", "Ezra", "Pia", "Gus", "Nora", "Ansel", "Faye", "Levi", "Zara", "Omar", "Beck", "Rosa", "Kit",
    };
    private static final String[] LAST = {
        "Bakes", "_mines", "Digs", "Builds", "77", "Farms", "_xo", "Plays", "42", "Rides", "_irl", "Jumps", "Naps", "09", "PvP", "Trades",
    };

    private Skins() {}

    /** The skin of the nth person out; past the sheet, the same with other clothes. */
    static String people(int n) {
        return "skin_" + n;
    }

    /** The same for the Law's guards of Mission 01, whom the client points at. */
    static String law(int n) {
        return "law_" + n;
    }

    static String trader(int n) {
        return "trader_" + n;
    }

    /** One of a kind for the first 512. */
    static String name(int n) {
        int i = Math.floorMod(n, 512);
        return FIRST[(i * 5 + 3) % FIRST.length] + LAST[(i * 7 + i / 32) % LAST.length];
    }
}
