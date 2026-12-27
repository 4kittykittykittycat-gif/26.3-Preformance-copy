package incari.client;

import incari.client.mods.Mods;
import incari.client.render.mesher.ChestBaking;
import incari.client.singleplayer.QuickWorlds;
import incari.client.unstable.Unstable;
import net.minecraft.client.Minecraft;

/**
 * What runs once a client tick, from one hook in {@code Minecraft.tick} (after the GUI's tick,
 * before key bindings): closed chests are baked into terrain, and the benchmark's quick worlds are
 * made and left, and the Unstable SMP menu is kept in step with the game ({@link Unstable}). Game
 * thread.
 */
public final class IncariTicks {

    private IncariTicks() {}

    public static void tick(Minecraft minecraft) {
        ChestBaking.tick(minecraft.level);
        QuickWorlds.tick(minecraft);
        Unstable.tick(minecraft);
        Mods.tick(minecraft);
    }
}
