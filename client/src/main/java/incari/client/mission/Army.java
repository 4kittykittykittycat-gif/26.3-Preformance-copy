package incari.client.mission;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Law's soldiers, any number of them, fighting as a body. Whoever they're after is ringed: the
 * nearest few press the attack, the rest hold their places behind them in ranks, shields up, spread
 * evenly all the way round, so there's no gap to run through and never a pile. In a hallway, where a
 * ring doesn't fit, the same ranks stand across it. The front changes as men fall or tire.
 *
 * <p>They walk on {@link Ground} and share one {@link Ground.Flow} for each person hunted, so
 * hundreds cost little more than their number. Every rule of a blow (reach, sight, a shield, armour,
 * knockback, falling) is the game's own. Server thread.
 */
final class Army implements CityPerson.Watcher {

    /** How a mission wants them to fight. */
    static final class Orders {
        /** How many press the attack on each person hunted, and the least ticks between one man's blows. */
        int engaged = 4;
        int pace = 16;
        /** A blow's damage before armour. */
        float damage = 8.0F;
        double speed = 0.27;
        /** Open ground: they go straight, with no map of the ways. */
        boolean open;
        /** They come no nearer than this to the player (a scene, or the moment before a fight). */
        double hold;
        /** Rings turn slowly, so the crowd never looks frozen. */
        boolean turning = true;
        /** The share of soldiers after the player rather than an ally, when there are any. */
        double playerShare = 0.45;
    }

    static final class Fighter {
        final CityPerson body;
        final int id;
        final boolean axe;
        @Nullable LivingEntity prey;
        int cooldown;
        int lost;
        /** Off the ground: thrown by a blow, a mace or a blast. */
        boolean air;
        double vy;
        /** The place in the ranks: 0 is the nearest; the spot to stand on, round the prey. */
        int rank;
        double angle;
        double radius = 4;
        /** Told where to stand by a scene, whatever else is going on. */
        @Nullable Vec3 post;
        float postYaw;
        int guardFor;

