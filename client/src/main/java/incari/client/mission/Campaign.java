package incari.client.mission;

/**
 * The story's fixed places. The prison is the next mission's destination, on a map of its own
 * that isn't built yet: its entrance is reserved here, once, so the red book, the journal and the
 * rescue mission all read the same place and nothing new is drawn on a reload.
 */
public final class Campaign {

    /** A place on one of the campaign's maps. */
    public record Site(String map, int x, int y, int z) {}

    /** Mission 02 (The Market Run, in Capital City): nothing leads to it while this is false. */
    static final boolean MISSION_02_OPEN = true;

    /** The prison coordinates printed in the red book (START-HERE.txt), kept for a later mission. */
    public static final Site PRISON = new Site("prison", 64353, 74, -42942);

    /**
     * The campaign's world, on the Prison-Record outpost: a folder of its own, so it's made fresh and
     * no saved world is pasted over (the earlier outposts stay where they were, untouched).
     */
    public static final String OUTPOST_MAP = "unstable-campaign-r3";

    private Campaign() {}
}
