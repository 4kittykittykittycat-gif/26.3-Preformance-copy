package incari.client.mission;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The five bandits: native, locally controlled humanoids (mannequins) with mission-scoped IDs, no
 * external bot (CLAUDE.md's VexBot gate: no authorized build for this runtime, so the fallback).
 * Roles: 0 and 1 press the player, 2 and 3 flank, 4 holds the way back until the others thin out.
 * No more than two swing at once; each raises its shield before its first swing and now and then
 * when the player closes in, and drops it to swing, so blocks leave openings. Server thread.
 */
final class Bandits {

    static final String TAG = "unstable_bandit";
    /** Spawn anchors, local x/z (mission.mjs), out of sight behind the shelves and the door. */
    static final int[][] ANCHORS = {{-6, 14}, {6, 14}, {-14, -10}, {14, -10}, {0, 17}};
    private static final double REACH = 2.9;
    private static final int COOLDOWN = 22;
    private static final double SPEED = 0.34;

    /** Per bandit, by ID: its timers. */
    private final int[] cooldown = new int[5];
    private final int[] shieldTicks = new int[5];
    private final int[] stuck = new int[5];
    private final boolean[] raisedOnce = new boolean[5];
    private final Vec3[] last = new Vec3[5];
    private int globalTick;
    private final int[] swingTimes = new int[2];

    /** Spawns the bandits whose IDs aren't in {@code down} and aren't already in the world. */
    void spawn(ServerLevel level, Set<Integer> down) {
        for (int id = 0; id < 5; id++) {
            if (down.contains(id) || find(level, id) != null) {
                continue;
            }
            int[] at = ANCHORS[id];
            Mannequin bandit = Mission.summonMannequin(level, at[0] + 0.5, 65, at[1] + 0.5, "Law Bandit", TAG, TAG + "_" + id);
            if (bandit == null) {
                continue;
            }
            MissionKit.equipBandit(bandit);
            AttributeInstance health = bandit.getAttribute(Attributes.MAX_HEALTH);
            if (health != null) {
                health.setBaseValue(20.0);
            }
            bandit.setHealth(20.0F);
            AttributeInstance speed = bandit.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) {
                speed.setBaseValue(SPEED);
            }
            AttributeInstance step = bandit.getAttribute(Attributes.STEP_HEIGHT);
            if (step != null) {
                step.setBaseValue(1.0);
            }
            this.cooldown[id] = 10 + id * 4;
            this.raisedOnce[id] = false;
        }
    }

    static @Nullable Mannequin find(ServerLevel level, int id) {
        String tag = TAG + "_" + id;
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Mannequin mannequin && entity.isAlive() && entity.entityTags().contains(tag)) {
                return mannequin;
            }
        }
        return null;
    }

    /** Removes every bandit (a retry, or leaving). */
    static void clear(ServerLevel level) {
        List<Entity> remove = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity.entityTags().contains(TAG)) {
                remove.add(entity);
            }
        }
        for (Entity entity : remove) {
            entity.discard();
        }
    }

    /** Moves and fights; returns the IDs of bandits that fell this tick. */
    List<Integer> tick(ServerLevel level, ServerPlayer player, Set<Integer> down) {
        this.globalTick++;
        List<Integer> fallen = new ArrayList<>();
        int alive = 0;
        for (int id = 0; id < 5; id++) {
            if (!down.contains(id) && find(level, id) != null) {
                alive++;
            }
        }
        for (int id = 0; id < 5; id++) {
            if (down.contains(id)) {
                continue;
            }
            Mannequin bandit = findAny(level, id);
            if (bandit == null || !bandit.isAlive()) {
                // Dead (fire included) or gone: it counts once, by its ID.
                fallen.add(id);
                continue;
            }
            this.steer(level, player, bandit, id, alive);
        }
        return fallen;
    }

    private static @Nullable Mannequin findAny(ServerLevel level, int id) {
        String tag = TAG + "_" + id;
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Mannequin mannequin && entity.entityTags().contains(tag)) {
                return mannequin;
            }
        }
        return null;
    }

    private void steer(ServerLevel level, ServerPlayer player, Mannequin bandit, int id, int alive) {
        Vec3 me = bandit.position();
        Vec3 target = player.position();
        double distance = me.distanceTo(target);
        Vec3 goal = target;
        if ((id == 2 || id == 3) && distance > 5) {
            // Flank: come in from the side, then press.
            double side = id == 2 ? 1 : -1;
            Vec3 toMe = me.subtract(target).normalize();
            goal = target.add(-toMe.z * side * 4, 0, toMe.x * side * 4);
        } else if (id == 4 && alive > 2 && distance > 6) {
            // The fifth holds the way back.
            goal = new Vec3(0.5, 65, 17.5);
        }
        double dx = goal.x - me.x;
        double dz = goal.z - me.z;
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
        float lookYaw = (float) (Mth.atan2(target.z - me.z, target.x - me.x) * Mth.RAD_TO_DEG) - 90.0F;
        bandit.setYRot(yaw);
        bandit.setYHeadRot(lookYaw);
        bandit.setYBodyRot(lookYaw);
        bandit.setXRot((float) (-Mth.atan2(player.getEyeY() - bandit.getEyeY(), Math.max(0.1, distance)) * Mth.RAD_TO_DEG));
        bandit.setSpeed((float) bandit.getAttributeValue(Attributes.MOVEMENT_SPEED));
        double far = Math.hypot(dx, dz);
        bandit.zza = far > (goal == target ? REACH - 0.6 : 1.0) ? 1.0F : 0.0F;
        bandit.xxa = 0.0F;
        // Steps up a block; jumps when a shelf is in the way; slides sideways when stuck.
        boolean blocked = bandit.horizontalCollision && bandit.onGround();
        bandit.setJumping(blocked);
        Vec3 before = this.last[id];
        if (before != null && bandit.zza > 0 && before.distanceToSqr(me) < 0.0025) {
            this.stuck[id]++;
        } else {
            this.stuck[id] = Math.max(0, this.stuck[id] - 1);
        }
        this.last[id] = me;
        if (this.stuck[id] > 12) {
            bandit.xxa = (this.globalTick / 20 + id) % 2 == 0 ? 1.0F : -1.0F;
        }
        if (this.stuck[id] > 100) {
            // Stuck for five seconds: back to its anchor, where its path is clear.
            int[] at = ANCHORS[id];
            bandit.teleportTo(at[0] + 0.5, 65, at[1] + 0.5);
            this.stuck[id] = 0;
        }

        // Shield: raised before the first swing, and sometimes when the player closes in.
        if (this.shieldTicks[id] > 0) {
            this.shieldTicks[id]--;
            if (this.shieldTicks[id] == 0) {
                bandit.stopUsingItem();
            }
        } else if (distance < 4.5 && !this.raisedOnce[id]) {
            this.raise(bandit, id, 12);
            this.raisedOnce[id] = true;
        } else if (distance < 3.5 && bandit.getRandom().nextFloat() < 0.012F) {
            this.raise(bandit, id, 16 + bandit.getRandom().nextInt(10));
        }

        if (this.cooldown[id] > 0) {
            this.cooldown[id]--;
            return;
        }
        if (distance > REACH || this.shieldTicks[id] > 0 || !bandit.hasLineOfSight(player)) {
            return;
        }
        // At most two swings in any second.
        int recent = 0;
        for (int time : this.swingTimes) {
            if (this.globalTick - time < 20) {
                recent++;
            }
        }
        if (recent >= 2) {
            return;
        }
        this.swingTimes[this.globalTick % 2] = this.globalTick;
        this.cooldown[id] = COOLDOWN + bandit.getRandom().nextInt(8);
        this.attack(level, player, bandit);
    }

    private void raise(Mannequin bandit, int id, int ticks) {
        bandit.startUsingItem(InteractionHand.OFF_HAND);
        this.shieldTicks[id] = ticks;
    }

    private void attack(ServerLevel level, ServerPlayer player, LivingEntity bandit) {
        ItemStack weapon = bandit.getMainHandItem();
        bandit.swing(InteractionHand.MAIN_HAND, weapon.getAttackAnimation(), false);
        DamageSource source = level.damageSources().mobAttack(bandit);
        float damage = EnchantmentHelper.modifyDamage(level, weapon, player, source, 7.0F);
        if (player.hurtServer(level, source, damage)) {
            float yaw = bandit.getYRot() * Mth.DEG_TO_RAD;
            player.knockback(0.4, Mth.sin(yaw), -Mth.cos(yaw), source, damage);
            level.playSound(null, BlockPos.containing(player.position()), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.HOSTILE, 1.0F, 1.0F);
        }
    }
}
