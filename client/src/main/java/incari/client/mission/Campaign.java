package incari.client.mission;

/**
 * The story's fixed places. The prison is the next mission's destination, on a map of its own
 * that isn't built yet: its entrance is reserved here, once, so the red book, the journal and the
 * rescue mission all read the same place and nothing new is drawn on a reload.
 */
public final class Campaign {

    /** A place on one of the campaign's maps. */
    public record Site(String map, int x, int y, int z) {}

    /** The prison's entrance, on the second mission's map (reserved; that map isn't built yet). */
    public static final Site PRISON = new Site("unstable-mission-02", -184, 71, 312);

    /**
     * This mission's map, the Law outpost: the gate-fight revision, in a folder of its own so it's
     * made fresh (the earlier one stays where it was, untouched).
     */
    public static final String OUTPOST_MAP = "unstable-mission-01-r2";

    private Campaign() {}
}