        Fighter(CityPerson body, int id, boolean axe) {
            this.body = body;
            this.id = id;
            this.axe = axe;
        }
    }

    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};

    final Orders orders = new Orders();
    final Ground ground = new Ground();
    final List<Fighter> men = new ArrayList<>();
    /** Fell so far, whoever did it. */
    int fallen;
    /** Told of each that falls, before its body goes. */
    @Nullable Consumer<Fighter> onFall;
    /** The names and skins they take, one after another: nobody looks like anybody else. */
    private int nextSkin;
    private int nextId;
    private int tick;
    private final List<LivingEntity> hunted = new ArrayList<>();
    private final List<Ground.Flow> flows = new ArrayList<>();
    /** A coarse grid of who stands where, for keeping apart. */
    private static final int GRID = 64;
    private final int[] head = new int[GRID * GRID];
    private int[] next = new int[256];
    long spent;

    Army(int firstSkin) {
        this.nextSkin = firstSkin;
    }

    int standing() {
        return this.men.size();
    }

    /** One more, on this spot. {@code kit}: helmet to boots, sword, axe, shield (any may be empty). */
    @Nullable Fighter add(ServerLevel level, Vec3 at, float yaw, ItemStack[] kit) {
        double floor = this.ground.under(level, Mth.floor(at.x), Mth.floor(at.y + 0.3), Mth.floor(at.z));
        if (Double.isNaN(floor)) {
            return null;
        }
        int skin = this.nextSkin++;
        CityPerson body = new CityPerson(level, CityPerson.Kind.SOLDIER, skin, this);
        Mission.introduce(body, Skins.people(skin));
        body.setCustomName(Component.literal(Skins.name(skin)));
        boolean axe = !kit[5].isEmpty() && this.nextId % 6 == 5;
        for (int slot = 0; slot < 5; slot++) {
            body.setItemSlot(WORN[slot], kit[slot == 4 && axe ? 5 : slot].copy());
        }
        body.setItemSlot(EquipmentSlot.OFFHAND, kit[6].copy());
        body.setPos(at.x, floor, at.z);
        body.setYRot(yaw);
        body.setYHeadRot(yaw);
        body.setYBodyRot(yaw);
        body.setOnGround(true);
        level.addFreshEntity(body);
        Fighter man = new Fighter(body, this.nextId++, axe);
        man.cooldown = 8 + level.getRandom().nextInt(20);
        man.angle = level.getRandom().nextDouble() * Mth.TWO_PI;
        man.rank = 99;
        this.men.add(man);
        return man;
    }

    void clear() {
        this.men.forEach(man -> man.body.discard());
        this.men.clear();
        this.flows.forEach(Ground.Flow::clear);
        this.fallen = 0;
    }

    // The watcher: the player's blows always count.

    @Override
    public boolean struck(CityPerson person, ServerPlayer by) {
        return true;
    }

    @Override
    public void used(CityPerson person, ServerPlayer by) {}

    // Each tick.

    /** Moves and fights. {@code busy}: nobody strikes (a scene is on). Returns how many fell this tick. */
    int tick(ServerLevel level, ServerPlayer player, List<Hero> allies, boolean busy) {
        long began = System.nanoTime();
        this.tick++;
        int fell = 0;
        for (int i = this.men.size() - 1; i >= 0; i--) {
            Fighter man = this.men.get(i);
            if (man.body.isRemoved() || man.body.isDeadOrDying()) {
                this.men.remove(i);
                this.fallen++;
                fell++;
                this.tellOf(man);
                if (this.onFall != null) {
                    this.onFall.accept(man);
                }
            }
        }
        if (this.men.isEmpty()) {
            return fell;
        }
        this.hunted.clear();
        if (!player.isDeadOrDying()) {
            this.hunted.add(player);
        }
        for (Hero ally : allies) {
            if (ally.isAlive() && ally.hunted()) {
                this.hunted.add(ally);
            }
        }
        if (this.hunted.isEmpty()) {
            return fell;
        }
        while (this.flows.size() < this.hunted.size()) {
            this.flows.add(new Ground.Flow(this.ground, 9000));
        }
        if (!this.orders.open) {
            Ground.Flow flow = this.flows.get(this.tick % this.hunted.size());
            flow.tick(level, this.hunted.get(this.tick % this.hunted.size()).blockPosition());
        }
        if (this.tick % 10 == 1) {
            this.muster(player);
        }
        this.lay();
        for (int i = 0; i < this.men.size(); i++) {
            Fighter man = this.men.get(i);
            this.act(level, player, man, i, busy);
        }
        this.spent += System.nanoTime() - began;
        return fell;
    }

    /** The death message: by whom and how. */
    private void tellOf(Fighter man) {
        net.minecraft.world.damagesource.DamageSource source = man.body.getLastDamageSource();
        String who = Skins.name(man.body.index);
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
        Fallen.announce(who, how, by == null ? "" : by.getName().getString(), man.body.position());
    }

    /** Who goes after whom, and everyone's place in the ranks. */
    private void muster(ServerPlayer player) {
        int n = this.hunted.size();
        int[] load = new int[n];
        int[] most = new int[n];
        for (int k = 0; k < n; k++) {
            boolean own = this.hunted.get(k) == player;
            double share = n == 1 ? 1 : own ? this.orders.playerShare : (1 - this.orders.playerShare) / (n - 1);
            most[k] = (int) Math.ceil(this.men.size() * share) + 1;
        }
        List<List<Fighter>> packs = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            packs.add(new ArrayList<>());
        }
        for (Fighter man : this.men) {
            int best = 0;
            double bestCost = Double.MAX_VALUE;
            for (int k = 0; k < n; k++) {
                LivingEntity one = this.hunted.get(k);
                double cost = man.body.distanceTo(one) + (load[k] >= most[k] ? 60 : 0) - (man.prey == one ? 6 : 0);
                if (cost < bestCost) {
                    bestCost = cost;
                    best = k;
                }
            }
            load[best]++;
            man.prey = this.hunted.get(best);
            packs.get(best).add(man);
        }
        for (int k = 0; k < n; k++) {
            LivingEntity one = this.hunted.get(k);
            List<Fighter> pack = packs.get(k);
            pack.sort(Comparator.comparingDouble(man -> man.body.distanceToSqr(one) + (man.rank < this.orders.engaged ? -2 : 0)));
            int from = 0, ring = 0;
            while (from < pack.size()) {
                int places;
                double radius;
                if (ring == 0) {
                    places = this.orders.engaged;
                    radius = 2.3;
                } else {
                    radius = 3.1 + ring * 1.75;
                    places = (int) (Mth.TWO_PI * radius / 1.55);
                }
                int to = Math.min(pack.size(), from + places);
                this.ring(one, pack.subList(from, to), from, Math.max(radius, this.orders.hold + ring * 1.6));
                from = to;
                ring++;
            }
        }
    }

    /** Spreads a ring evenly, each to the place nearest the way it already stands. */
    private void ring(LivingEntity round, List<Fighter> ring, int rank, double radius) {
        Fighter[] order = ring.toArray(new Fighter[0]);
        double[] at = new double[order.length];
        for (int i = 0; i < order.length; i++) {
            at[i] = Math.atan2(order[i].body.getZ() - round.getZ(), order[i].body.getX() - round.getX());
        }
        Integer[] by = new Integer[order.length];
        Arrays.setAll(by, i -> i);
        Arrays.sort(by, Comparator.comparingDouble(i -> at[i]));
        // The turn that asks the least walking of everyone.
        double sx = 0, sz = 0;
        for (int i = 0; i < by.length; i++) {
            double off = at[by[i]] - i * Mth.TWO_PI / by.length;
            sx += Math.cos(off);
            sz += Math.sin(off);
        }
        double turn = Math.atan2(sz, sx) + (this.orders.turning ? 0.05 * ((rank / 7) % 2 == 0 ? 1 : -1) : 0);
        for (int i = 0; i < by.length; i++) {
            Fighter man = order[by[i]];
            man.rank = rank + i;
            man.angle = turn + i * Mth.TWO_PI / by.length;
            man.radius = radius;
        }
    }

    private static int cell(double x, double z) {
        return (Mth.floor(z / 1.5) & GRID - 1) * GRID + (Mth.floor(x / 1.5) & GRID - 1);
    }

    private void lay() {
        Arrays.fill(this.head, -1);
        if (this.next.length < this.men.size()) {
            this.next = new int[this.men.size() * 2];
        }
        for (int i = 0; i < this.men.size(); i++) {
            CityPerson body = this.men.get(i).body;
            int cell = cell(body.getX(), body.getZ());
            this.next[i] = this.head[cell];
            this.head[cell] = i;
        }
    }

    private void act(ServerLevel level, ServerPlayer player, Fighter man, int index, boolean busy) {
        CityPerson body = man.body;
        Vec3 me = body.position();
        // Thrown: flies as anything does, and lands.
        Vec3 thrown = body.getDeltaMovement();
        if (thrown.y > 0.05) {
            man.air = true;
            man.vy = Math.min(thrown.y, 1.4);
            body.setDeltaMovement(thrown.x, 0, thrown.z);
            thrown = body.getDeltaMovement();
        }
        if (man.air) {
            this.fly(level, man, me, thrown);
            return;
        }
        LivingEntity prey = man.prey;
        if (prey == null) {
            return;
        }
        double toPlayer = me.distanceToSqr(player.position());
        // Far off, half as often and twice as far: nobody can tell, and it halves the cost.
        double step = 1;
        if (toPlayer > 42 * 42) {
            if ((this.tick + index & 1) == 0) {
                return;
            }
            step = 2;
        }
        double dx = prey.getX() - me.x, dz = prey.getZ() - me.z;
        double flat = Math.hypot(dx, dz);
        boolean front = man.rank < this.orders.engaged && this.orders.hold == 0;
        Vec3 want;
        double speed = this.orders.speed;
        boolean walking = true;
        Vec3 post = man.post;
        if (post != null) {
            want = new Vec3(post.x - me.x, 0, post.z - me.z);
            speed = 0.2;
        } else {
            boolean level0 = Math.abs(prey.getY() - me.y) < 3.2;
            double goalX = prey.getX() + Math.cos(man.angle) * man.radius - me.x, goalZ = prey.getZ() + Math.sin(man.angle) * man.radius - me.z;
            boolean near = flat < man.radius + 7 && level0;
            Ground.Flow flow = this.orders.open ? null : this.flows.get(Math.max(0, this.hunted.indexOf(prey)));
            boolean placeOpen = near && !Double.isNaN(this.ground.under(level, Mth.floor(me.x + goalX), Mth.floor(prey.getY() + 0.5), Mth.floor(me.z + goalZ)));
            if (this.orders.open || (placeOpen && body.hasLineOfSight(prey))) {
                want = new Vec3(goalX, 0, goalZ);
            } else {
                // Through a hall or round a corner: along the shared map, each rank a little behind the last.
                Vec3 way = flow == null || !flow.ready() ? null : flow.way(me, false);
                double behind = 1.9 + (front ? 0 : 1.6 + (man.rank - this.orders.engaged) / 3 * 1.7);
                if (flat < behind && level0) {
                    want = flat < behind - 1.2 ? new Vec3(-dx, 0, -dz) : Vec3.ZERO;
                    speed = 0.12;
                } else if (way != null) {
                    want = way;
                    man.lost = 0;
                } else {
                    want = new Vec3(dx, 0, dz);
                    man.lost++;
                }
            }
        }
        double length = want.horizontalDistance();
        if (length < (post != null ? 0.15 : 0.45)) {
            walking = false;
        }
        double run = Math.min(speed * step, length);
        if (!front && post == null && flat < man.radius + 3 && length < 3) {
            run = Math.min(run, 0.13 * step); // in the ring: side steps, not a sprint
        }
        double wx = walking ? want.x / length * run : 0, wz = walking ? want.z / length * run : 0;
        // Room between them.
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                for (int j = this.head[cell(me.x + cx * 1.5, me.z + cz * 1.5)]; j >= 0; j = this.next[j]) {
                    if (j == index) {
                        continue;
                    }
                    CityPerson other = this.men.get(j).body;
                    double ox = me.x - other.getX(), oz = me.z - other.getZ();
                    double d2 = ox * ox + oz * oz;
                    if (d2 < 1.3 && d2 > 1.0E-4 && Math.abs(other.getY() - me.y) < 2) {
                        double push = (1.3 - d2) * 0.12 / Math.sqrt(d2);
                        wx += ox * push;
                        wz += oz * push;
                    }
                }
            }
        }
        if (thrown.x * thrown.x + thrown.z * thrown.z > 1.0E-5) {
            wx += thrown.x;
            wz += thrown.z;
            body.setDeltaMovement(thrown.x * 0.6, 0, thrown.z * 0.6);
        }
        double x = me.x, z = me.z;
        int cy = Mth.floor(me.y + 0.55);
        double floor = me.y;
        if (wx * wx + wz * wz > 1.0E-6) {
            floor = this.ground.under(level, Mth.floor(x + wx), cy, Mth.floor(z + wz));
            if (!Double.isNaN(floor)) {
                x += wx;
                z += wz;
            } else {
                floor = this.ground.under(level, Mth.floor(x + wx), cy, Mth.floor(z));
                if (!Double.isNaN(floor)) {
                    x += wx;
                } else {
                    floor = this.ground.under(level, Mth.floor(x), cy, Mth.floor(z + wz));
                    if (!Double.isNaN(floor)) {
                        z += wz;
                    } else {
                        floor = this.ground.under(level, Mth.floor(x), cy, Mth.floor(z));
                        man.lost++;
                    }
                }
            }
        }
        double y = Double.isNaN(floor) ? me.y : Mth.clamp(floor, me.y - 0.6, me.y + 0.45);
        if (x != me.x || y != me.y || z != me.z) {
            body.setPos(x, y, z);
        }
        body.setSprinting(walking && run > 0.2);
        float yaw = post != null && !walking ? man.postYaw : (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
        float turned = Mth.approachDegrees(body.getYRot(), yaw, 30);
        body.setYRot(turned);
        body.setYHeadRot(turned);
        // Shields up in the ranks, down to strike.
        boolean guard = post == null && !front && flat < man.radius + 3 && toPlayer < 30 * 30;
        if (guard != body.isUsingItem() && (guard ? --man.guardFor <= 0 : true)) {
            if (guard) {
                if (body.getOffhandItem().getUseAnimation() == ItemUseAnimation.BLOCK) {
                    body.startUsingItem(InteractionHand.OFF_HAND);
                }
                man.guardFor = 15;
            } else {
                body.stopUsingItem();
            }
        }
        if (--man.cooldown > 0 || busy || !front) {
            return;
        }
        this.strike(level, player, man, prey);
    }

    private void fly(ServerLevel level, Fighter man, Vec3 me, Vec3 thrown) {
        double x = me.x + thrown.x, z = me.z + thrown.z;
        int cy = Mth.floor(me.y + 0.55);
        if (!GridPath.open(level, net.minecraft.core.BlockPos.containing(x, me.y + 0.2, z))) {
            x = me.x;
            z = me.z;
        }
        double y = me.y + man.vy;
        man.vy = (man.vy - 0.08) * 0.98;
        man.body.setDeltaMovement(thrown.x * 0.93, 0, thrown.z * 0.93);
        if (man.vy < 0) {
            for (int down = 0; down < 3; down++) {
                double floor = this.ground.floor(level, Mth.floor(x), Mth.floor(y) - down + 1, Mth.floor(z));
                if (!Double.isNaN(floor) && y <= floor) {
                    y = floor;
                    man.air = false;
                    man.cooldown = Math.max(man.cooldown, 12);
                    break;
                }
            }
        }
        if (cy < level.getMinY() + 2 || man.vy < -3) {
            man.air = false;
        }
        man.body.setPos(x, y, z);
        man.body.setOnGround(!man.air);
    }

    private void strike(ServerLevel level, ServerPlayer player, Fighter man, LivingEntity prey) {
        CityPerson body = man.body;
        double reach = Math.sqrt(prey.getBoundingBox().distanceToSqr(body.getEyePosition()));
        if (reach >= 3.0 || !body.hasLineOfSight(prey)) {
            return;
        }
        RandomSource random = level.getRandom();
        man.cooldown = this.orders.pace + random.nextInt(Math.max(4, this.orders.pace));
        ItemStack weapon = body.getMainHandItem();
        body.swing(InteractionHand.MAIN_HAND, weapon.getAttackAnimation(), false);
        if (prey == player) {
            if (Parry.strike(level, player, body, this.orders.damage)) {
                man.cooldown = 44;
                return;
            }
            if (man.axe && player.isBlocking()) {
                // An axe breaks a guard, as it does for anyone.
                ItemStack shield = player.getUseItem().copy();
                player.stopUsingItem();
                player.getCooldowns().addCooldown(shield, 100);
                level.playSound(null, player.blockPosition(), SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 0.8F, 1.0F);
                return;
            }
        }
        boolean hit = prey.hurtServer(level, level.damageSources().mobAttack(body), this.orders.damage);
        level.playSound(null, body.blockPosition(), hit ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_NODAMAGE,
                SoundSource.HOSTILE, 0.6F, 1.0F);
    }

    // For the allies: what's worth hitting, and what a blast does.

    @Nullable Fighter nearest(Vec3 to, double within) {
        Fighter best = null;
        double bestDistance = within * within;
        for (Fighter man : this.men) {
            double d = man.body.position().distanceToSqr(to);
            if (d < bestDistance && man.body.isAlive()) {
                bestDistance = d;
                best = man;
            }
        }
        return best;
    }

    /** The one with the most of the others close by it, within reach of a place. */
    @Nullable Fighter thickest(Vec3 to, double least, double within) {
        Fighter best = null;
        double bestScore = 0;
        int step = Math.max(1, this.men.size() / 40);
        for (int i = this.tick % step; i < this.men.size(); i += step) {
            Fighter man = this.men.get(i);
            double d = man.body.position().distanceTo(to);
            if (d < least || d > within || !man.body.isAlive()) {
                continue;
            }
            int about = 0;
            for (Fighter other : this.men) {
                if (other.body.distanceToSqr(man.body) < 12) {
                    about++;
                }
            }
            double score = about - d * 0.05;
            if (score > bestScore) {
                bestScore = score;
                best = man;
            }
        }
        return best;
    }

    /** A blast among them: those close by are killed or hurt, the rest thrown. Returns how many it killed. */
    int blast(ServerLevel level, Vec3 at, double radius, float power, @Nullable LivingEntity by, int most) {
        int killed = 0;
        for (Fighter man : List.copyOf(this.men)) {
            double d = man.body.position().distanceTo(at);
            if (d > radius) {
                continue;
            }
            double near = 1 - d / radius;
            Vec3 away = man.body.position().subtract(at);
            double length = Math.max(0.3, away.horizontalDistance());
            man.body.setDeltaMovement(away.x / length * near * 0.9, 0.35 + near * 0.55, away.z / length * near * 0.9);
            if (killed < most) {
                man.body.damageCooldownTime = 0;
                man.body.hurtServer(level, level.damageSources().explosion(null, by), (float) (power * (0.35 + near)));
                if (man.body.isDeadOrDying()) {
                    killed++;
                }
            }
        }
        return killed;
    }

    /** Sends any that have lost their way, or been left behind, round again to a place near the hunt. */
    void regroup(ServerLevel level, java.util.function.Supplier<@Nullable Vec3> places, double far) {
        for (Fighter man : this.men) {
            LivingEntity prey = man.prey;
            if (prey != null && man.post == null && (man.lost > 60 || man.body.distanceTo(prey) > far)) {
                Vec3 at = places.get();
                if (at != null) {
                    double floor = this.ground.under(level, Mth.floor(at.x), Mth.floor(at.y + 0.3), Mth.floor(at.z));
                    if (!Double.isNaN(floor)) {
                        man.body.teleportTo(at.x, floor, at.z);
                        man.lost = 0;
                    }
                }
            }
        }
    }
}
