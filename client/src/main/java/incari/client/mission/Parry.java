package incari.client.mission;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.phys.Vec3;

/**
 * Perfect Parry (Trading-Road.md): a ready shield raised, facing the attacker, within four ticks
 * of a melee strike's impact. Checked before vanilla blocking (which needs five ticks of raise) can
 * take the hit. One parry per fresh raise, then 16 ticks before the next can count; rear strikes
 * and projectiles never parry, and a shield on cooldown can't. Holding on past it is ordinary
 * blocking. The shield takes the wear a block would. Server thread, single player.
 */
final class Parry {

    /** Ticks after raising in which a strike is parried. */
    static final int WINDOW = 4;
    /** Ticks after a parry before another can count. */
    static final int REARM = 16;
    /** Ticks the attacker staggers. */
    static final int STAGGER = 12;

    private static long now;
    /** The tick the current raise began (−1 when the shield is down). */
    private static long raisedAt = -1;
    /** The raise that already parried; a new raise is needed for the next. */
    private static long spentRaise = -2;
    private static long lastParry = -1000;
    private static int count;

    private Parry() {}

    static void reset() {
        raisedAt = -1;
        spentRaise = -2;
        lastParry = -1000;
    }

    static int count() {
        return count;
    }

    /** Each tick, before the enemies act: when this raise began. */
    static void tick(ServerPlayer player) {
        now++;
        boolean raised = player.isUsingItem() && player.getUseItem().has(DataComponents.BLOCKS_ATTACKS);
        if (!raised) {
            raisedAt = -1;
        } else if (raisedAt < 0) {
            raisedAt = now - Math.max(0, player.getTicksUsingItem() - 1);
        }
    }

    /**
     * A melee strike from {@code attacker} is landing now: true when it's a perfect parry (the
     * player takes nothing; the ring, the sparks and the shield's wear are done here).
     */
    static boolean strike(ServerLevel level, ServerPlayer player, LivingEntity attacker, float damage) {
        if (raisedAt < 0 || raisedAt == spentRaise || now - lastParry < REARM) {
            return false;
        }
        ItemStack shield = player.getUseItem();
        BlocksAttacks blocks = shield.get(DataComponents.BLOCKS_ATTACKS);
        if (blocks == null || player.getCooldowns().isOnCooldown(shield) || now - raisedAt > WINDOW) {
            return false;
        }
        // Facing: the attacker in front, within 60 degrees of where the player looks.
        Vec3 look = player.getLookAngle();
        Vec3 to = attacker.position().subtract(player.position());
        Vec3 flat = new Vec3(to.x, 0, to.z).normalize();
        double lookFlat = Math.hypot(look.x, look.z);
        if (lookFlat < 1e-3 || (look.x * flat.x + look.z * flat.z) / lookFlat < 0.5) {
            return false;
        }
        spentRaise = raisedAt;
        lastParry = now;
        count++;
        blocks.hurtBlockingItem(level, shield, player, player.getUsedItemHand(), damage);
        level.playSound(null, player.blockPosition(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.PLAYERS, 1.0F, 1.55F);
        level.playSound(null, player.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.35F, 1.9F);
        Vec3 edge = player.getEyePosition().add(flat.scale(0.7)).add(0, -0.5, 0);
        level.sendParticles(ParticleTypes.WAX_ON, edge.x, edge.y, edge.z, 14, 0.25, 0.3, 0.25, 0.4);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, edge.x, edge.y, edge.z, 6, 0.2, 0.25, 0.2, 0.2);
        return true;
    }
}
