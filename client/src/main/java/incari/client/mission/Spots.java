package incari.client.mission;

import java.util.Set;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

/**
 * The only places in the campaign where the player may break or place a block: the mission marks them,
 * the client outlines them, and the game's own adventure-mode checks ask here (patches). Each side of
 * the game keeps its own copy: the server from the mission, the client from what the server says.
 */
public final class Spots {

    private static volatile Set<BlockPos> dig = Set.of();
    private static volatile Set<BlockPos> place = Set.of();

    private static volatile @Nullable BlockPos light;

    private Spots() {}

    /** The TNT waiting to be lit (server side only). */
    static void toLight(@Nullable BlockPos pos) {
        light = pos;
    }

    public static boolean mayLight(BlockPos pos) {
        BlockPos waiting = light;
        return waiting != null && waiting.equals(pos);
    }

    static void set(Set<BlockPos> toDig, Set<BlockPos> toPlace) {
        dig = Set.copyOf(toDig);
        place = Set.copyOf(toPlace);
    }

    public static boolean mayBreak(BlockPos pos) {
        return dig.contains(pos);
    }

    /** Whether something may be put in this cell. */
    public static boolean mayPlace(BlockPos pos) {
        return place.contains(pos);
    }
}
