package incari.client.mission;

import java.util.ArrayDeque;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Deaths as the Unstable SMP has them: the wither's spawn over everything, the death message, and
 * "left the game" for good. When dozens go at once the sounds pile up (a few a tick, or they'd be one
 * wall of noise and choke the mixer). Server thread.
 */
final class Fallen {

    /** Sounds a tick at most, and lines of chat. */
    private static final int SOUNDS = 3, LINES = 5;

    private record One(Component line, Vec3 at) {}

    private static final ArrayDeque<One> WAITING = new ArrayDeque<>();
    private static final ArrayDeque<Vec3> CRIES = new ArrayDeque<>();

    private Fallen() {}

    /** Someone died: {@code how} is the message's middle, "was slain by" and the like; {@code by} may be empty. */
    static void announce(String who, String how, String by, Vec3 at) {
        WAITING.add(new One(Component.literal(who + " " + how + (by.isEmpty() ? "" : " " + by)), at));
        WAITING.add(new One(Component.literal(who + " left the game").withStyle(ChatFormatting.YELLOW), at));
        if (CRIES.size() < 24) {
            CRIES.add(at);
        }
    }

    static void tick(MinecraftServer server) {
        for (int i = 0; i < LINES && !WAITING.isEmpty(); i++) {
            One one = WAITING.poll();
            if (WAITING.size() < 160 || (i & 1) == 0) {
                server.getPlayerList().broadcastSystemMessage(one.line(), false);
            }
        }
        if (CRIES.isEmpty() || server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        ServerLevel level = server.overworld();
        for (int i = 0; i < SOUNDS && !CRIES.isEmpty(); i++) {
            Vec3 at = CRIES.poll();
            level.playSound(null, at.x, at.y, at.z, SoundEvents.WITHER_SPAWN, SoundSource.PLAYERS, 9.0F, 1.0F);
        }
    }

    static void clear() {
        WAITING.clear();
        CRIES.clear();
    }
}
