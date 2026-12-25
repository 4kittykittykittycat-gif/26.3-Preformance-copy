package incari.client.mission;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The five bandits: native, locally controlled humanoids (mannequins) with mission-scoped IDs. They
 * fight by a player's rules, written here from Minecraft's own combat numbers (no outside bot's code):
 *
 * <ul>
 *   <li>Player movement: 0.1 walking speed, the sprint bonus, sprint-jumps, a shield's slowdown;
 *       paths over the real blocks ({@link GridPath}), so a shelf, a step or a shut gate never
 *       strands one; a bandit that still can't move jumps, sidesteps, then finds a new path.
 *   <li>Sword timing: a diamond sword charges in 12.5 ticks and they swing on a full charge; a
 *       sprinting hit adds knockback and ends the sprint, so they let go of forward for two ticks and
 *       sprint again (w-tap); some hits come off a jump, on the way down, as critical hits.
 *   <li>Reach 3 blocks to the player's body, in sight, facing them (turning at a human rate).
 *   <li>Shields: up when the player has a full charge and is facing them, down the moment the player
 *       swings (that's the counter-hit opening); an axe blow on a raised shield disables it for five
 *       seconds, as it would a player's; against the player's own shield they circle to its open side.
 *   <li>Strafing in range, changing direction at random, so they're hard to line up.
 * </ul>
 *
 * Story.md's group rules on top: 0 and 1 press, 2 and 3 flank, 4 holds the way back until the
 * others thin out; only two are engaged at a time (the rest circle, block and wait their turn, and
 * the turn rotates), and no more than two swings land in any second. Server thread.
 */
final class Bandits {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String TAG = "unstable_bandit";

    /**
     * Which group: the five bandits in the vault, or the two Law soldiers at the front arch. Same
     * fighting, own IDs, own posts.
     */
    record Kind(String tag, String label, int[][] posts, @Nullable Vec3 exit) {
        int count() {
            return this.posts.length;
        }
    }

    /**
     * Spawn anchors, local x/z: the vault's four side rooms and the sealed arch (Prison-Record.schem).
     * Roles in the fight: whoever is engaged pressures; 2 and 3 move round the cover to the player's
     * back; 4 watches the side route at the arch; the rest reposition, waiting their turn.
     */
    static final Kind BANDITS = new Kind("unstable_bandit", "Bandits",
            new int[][] {{-19, -14}, {19, -14}, {-19, 5}, {19, 5}, {0, 9}}, new Vec3(0.5, 65, 8.5));
    /** Outside the south gate: 0 patrols the grass west of the road, 1 (the sentry) watches the road. */
    static final Kind GUARDS = new Kind("unstable_guard", "Guards", new int[][] {{-7, 84}, {6, 81}}, null);

    /**
     * Attack pressure by difficulty (Playtest-Update section 2), each derived from HARD, which is
     * the original, pre-nerf behaviour kept exactly: two engaged at a time, at most two swings in
     * any second, a swing as soon as the sword is charged. MEDIUM and EASY change only the shared
     * chances to attack and the recovery after each (and EASY's wind-up, a readable pause before a
     * swing); armour, damage per hit, health, gear and the number of enemies never change.
     *
     * @param engaged how many fight at once
     * @param swings swings allowed in any {@code window} ticks, across the group
     * @param recovery ticks after a swing before that one may swing again, past its full charge
     * @param windup ticks it stands still, facing the player, before a swing
     * @param crit chance to go for a jump crit
     * @param strafe how often it changes strafing direction (1 = the original)
     */
    record Profile(String name, int engaged, int swings, int window, int recovery, int windup, float crit, float strafe) {}

    static final Profile HARD = new Profile("Hard", 3, 2, 20, 0, 0, 0.45F, 1.0F);
    static final Profile MEDIUM = new Profile("Medium", 2, 1, 19, 6, 3, 0.35F, 1.3F);
    static final Profile EASY = new Profile("Easy", 1, 1, 27, 12, 8, 0.25F, 0.8F);

    static Profile profile(int difficulty) {
        return difficulty <= 0 ? EASY : difficulty == 1 ? MEDIUM : HARD;
    }
    /** Spawn anchors, local x/z (mission.mjs), out of sight behind the shelves and the door. */

    private static final double WALK_SPEED = 0.1;
    private static final double REACH = 3.0;
    /** A diamond sword's attack speed, 1.6 a second: a full charge in 12.5 ticks. */
    private static final float CHARGE_TICKS = 12.5F;
    private static final float SWORD_DAMAGE = 7.0F;
    private static final float TURN = 40.0F;

    private final Kind kind;
    private final Brain[] brains;
    private int[] swingTimes = new int[2];
    private Profile profile = HARD;
    /** Benchmark: every hit's damage that reached the player (health and absorption lost). */
    float dealt;
    /** Benchmark: the player is healed after each hit, so a run never ends in a death. */
    boolean bench;
    private int tick;
    private int[] engaged = {-1, -1};

    Bandits(Kind kind) {
        this.kind = kind;
        this.brains = new Brain[kind.count()];
    }

    Kind kind() {
        return this.kind;
    }

    /** The difficulty for this group; a change applies at once, to whoever is still standing. */
    void setProfile(Profile next) {
        if (next != this.profile) {
            this.profile = next;
            this.swingTimes = new int[next.swings()];
            java.util.Arrays.fill(this.swingTimes, -1000);
            this.engaged = new int[next.engaged()];
            java.util.Arrays.fill(this.engaged, -1);
        }
    }
    private int rotateAt;

    /** Spawns the bandits whose IDs aren't in {@code down} and aren't already in the world. */
    void spawn(ServerLevel level, Set<Integer> down) {
        for (int id = 0; id < this.kind.count(); id++) {
            if (down.contains(id) || this.find(level, id) != null) {
                continue;
            }
            int[] at = this.kind.posts()[id];
            Mannequin bandit = Mission.summonMannequin(level, at[0] + 0.5, 65, at[1] + 0.5, Skins.law((this.kind == GUARDS ? 150 : 155) + id), this.kind.tag(), this.kind.tag() + "_" + id);
            if (bandit == null) {
                continue;
            }
            MissionKit.equipBandit(bandit);
            set(bandit, Attributes.MAX_HEALTH, 20.0);
            bandit.setHealth(20.0F);
            set(bandit, Attributes.MOVEMENT_SPEED, WALK_SPEED);
            set(bandit, Attributes.STEP_HEIGHT, 0.6);
            Brain brain = new Brain(id, level.getRandom());
            brain.sword = bandit.getMainHandItem().copy();
            // Staggered starts: they don't all arrive on the same tick.
            brain.sinceSwing = -id * 3;
            this.brains[id] = brain;
        }
        java.util.Arrays.fill(this.engaged, -1);
    }

    private static void set(Mannequin bandit, Holder<Attribute> attribute, double value) {
        AttributeInstance instance = bandit.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    @Nullable Mannequin find(ServerLevel level, int id) {
        String tag = this.kind.tag() + "_" + id;
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Mannequin mannequin && entity.isAlive() && entity.entityTags().contains(tag)) {
                return mannequin;
            }
        }
        return null;
    }

    /** Removes this group (a retry, or leaving); their brains go with them. */
    void clear(ServerLevel level) {
        java.util.Arrays.fill(this.brains, null);
        java.util.Arrays.fill(this.engaged, -1);
        List<Entity> remove = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity.entityTags().contains(this.kind.tag())) {
                remove.add(entity);
            }
        }
        for (Entity entity : remove) {
            entity.discard();
        }
    }

    /** Leaves one living body for each ID still standing: extras and those already down are removed. */
    void tidy(ServerLevel level, Set<Integer> gone) {
        boolean[] seen = new boolean[this.kind.count()];
        List<Entity> remove = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (!entity.isAlive() || !entity.entityTags().contains(this.kind.tag())) {
                continue;
            }
            for (int id = 0; id < seen.length; id++) {
                if (entity.entityTags().contains(this.kind.tag() + "_" + id)) {
                    if (seen[id] || gone.contains(id)) {
                        remove.add(entity);
                    }
                    seen[id] = true;
                }
            }
        }
        remove.forEach(Entity::discard);
    }

    /** On the guards' gear while it lies on the ground: all of it has to be picked up. */
    static final String LOOT = "unstable_loot";

    /**
     * What a fallen guard was wearing and carrying, dropped where it fell. The gear is marked as the
     * Law's (Market Street trades for it); the food is plain food and stacks with the player's own.
     */
    int dropLoot(ServerLevel level, int id) {
        Brain brain = this.brains[id];
        Mannequin body = brain == null ? null : brain.body;
        if (brain == null || body == null) {
            return 0;
        }
        List<ItemStack> loot = new ArrayList<>();
        loot.add(sword(brain));
        for (EquipmentSlot slot : new EquipmentSlot[] {
            EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
        }) {
            loot.add(body.getItemBySlot(slot).copy());
        }
        loot.add(new ItemStack(Items.DIAMOND_PICKAXE));
        loot.add(new ItemStack(Items.GOLDEN_APPLE, Math.max(0, brain.gaps)));
        loot.add(new ItemStack(Items.COOKED_BEEF, Math.max(0, brain.steak)));
        RandomSource random = level.getRandom();
        int dropped = 0;
        for (ItemStack stack : loot) {
            if (stack.isEmpty()) {
                continue;
            }
            net.minecraft.world.entity.item.ItemEntity item = new net.minecraft.world.entity.item.ItemEntity(
                    level, body.getX(), body.getY() + 0.8, body.getZ(), stack.getMaxStackSize() > 1 ? stack : MissionKit.lawGear(stack));
            item.addTag(LOOT);
            item.setDeltaMovement((random.nextDouble() - 0.5) * 0.25, 0.22, (random.nextDouble() - 0.5) * 0.25);
            item.setPickUpDelay(15);
            item.setUnlimitedLifetime();
            level.addFreshEntity(item);
            dropped++;
        }
        return dropped;
    }

    /** Moves and fights; returns the IDs of bandits that fell this tick. */
    List<Integer> tick(ServerLevel level, ServerPlayer player, Set<Integer> down) {
        this.tick++;
        int n = this.kind.count();
        Mannequin[] alive = new Mannequin[n];
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Mannequin mannequin && mannequin.isAlive()) {
                for (int id = 0; id < n; id++) {
                    if (entity.entityTags().contains(this.kind.tag() + "_" + id)) {
                        alive[id] = mannequin;
                    }
                }
            }
        }
        List<Integer> fallen = new ArrayList<>();
        int count = 0;
        for (int id = 0; id < n; id++) {
            if (down.contains(id)) {
                continue;
            }
            if (alive[id] == null) {
                // Dead (fire included) or gone: it counts once, by its ID.
                fallen.add(id);
                Brain brain = this.brains[id];
                if (brain != null && brain.body != null && brain.body.isDeadOrDying()) {
                    Fallen.tell(Skins.name((this.kind == GUARDS ? 150 : 155) + id), brain.body);
                }
            } else {
                count++;
                if (this.brains[id] == null) {
                    this.brains[id] = new Brain(id, level.getRandom());
                    if (alive[id].getMainHandItem().is(Items.DIAMOND_SWORD)) {
                        this.brains[id].sword = alive[id].getMainHandItem().copy();
                    }
                }
                this.brains[id].body = alive[id];
            }
        }
        this.chooseEngaged(alive, player);
        for (int id = 0; id < n; id++) {
            if (alive[id] != null) {
                this.act(level, player, alive[id], this.brains[id], alive, count);
            }
        }
        if (this.tick % 40 == 0) {
            // A line every two seconds for the browser check: where each is, and how it's fighting.
            StringBuilder line = new StringBuilder("[Unstable] " + this.kind.label() + " (" + this.profile.name() + ")");
            for (int id = 0; id < n; id++) {
                Brain brain = this.brains[id];
                if (alive[id] != null && brain != null) {
                    line.append(String.format(" | %d %s (%.1f,%.1f) d%.1f path%d stuck%d swings%d hits%d crits%d blocks%d eats%d gaps%d mines%d hp%.1f",
                            id, this.isEngaged(id) ? "E" : "w", alive[id].getX(), alive[id].getZ(), alive[id].distanceTo(player),
                            brain.path.size(), brain.stuck, brain.swings, brain.hits, brain.crits, brain.blocks,
                            brain.eats, brain.gaps, brain.mines, alive[id].getHealth()));
                }
            }
            line.append(String.format(" | player hp %.1f", player.getHealth()));
            LOGGER.info(line.toString());
        }
        return fallen;
    }

    /** Two at a time take the fight; the turn passes every few seconds, and at once when one falls. */
    private void chooseEngaged(Mannequin[] alive, ServerPlayer player) {
        boolean rotate = this.tick >= this.rotateAt;
        int slots = this.engaged.length;
        for (int slot = 0; slot < slots; slot++) {
            int id = this.engaged[slot];
            Brain held = id >= 0 ? this.brains[id] : null;
            if (id >= 0 && (alive[id] == null || (held != null && held.stagger > 0) || (rotate && slot == (this.tick / 60) % slots))) {
                if (id >= 0 && this.brains[id] != null) {
                    this.brains[id].waited = 0;
                }
                this.engaged[slot] = -1;
            }
        }
        if (rotate) {
            this.rotateAt = this.tick + 60 + (this.tick * 7) % 40;
        }
        for (int slot = 0; slot < slots; slot++) {
            if (this.engaged[slot] >= 0) {
                continue;
            }
            int best = -1;
            double bestScore = Double.MAX_VALUE;
            for (int id = 0; id < alive.length; id++) {
                if (alive[id] == null || this.isEngaged(id)) {
                    continue;
                }
                // Near and long-waiting first; the exit guard only once it's needed; never one that's reeling.
                double score = alive[id].distanceTo(player) - this.brains[id].waited * 0.05 + (this.holdsExit(id) ? 6 : 0)
                        + (this.brains[id].stagger > 0 ? 50 : 0);
                if (score < bestScore) {
                    bestScore = score;
                    best = id;
                }
            }
            this.engaged[slot] = best;
        }
    }

    private boolean isEngaged(int id) {
        for (int slot : this.engaged) {
            if (slot == id) {
                return true;
            }
        }
        return false;
    }

    /** The bandits' fifth holds the way back; the gate's soldiers both fight. */
    private boolean holdsExit(int id) {
        return this.kind.exit() != null && id == 4;
    }

    private boolean flanks(int id) {
        return this.kind.exit() != null && (id == 2 || id == 3);
    }

    private void act(ServerLevel level, ServerPlayer player, Mannequin bandit, Brain brain, Mannequin[] all, int count) {
        RandomSource random = bandit.getRandom();
        brain.sinceSwing++;
        boolean engagedNow = this.isEngaged(brain.id);
        if (!engagedNow) {
            brain.waited++;
        }
        Vec3 me = bandit.position();
        Vec3 target = player.position();
        double distance = Math.sqrt(reachSqr(bandit, player));
        double flat = Math.hypot(target.x - me.x, target.z - me.z);
        float charge = Math.min(1.0F, (brain.sinceSwing + 0.5F) / CHARGE_TICKS);

        if (this.eat(player, bandit, brain, distance, engagedNow)) {
            return;
        }
        if (this.mine(level, player, bandit, brain, distance)) {
            return;
        }
        if (brain.stagger > 0) {
            // Parried: reeling for a moment, shield down, open to one counter.
            brain.stagger--;
            if (bandit.isUsingItem()) {
                bandit.stopUsingItem();
                brain.shieldFor = 0;
            }
            bandit.zza = 0;
            bandit.xxa = 0;
            bandit.setSprinting(false);
            bandit.setJumping(false);
            brain.windup = 0;
            return;
        }
        this.updateShield(level, player, bandit, brain, distance, engagedNow, charge);

        // Where to stand.
        Vec3 exit = this.kind.exit();
        Vec3 goal;
        double hold;
        if (engagedNow) {
            goal = target;
            hold = player.isBlocking() ? 2.2 : 2.6;
        } else if (this.holdsExit(brain.id) && count > 2 && exit != null) {
            goal = exit;
            hold = 0.6;
        } else if (this.flanks(brain.id)) {
            // Flankers wait behind the player's shoulder.
            Vec3 look = player.getLookAngle();
            Vec3 back = new Vec3(-look.x, 0, -look.z).normalize();
            double side = brain.id == 2 ? 1 : -1;
            goal = target.add(back.x * 3.5 - back.z * side * 2.5, 0, back.z * 3.5 + back.x * side * 2.5);
            hold = 0.8;
        } else {
            goal = target;
            hold = 4.8;
        }

        // How to move: a path when one's needed, straight in when the way is clear.
        Vec3 move = this.route(level, bandit, brain, goal, hold);

        // In range: strafe around the player, toward the open side of their shield.
        double ring = engagedNow ? hold : 0;
        if ((engagedNow && flat < 4.2) || (!engagedNow && !this.holdsExit(brain.id) && flat < 6.5)) {
            if (--brain.strafeFor <= 0) {
                brain.strafe = random.nextBoolean() ? 1 : -1;
                brain.strafeFor = (int) ((12 + random.nextInt(28)) / this.profile.strafe());
            }
            double side = brain.strafe;
            if (player.isBlocking()) {
                // Circle toward their back: the shield covers only the front.
                Vec3 look = player.getLookAngle();
                double cross = look.x * (me.z - target.z) - look.z * (me.x - target.x);
                side = cross > 0 ? 1 : -1;
            }
            Vec3 toTarget = new Vec3(target.x - me.x, 0, target.z - me.z).normalize();
            Vec3 tangent = new Vec3(-toTarget.z * side, 0, toTarget.x * side);
            double radial = engagedNow ? Mth.clamp((flat - ring) * 1.5, -1, 1) : Mth.clamp((flat - 4.8) * 0.8, -1, 1);
            move = toTarget.scale(radial).add(tangent.scale(engagedNow ? 0.85 : 0.6));
        }

        // Spacing: never stacked on another bandit.
        for (Mannequin other : all) {
            if (other != null && other != bandit) {
                double dx = me.x - other.getX();
                double dz = me.z - other.getZ();
                double d2 = dx * dx + dz * dz;
                if (d2 < 2.6 && d2 > 1.0E-4) {
                    double push = (2.6 - d2) / 2.6;
                    move = move.add(dx / Math.sqrt(d2) * push, 0, dz / Math.sqrt(d2) * push);
                }
            }
        }

        // Facing: the player, turning no faster than a quick hand.
        float wantYaw = (float) (Mth.atan2(target.z - me.z, target.x - me.x) * Mth.RAD_TO_DEG) - 90.0F;
        float yaw = Mth.approachDegrees(bandit.getYRot(), wantYaw, TURN);
        float pitch = (float) (-Mth.atan2(player.getEyeY() - 0.4 - bandit.getEyeY(), Math.max(0.1, flat)) * Mth.RAD_TO_DEG);
        bandit.setYRot(yaw);
        bandit.setYHeadRot(yaw);
        bandit.setYBodyRot(yaw);
        bandit.setXRot(pitch);

        // W-tap: forward let go for two ticks after a sprinting hit.
        if (brain.wtap > 0) {
            brain.wtap--;
            move = move.scale(0.0);
        }

        // The move in the bandit's own frame (moveRelative: xxa left, zza forward).
        double length = move.length();
        if (length > 1) {
            move = move.scale(1 / length);
        }
        float sin = Mth.sin(yaw * Mth.DEG_TO_RAD);
        float cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
        float forward = (float) (move.x * -sin + move.z * cos);
        float left = (float) (move.x * cos + move.z * sin);
        if (bandit.isUsingItem()) {
            // A raised shield slows a player to a fifth.
            forward *= 0.2F;
            left *= 0.2F;
        }
        bandit.zza = forward * 0.98F;
        bandit.xxa = left * 0.98F;
        boolean sprint = forward > 0.6F && !bandit.isUsingItem() && brain.wtap == 0 && !brain.critJump;
        bandit.setSprinting(sprint);
        bandit.setSpeed((float) bandit.getAttributeValue(Attributes.MOVEMENT_SPEED));

        // Jumps: the path's steps, a wall, a crit, or getting unstuck.
        boolean jump = brain.jumpNext || (bandit.horizontalCollision && bandit.onGround() && length > 0.2);
        brain.jumpNext = false;
        if (engagedNow && bandit.onGround() && !player.isBlocking() && !bandit.isUsingItem()
                && distance < REACH + 0.6 && brain.sinceSwing >= CHARGE_TICKS - 7 && brain.sinceSwing <= CHARGE_TICKS - 4
                && random.nextFloat() < this.profile.crit()) {
            // A crit: up now, the hit on the way down when the charge is full.
            brain.critJump = true;
            jump = true;
        }
        if (bandit.onGround() && brain.critJump && bandit.getDeltaMovement().y <= 0 && brain.sinceSwing > CHARGE_TICKS + 4) {
            brain.critJump = false;
        }
        bandit.setJumping(jump);

        this.unstick(bandit, brain, length, player);

        // The swing.
        if (!engagedNow || distance > REACH || charge < 0.95F || !bandit.hasLineOfSight(player)
                || brain.sinceSwing < CHARGE_TICKS + this.profile.recovery()) {
            brain.windup = 0;
            return;
        }
        if (brain.critJump && !bandit.onGround() && bandit.getDeltaMovement().y > 0 && charge < 1.0F) {
            return; // still rising: wait for the fall
        }
        if (Math.abs(Mth.wrapDegrees(yaw - wantYaw)) > 30) {
            return;
        }
        int recent = 0;
        boolean fresh = false;
        for (int time : this.swingTimes) {
            if (this.tick - time < this.profile.window()) {
                recent++;
            }
            // The player can't be hurt again for half a second: a swing then is wasted, so the group spaces them.
            fresh |= this.tick - time < 10;
        }
        if (recent >= this.profile.swings() || fresh || brain.reaction-- > 0) {
            return;
        }
        if (brain.windup < this.profile.windup()) {
            // A readable wind-up: it plants its feet, facing the player, before the swing.
            brain.windup++;
            bandit.zza = 0;
            bandit.xxa = 0;
            bandit.setSprinting(false);
            return;
        }
        brain.windup = 0;
        brain.reaction = random.nextInt(3);
        if (!brain.raisedOnce) {
            // Story.md: a brief shield raise before the first swing, a moment to react.
            this.raise(bandit, brain, 10);
            brain.raisedOnce = true;
            return;
        }
        if (bandit.isUsingItem()) {
            bandit.stopUsingItem();
            brain.shieldFor = 0;
        }
        this.swingTimes[this.tick % this.swingTimes.length] = this.tick;
        this.attack(level, player, bandit, brain, charge);
    }

    /** The path when the way isn't straight; the direction to move this tick (world x/z, length ≤ 1). */
    private Vec3 route(ServerLevel level, Mannequin bandit, Brain brain, Vec3 goal, double hold) {
        Vec3 me = bandit.position();
        double flat = Math.hypot(goal.x - me.x, goal.z - me.z);
        if (flat <= hold) {
            brain.path = List.of();
            return Vec3.ZERO;
        }
        if (Math.abs(goal.y - me.y) < 1.2 && flat < 8 && straight(level, me, goal)) {
            brain.path = List.of();
            return new Vec3(goal.x - me.x, 0, goal.z - me.z).normalize();
        }
        BlockPos goalCell = BlockPos.containing(goal);
        if (brain.path.isEmpty() || brain.repath-- <= 0 || brain.goalCell == null || brain.goalCell.distManhattan(goalCell) > 2) {
            brain.path = GridPath.find(level, BlockPos.containing(me), goalCell);
            brain.goalCell = goalCell;
            brain.next = 0;
            brain.repath = 15;
            if (brain.path.isEmpty() && flat > 2.5) {
                // No way there at all: the pickaxe makes one.
                brain.stuck = Math.max(brain.stuck, 40);
            }
        }
        while (brain.next < brain.path.size()) {
            BlockPos node = brain.path.get(brain.next);
            double dx = node.getX() + 0.5 - me.x;
            double dz = node.getZ() + 0.5 - me.z;
            if (dx * dx + dz * dz < 0.16 && Math.abs(node.getY() - me.y) < 1.1) {
                brain.next++;
                continue;
            }
            if (node.getY() > Math.floor(me.y + 0.01) && dx * dx + dz * dz < 1.6 && bandit.onGround()) {
                brain.jumpNext = true;
            }
            return new Vec3(dx, 0, dz).normalize();
        }
        return new Vec3(goal.x - me.x, 0, goal.z - me.z).normalize();
    }

    /** Whether walking in a straight line from a to b stays on level, open ground. */
    private static boolean straight(ServerLevel level, Vec3 a, Vec3 b) {
        double length = Math.hypot(b.x - a.x, b.z - a.z);
        int steps = Math.max(1, (int) Math.ceil(length * 2));
        int y = Mth.floor(a.y + 0.01);
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            double x = a.x + (b.x - a.x) * t;
            double z = a.z + (b.z - a.z) * t;
            // Both shoulders, not just the centre line.
            for (double off : new double[] {-0.3, 0.3}) {
                double nx = -(b.z - a.z) / length * off;
                double nz = (b.x - a.x) / length * off;
                if (!GridPath.standable(level, BlockPos.containing(x + nx, y, z + nz))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** No progress while trying to move: jump, then sidestep, then a fresh path; as a last resort, the anchor. */
    private void unstick(Mannequin bandit, Brain brain, double wanted, ServerPlayer player) {
        Vec3 me = bandit.position();
        if (wanted > 0.3 && brain.last != null && brain.last.distanceToSqr(me) < 0.0009 && brain.wtap == 0 && !bandit.isUsingItem()) {
            brain.stuck++;
        } else {
            brain.stuck = Math.max(0, brain.stuck - 2);
        }
        brain.last = me;
        if (brain.stuck == 8) {
            brain.jumpNext = true;
            brain.repath = 0;
        }
        if (brain.stuck > 16) {
            bandit.xxa = ((brain.stuck / 20) % 2 == 0 ? 1.0F : -1.0F) * 0.98F;
            bandit.setJumping(bandit.onGround());
        }
        if (brain.stuck > 30 && brain.stuck % 20 == 0) {
            brain.path = List.of();
            brain.repath = 0;
        }
        if (brain.stuck >= 40 && brain.mining == null) {
            // Still boxed in: dig out toward the player with the pickaxe.
            brain.mining = this.blocker(bandit, player);
            brain.mined = 0;
        }
        if (brain.stuck > 160 && !player.hasLineOfSight(bandit)) {
            int[] at = this.kind.posts()[brain.id];
            bandit.teleportTo(at[0] + 0.5, 65, at[1] + 0.5);
            brain.stuck = 0;
            brain.path = List.of();
        }
    }

    /**
     * Eating, as a player would: a golden apple when hurt badly (backing off while it goes down, 32
     * ticks), steak when a little hurt and nobody is close. A mannequin has no hunger bar, so steak
     * stands in for the regeneration a full bar gives: 4 health when it's finished. Returns true while eating (the bandit does nothing else).
     */
    private boolean eat(ServerPlayer player, Mannequin bandit, Brain brain, double distance, boolean engagedNow) {
        if (brain.eating != 0) {
            if (bandit.isUsingItem()) {
                // Back off while chewing, a little sideways.
                Vec3 away = bandit.position().subtract(player.position());
                away = new Vec3(away.x, 0, away.z).normalize();
                float yaw = bandit.getYRot() * Mth.DEG_TO_RAD;
                float sin = Mth.sin(yaw);
                float cos = Mth.cos(yaw);
                bandit.zza = (float) (away.x * -sin + away.z * cos) * 0.2F;
                bandit.xxa = (float) (away.x * cos + away.z * sin) * 0.2F + brain.strafe * 0.15F;
                bandit.setSprinting(false);
                bandit.setJumping(false);
                return true;
            }
            // Finished (the item's own effects applied: absorption and regeneration for the apple).
            if (brain.eating == 2) {
                bandit.heal(4.0F);
            }
            brain.ate = 40;
            brain.eating = 0;
            bandit.setItemSlot(EquipmentSlot.MAINHAND, sword(brain));
            return false;
        }
        if (brain.ate > 0) {
            brain.ate--;
            return false;
        }
        float health = bandit.getHealth();
        boolean apple = brain.gaps > 0 && health <= 10.0F && bandit.getAbsorptionAmount() <= 0;
        boolean steak = !apple && brain.steak > 0 && health <= 16.0F && distance > 5.0 && !engagedNow;
        if (!apple && !steak) {
            return false;
        }
        if (bandit.isUsingItem()) {
            bandit.stopUsingItem();
            brain.shieldFor = 0;
        }
        bandit.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(apple ? Items.GOLDEN_APPLE : Items.COOKED_BEEF));
        bandit.startUsingItem(InteractionHand.MAIN_HAND);
        if (apple) {
            brain.gaps--;
        } else {
            brain.steak--;
        }
        brain.eating = apple ? 1 : 2;
        brain.eats++;
        return true;
    }

    /** The bandit's own Sharpness I sword, back in hand after eating or digging. */
    private static ItemStack sword(Brain brain) {
        return brain.sword == null ? new ItemStack(Items.DIAMOND_SWORD) : brain.sword.copy();
    }

    /** The block in the way toward the player: feet height first, then head height; null when open or off-limits. */
    private @Nullable BlockPos blocker(Mannequin bandit, ServerPlayer player) {
        Vec3 to = player.position().subtract(bandit.position());
        Vec3 dir = new Vec3(to.x, 0, to.z).normalize();
        BlockPos feet = BlockPos.containing(bandit.getX() + dir.x * 0.9, bandit.getY() + 0.1, bandit.getZ() + dir.z * 0.9);
        ServerLevel level = (ServerLevel) bandit.level();
        for (BlockPos pos : new BlockPos[] {feet, feet.above(), BlockPos.containing(bandit.position()).above(2)}) {
            if (!GridPath.open(level, pos) && mineable(level, pos)) {
                return pos;
            }
        }
        return null;
    }

    /** Never the mission's doors, nothing with a block entity (lectern, barrel, chests, banners), nothing unbreakable. */
    private static boolean mineable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        float hardness = state.getDestroySpeed(level, pos);
        return hardness >= 0 && hardness <= 25 && !state.hasBlockEntity() && !Doors.inAny(pos);
    }

    /**
     * Digging out with the unenchanted diamond pickaxe, at a player's breaking speed (the tool's
     * speed over the block's hardness, over 30 with the right tool, 100 without), with the crack
     * animation; the sword comes back when the way is open. True while digging.
     */
    private boolean mine(ServerLevel level, ServerPlayer player, Mannequin bandit, Brain brain, double distance) {
        BlockPos pos = brain.mining;
        if (pos == null) {
            return false;
        }
        int crackId = -1000 - brain.id;
        if (distance < REACH && bandit.hasLineOfSight(player) || GridPath.open(level, pos) || !mineable(level, pos)
                || bandit.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > 4.5 * 4.5) {
            // The player is right here (fight instead), the block's gone, or out of reach.
            level.destroyBlockProgress(crackId, pos, -1);
            brain.mining = null;
            brain.stuck = 0;
            bandit.setItemSlot(EquipmentSlot.MAINHAND, sword(brain));
            return false;
        }
        if (!bandit.getMainHandItem().is(Items.DIAMOND_PICKAXE)) {
            if (bandit.isUsingItem()) {
                bandit.stopUsingItem();
            }
            bandit.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_PICKAXE));
        }
        ItemStack pickaxe = bandit.getMainHandItem();
        BlockState state = level.getBlockState(pos);
        float hardness = Math.max(0.05F, state.getDestroySpeed(level, pos));
        boolean right = !state.requiresCorrectToolForDrops() || pickaxe.isCorrectToolForDrops(state);
        brain.mined += pickaxe.getDestroySpeed(state) / hardness / (right ? 30.0F : 100.0F);
        Vec3 at = Vec3.atCenterOf(pos);
        float yaw = (float) (Mth.atan2(at.z - bandit.getZ(), at.x - bandit.getX()) * Mth.RAD_TO_DEG) - 90.0F;
        bandit.setYRot(yaw);
        bandit.setYHeadRot(yaw);
        bandit.setYBodyRot(yaw);
        bandit.setXRot((float) (-Mth.atan2(at.y - bandit.getEyeY(), Math.max(0.1, Math.hypot(at.x - bandit.getX(), at.z - bandit.getZ()))) * Mth.RAD_TO_DEG));
        bandit.zza = 0;
        bandit.xxa = 0;
        bandit.setSprinting(false);
        bandit.setJumping(false);
        if (level.getGameTime() % 5 == 0) {
            bandit.swing(InteractionHand.MAIN_HAND, pickaxe.getAttackAnimation(), false);
        }
        if (brain.mined >= 1.0F) {
            level.destroyBlockProgress(crackId, pos, -1);
            level.destroyBlock(pos, false, bandit, 512);
            brain.mines++;
            brain.mined = 0;
            // The next block in the way, if any; else back to the fight.
            brain.mining = this.blocker(bandit, player);
            brain.path = List.of();
            brain.repath = 0;
            if (brain.mining == null) {
                brain.stuck = 0;
                bandit.setItemSlot(EquipmentSlot.MAINHAND, sword(brain));
            }
        } else {
            level.destroyBlockProgress(crackId, pos, (int) (brain.mined * 10.0F));
        }
        return true;
    }

    /**
     * Shield play: up against a charged player who's facing them, down as soon as the player swings;
     * an axe on the raised shield disables it for five seconds (100 ticks), as for a player.
     */
    private void updateShield(ServerLevel level, ServerPlayer player, Mannequin bandit, Brain brain, double distance, boolean engagedNow, float charge) {
        ItemStack shield = bandit.getOffhandItem();
        int damage = shield.getDamageValue();
        if (bandit.isBlocking() && damage > brain.shieldDamage && player.getMainHandItem().is(ItemTags.AXES)) {
            bandit.stopUsingItem();
            brain.shieldFor = 0;
            brain.disabled = 100;
            level.playSound(null, bandit.blockPosition(), SoundEvents.SHIELD_BREAK.value(), SoundSource.HOSTILE, 0.8F, 0.8F + level.getRandom().nextFloat() * 0.4F);
        }
        brain.shieldDamage = damage;
        if (brain.disabled > 0) {
            brain.disabled--;
            return;
        }
        float playerCharge = player.getAttackStrengthScale(0.5F);
        if (bandit.isUsingItem()) {
            brain.shieldFor--;
            // The player swung (charge reset): drop it and punish.
            boolean swung = playerCharge < 0.3F && brain.playerCharge >= 0.9F;
            if (brain.shieldFor <= 0 || swung || distance > 5.0) {
                bandit.stopUsingItem();
                brain.shieldFor = 0;
                if (swung) {
                    brain.reaction = 0;
                }
            }
        } else if (distance < 3.8 && playerCharge > 0.9F && facing(player, bandit) && bandit.getRandom().nextFloat() < (engagedNow ? (charge < 0.7F ? 0.35F : 0.08F) : 0.5F)) {
            // Engaged bandits block mostly while their own sword recharges; waiting ones block freely.
            this.raise(bandit, brain, 10 + bandit.getRandom().nextInt(16));
        }
        brain.playerCharge = playerCharge;
    }

    private static boolean facing(ServerPlayer player, Entity other) {
        Vec3 look = player.getLookAngle();
        Vec3 to = other.position().subtract(player.position());
        Vec3 flat = new Vec3(to.x, 0, to.z).normalize();
        return look.x * flat.x + look.z * flat.z > 0.8;
    }

    private void raise(Mannequin bandit, Brain brain, int ticks) {
        bandit.startUsingItem(InteractionHand.OFF_HAND);
        brain.blocks++;
        brain.shieldFor = ticks;
    }

    /** Distance squared from the bandit's eyes to the nearest point of the player's body. */
    private static double reachSqr(Entity from, Entity to) {
        Vec3 eye = from.getEyePosition();
        AABB box = to.getBoundingBox();
        double x = Mth.clamp(eye.x, box.minX, box.maxX);
        double y = Mth.clamp(eye.y, box.minY, box.maxY);
        double z = Mth.clamp(eye.z, box.minZ, box.maxZ);
        return eye.distanceToSqr(x, y, z);
    }

    /** A sword hit by a player's numbers: charge, crit, Sharpness, sprint knockback. */
    private void attack(ServerLevel level, ServerPlayer player, Mannequin bandit, Brain brain, float charge) {
        ItemStack weapon = bandit.getMainHandItem();
        boolean sprinting = bandit.isSprinting() && charge > 0.9F;
        boolean crit = charge > 0.9F && bandit.fallDistance > 0 && !bandit.onGround() && !bandit.isSprinting() && !bandit.isInWater();
        DamageSource source = level.damageSources().mobAttack(bandit);
        float base = SWORD_DAMAGE * (0.2F + charge * charge * 0.8F);
        if (crit) {
            base *= 1.5F;
        }
        float bonus = EnchantmentHelper.modifyDamage(level, weapon, player, source, base) - base;
        float damage = base + bonus * charge;
        bandit.swing(InteractionHand.MAIN_HAND, weapon.getAttackAnimation(), false);
        brain.sinceSwing = 0;
        brain.critJump = false;
        brain.swings++;
        if (Parry.strike(level, player, bandit, damage)) {
            // Perfect Parry: nothing lands, the attacker staggers and can't block the counter.
            brain.stagger = Parry.STAGGER;
            brain.disabled = Math.max(brain.disabled, Parry.STAGGER + 8);
            return;
        }
        float before = player.getHealth() + player.getAbsorptionAmount();
        boolean hit = player.hurtServer(level, source, damage);
        this.dealt += Math.max(0.0F, before - (player.getHealth() + player.getAbsorptionAmount()));
        if (this.bench) {
            player.setHealth(player.getMaxHealth());
            player.setAbsorptionAmount(0.0F);
        }
        BlockPos at = BlockPos.containing(player.position());
        if (!hit) {
            level.playSound(null, at, SoundEvents.PLAYER_ATTACK_NODAMAGE, SoundSource.HOSTILE, 1.0F, 1.0F);
            return;
        }
        brain.hits++;
        if (crit) {
            brain.crits++;
        }
        float yaw = bandit.getYRot() * Mth.DEG_TO_RAD;
        if (sprinting) {
            // The sprint's extra knockback, then the sprint ends: the w-tap brings it back.
            player.knockback(0.5, Mth.sin(yaw), -Mth.cos(yaw), source, damage);
            bandit.setDeltaMovement(bandit.getDeltaMovement().multiply(0.6, 1.0, 0.6));
            bandit.setSprinting(false);
            brain.wtap = 2;
            level.playSound(null, at, SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.HOSTILE, 1.0F, 1.0F);
        }
        if (crit) {
            level.playSound(null, at, SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.HOSTILE, 1.0F, 1.0F);
            level.sendParticles(ParticleTypes.CRIT, player.getX(), player.getY(0.5), player.getZ(), 12, 0.3, 0.4, 0.3, 0.2);
        } else if (!sprinting) {
            level.playSound(null, at, SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.HOSTILE, 1.0F, 1.0F);
        }
        if (bonus > 0) {
            level.sendParticles(ParticleTypes.ENCHANTED_HIT, player.getX(), player.getY(0.5), player.getZ(), 6, 0.3, 0.4, 0.3, 0.1);
        }
    }

    /** One bandit's state between ticks. */
    private static final class Brain {
        final int id;
        int sinceSwing;
        int wtap;
        boolean critJump;
        boolean jumpNext;
        int strafe;
        int strafeFor;
        int shieldFor;
        int shieldDamage;
        int disabled;
        float playerCharge;
        boolean raisedOnce;
        int reaction;
        int waited;
        int stuck;
        int windup;
        /** Ticks left reeling from a Perfect Parry. */
        int stagger;
        int swings;
        int hits;
        int crits;
        int blocks;
        /** Supplies: four golden apples, eight steak (Mission kit), an unenchanted pickaxe. */
        int gaps = 4;
        int steak = 8;
        /** Eating: what's in the hand (0 none, 1 golden apple, 2 steak). */
        int eating;
        int ate;
        @Nullable BlockPos mining;
        float mined;
        int mines;
        int eats;
        @Nullable ItemStack sword;
        /** The body last seen alive (its gear is what drops). */
        @Nullable Mannequin body;
        @Nullable Vec3 last;
        List<BlockPos> path = List.of();
        int next;
        int repath;
        @Nullable BlockPos goalCell;

        Brain(int id, RandomSource random) {
            this.id = id;
            this.strafe = random.nextBoolean() ? 1 : -1;
        }
    }
}
