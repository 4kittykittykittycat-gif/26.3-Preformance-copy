package incari.client.mission;

import java.util.ArrayDeque;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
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
    private static final int SOUNDS = 2, LINES = 5;

    private record One(Component line, Vec3 at) {}

    private static final ArrayDeque<One> WAITING = new ArrayDeque<>();
    private static final ArrayDeque<Vec3> CRIES = new ArrayDeque<>();

    private Fallen() {}

    /** Someone died: {@code how} is the message's middle, "was slain by" and the like; {@code by} may be empty. */
    static void announce(String who, String how, String by, Vec3 at) {
        WAITING.add(new One(Component.literal(who + " " + how + (by.isEmpty() ? "" : " " + by)), at));
        WAITING.add(new One(Component.literal(who + " left the game").withStyle(ChatFormatting.YELLOW), at));
        CRIES.add(at); // every one of them is heard
    }

    /** The death message: by whom and how. */
    static void tell(String who, net.minecraft.world.entity.LivingEntity body) {
        net.minecraft.world.damagesource.DamageSource source = body.getLastDamageSource();
        net.minecraft.world.entity.Entity by = source == null ? null : source.getEntity();
        String how = "died";
        if (source != null && source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) {
            how = by == null ? "blew up" : "was blown up by";
        } else if (source != null && source.is(net.minecraft.world.damagesource.DamageTypes.MACE_SMASH)) {
            how = "was smashed by";
        } else if (source != null && source.is(net.minecraft.tags.DamageTypeTags.IS_FIRE)) {
            how = "went up in flames";
            by = null;
        } else if (by != null) {
            how = "was slain by";
        }
        announce(who, how, by == null ? "" : by.getName().getString(), body.position());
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
        // As the SMP's own death sound: to everyone, at full volume, wherever they are.
        for (int i = 0; i < SOUNDS && CRIES.poll() != null; i++) {
            for (net.minecraft.server.level.ServerPlayer player : server.getPlayerList().getPlayers()) {
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                        net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.WITHER_SPAWN), SoundSource.MASTER,
                        player.getX(), player.getEyeY(), player.getZ(), 1.0F, 1.0F, player.getRandom().nextLong()));
            }
        }
    }

    static void clear() {
        WAITING.clear();
        CRIES.clear();
    }
}
