package incari.client.mission;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ShortOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Capital City's people. {@link #PEOPLE} passers-by, twenty of them in diamond and ten in iron, walk
 * and run between the street points round the player: one who falls too far behind is taken away
 * and comes back further up the street, so the city is always busy and never more than this many
 * are out. They follow lines already checked to be clear, which costs next to nothing.
 *
 * <p>When the Law comes ({@link #callLaw}), {@link #SOLDIERS} soldiers run in from the streets
 * around. All of them share one map of the ways to the player, worked out a little each tick, so
 * fifty cost what one would. Server thread.
 */
final class Crowd {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int PEOPLE = 80;
    static final int SOLDIERS = 50;
    private static final int DIAMOND = 20;
    private static final int IRON = 10;
    /** How far out people are, in blocks. */
    private static final double NEAR = 26, FAR = 74, GONE = 86;
    private static final double GROUND = 41.0;

    private static final String[] FIRST = {
        "Milo", "June", "Otis", "Wren", "Theo", "Ivy", "Hugo", "Nell", "Remy", "Opal", "Felix", "Dara", "Silas", "Maeve", "Arlo", "Tess",
        "Jonas", "Cleo", "Rufus", "Lena", "Ezra", "Pia", "Gus", "Nora", "Ansel", "Faye", "Levi", "Zara", "Omar", "Beck", "Rosa", "Kit",
    };
    private static final String[] LAST = {
        "Bakes", "_mines", "Digs", "Builds", "77", "Farms", "_xo", "Plays", "42", "Rides", "_irl", "Jumps", "Naps", "09", "Fishes", "Trades",
    };

    /** Someone walking the streets. */
    private static final class Walker {
        final int id;
        final String name;
        final ItemStack[] worn = new ItemStack[5];
        @Nullable CityPerson body;
        int from, to;
        double along, length;
        double speed;
        double lane;
        int pause;
        int scared;
        int backAt;

        Walker(int id, String name) {
            this.id = id;
            this.name = name;
            java.util.Arrays.fill(this.worn, ItemStack.EMPTY);
        }
    }

    private static final class Soldier {
        final int id;
        final CityPerson body;
        final boolean axe;
        int cooldown;
        int lost;
        double lane;

        Soldier(int id, CityPerson body, boolean axe) {
            this.id = id;
            this.body = body;
            this.axe = axe;
        }
    }

    private final CityMap map;
    private final CityPerson.Watcher watcher;
    private final Walker[] walkers = new Walker[PEOPLE];
    private final List<Soldier> soldiers = new ArrayList<>();
    private int toCome;
    private int fallen;
    private int nextSoldier;
    private int tick;
    /** Time spent here lately, for the log. */
    private long spent;
    private boolean dressed;
    private final ItemStack[] lawKit = new ItemStack[7];
    /** Whether a cell can be stood in (the city never changes): 1 yes, 2 no. */
    private final Long2ByteOpenHashMap cells = new Long2ByteOpenHashMap();
    private Long2ShortOpenHashMap field = new Long2ShortOpenHashMap();
    private @Nullable Long2ShortOpenHashMap making;
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();

    Crowd(CityMap map, CityPerson.Watcher watcher) {
        this.map = map;
        this.watcher = watcher;
        this.field.defaultReturnValue(Short.MAX_VALUE);
    }

    // Who they are.

    private void dress(ServerLevel level) {
        this.dressed = true;
        RandomSource random = RandomSource.create(41);
        HolderLookup.RegistryLookup<Enchantment> enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        Item[][] sets = {
            {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.DIAMOND_SWORD},
            {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS, Items.IRON_SWORD},
        };
        Item[] carried = {Items.BREAD, Items.APPLE, Items.BOOK, Items.IRON_PICKAXE, Items.POPPY, Items.COD, Items.LANTERN, Items.COOKIE};
        for (int i = 0; i < PEOPLE; i++) {
            Walker walker = new Walker(i, FIRST[(i * 5 + 3) % FIRST.length] + LAST[(i * 7 + i / 32) % LAST.length]);
            Item[] set = i < DIAMOND ? sets[0] : i < DIAMOND + IRON ? sets[1] : null;
            if (set != null) {
                for (int piece = 0; piece < 5; piece++) {
                    ItemStack stack = new ItemStack(set[piece]);
                    if (piece == 4) {
                        enchant(stack, enchantments, Enchantments.SHARPNESS, random.nextInt(6));
                        enchant(stack, enchantments, random.nextBoolean() ? Enchantments.FIRE_ASPECT : Enchantments.KNOCKBACK, random.nextInt(3));
                    } else {
                        enchant(stack, enchantments, random.nextInt(4) == 0 ? Enchantments.PROJECTILE_PROTECTION : Enchantments.PROTECTION, random.nextInt(5));
                    }
                    enchant(stack, enchantments, Enchantments.UNBREAKING, random.nextInt(4));
                    if (random.nextInt(4) == 0) {
                        enchant(stack, enchantments, Enchantments.MENDING, 1);
                    }
                    walker.worn[piece] = stack;
                }
            } else if (random.nextInt(3) == 0) {
                walker.worn[4] = new ItemStack(carried[random.nextInt(carried.length)]);
            }
            this.walkers[i] = walker;
        }
        Item[] law = {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.NETHERITE_SWORD, Items.DIAMOND_AXE};
        for (int i = 0; i < law.length; i++) {
            this.lawKit[i] = new ItemStack(law[i]);
            enchant(this.lawKit[i], enchantments, i < 4 ? Enchantments.PROTECTION : Enchantments.SHARPNESS, i < 4 ? 3 : 5);
        }
    }

    private static void enchant(ItemStack stack, HolderLookup.RegistryLookup<Enchantment> enchantments,
            net.minecraft.resources.ResourceKey<Enchantment> key, int power) {
        if (power > 0) {
            Holder<Enchantment> enchantment = enchantments.getOrThrow(key);
            stack.enchant(enchantment, Math.min(power, enchantment.value().getMaxLevel()));
        }
    }

    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};

    // Each tick.

    /** The whole city's tick; returns how many soldiers fell. */
    int tick(ServerLevel level, ServerPlayer player, boolean busy) {
        this.tick++;
        long began = System.nanoTime();
        if (!this.dressed) {
            this.dress(level);
        }
        boolean law = this.lawOut();
        int coming = 2;
        for (Walker walker : this.walkers) {
            CityPerson body = walker.body;
            if (body == null) {
                // While the Law is out the streets empty.
                if (!law && coming > 0 && this.tick >= walker.backAt && this.appear(level, player, walker, this.tick < 200)) {
                    coming--;
                }
                continue;
            }
            if (body.isRemoved() || body.isDeadOrDying()) {
                if (body.isRemoved()) {
                    walker.body = null;
                    walker.backAt = this.tick + 400;
                }
                continue;
            }
            double away = Math.hypot(body.getX() - player.getX(), body.getZ() - player.getZ());
            if (away > GONE || (law && away > 40)) {
                body.discard();
                walker.body = null;
                walker.backAt = this.tick + 5;
                continue;
            }
            this.walk(level, player, walker, body, law, away);
        }
        int before = this.fallen;
        if (law) {
            this.lawTick(level, player, busy);
        }
        this.spent += System.nanoTime() - began;
        if (this.tick % 100 == 0) {
            LOGGER.info("[Unstable] City: {} people out, {} ms a tick, {} soldiers out, {} to come, {} cells known, player {} {} {} hp {}",
                    this.out(), Math.round(this.spent / 1.0E6) / 100.0, this.soldiers.size(), this.toCome, this.cells.size(),
                    Math.round(player.getX()), Math.round(player.getY()), Math.round(player.getZ()), Math.round(player.getHealth()));
            this.spent = 0;
        }
        return this.fallen - before;
    }

    int out() {
        int out = 0;
        for (Walker walker : this.walkers) {
            if (walker != null && walker.body != null) {
                out++;
            }
        }
        return out;
    }

    /** Puts someone on the street out of sight's way: ahead or behind, never right beside the player. */
    private boolean appear(ServerLevel level, ServerPlayer player, Walker walker, boolean first) {
        int node = this.point(level, player, first ? 9 : NEAR, FAR, !first);
        if (node < 0 || this.map.links[node].length == 0) {
            return false;
        }
        CityPerson body = new CityPerson(level, CityPerson.Kind.CITIZEN, walker.id, this.watcher);
        Mission.introduce(body, "citizen_" + walker.id);
        body.setCustomName(Component.literal(walker.name));
        for (int i = 0; i < 5; i++) {
            body.setItemSlot(WORN[i], walker.worn[i].copy());
        }
        RandomSource random = level.getRandom();
        walker.from = node;
        walker.to = this.map.links[node][random.nextInt(this.map.links[node].length)];
        walker.along = 0;
        walker.lane = (random.nextDouble() - 0.5) * 1.6;
        // Half of them are in a hurry.
        walker.speed = random.nextInt(2) == 0 ? 0.11 + random.nextDouble() * 0.04 : 0.21 + random.nextDouble() * 0.06;
        walker.pause = 0;
        walker.scared = 0;
        walker.length = this.length(walker);
        this.place(walker, body, 1.0F);
        level.addFreshEntity(body);
        walker.body = body;
        return true;
    }

    /** A random street point in a ring round the player whose ground is loaded, or -1. */
    private int point(ServerLevel level, ServerPlayer player, double near, double far, boolean hidden) {
        RandomSource random = level.getRandom();
        Vec3 look = player.getLookAngle();
        for (int i = 0; i < 60; i++) {
            // The points lie row by row: guess the row, then look about.
            int node = random.nextInt(this.map.streetX.length);
            double wantX = player.getX() + (random.nextDouble() - 0.5) * 2 * far, wantZ = player.getZ() + (random.nextDouble() - 0.5) * 2 * far;
            node = this.nearest(wantX, wantZ, node);
            double dx = this.map.streetX[node] + 0.5 - player.getX(), dz = this.map.streetZ[node] + 0.5 - player.getZ();
            double d = Math.hypot(dx, dz);
            if (d < near || d > far) {
                continue;
            }
            if (hidden && d < 52 && dx * look.x + dz * look.z > 0) {
                continue; // in front of the player and close: they'd be seen appearing
            }
            if (level.isPositionEntityTicking(new BlockPos(this.map.streetX[node], 41, this.map.streetZ[node]))) {
                return node;
            }
        }
        return -1;
    }

    private int @Nullable [] gridStart;
    private int[] gridNodes = new int[0];
    private static final int GRID = 48, SPAN = 24;

    /** The street point nearest a place, by a coarse grid (or any point when the place has none near). */
    private int nearest(double x, double z, int otherwise) {
        int[] start = this.gridStart;
        if (start == null) {
            start = new int[GRID * GRID + 1];
            int[] cell = new int[this.map.streetX.length];
            for (int i = 0; i < cell.length; i++) {
                cell[i] = gridCell(this.map.streetX[i], this.map.streetZ[i]);
                start[cell[i] + 1]++;
            }
            for (int i = 0; i < GRID * GRID; i++) {
                start[i + 1] += start[i];
            }
            int[] fill = start.clone();
            this.gridNodes = new int[cell.length];
            for (int i = 0; i < cell.length; i++) {
                this.gridNodes[fill[cell[i]]++] = i;
            }
            this.gridStart = start;
        }
        int cell = gridCell(Mth.floor(x), Mth.floor(z));
        int best = otherwise;
        double bestDistance = Double.MAX_VALUE;
        for (int i = start[cell]; i < start[cell + 1]; i++) {
            int node = this.gridNodes[i];
            double d = Math.hypot(this.map.streetX[node] - x, this.map.streetZ[node] - z);
            if (d < bestDistance) {
                bestDistance = d;
                best = node;
            }
        }
        return best;
    }

    private static int gridCell(int x, int z) {
        int gx = Mth.clamp((x - CityMap.CITY) / SPAN, 0, GRID - 1), gz = Mth.clamp((z - CityMap.CITY) / SPAN, 0, GRID - 1);
        return gz * GRID + gx;
    }

    private double length(Walker walker) {
        return Math.max(0.5, Math.hypot(this.map.streetX[walker.to] - this.map.streetX[walker.from], this.map.streetZ[walker.to] - this.map.streetZ[walker.from]));
    }

    private void walk(ServerLevel level, ServerPlayer player, Walker walker, CityPerson body, boolean law, double away) {
        RandomSource random = level.getRandom();
        if (walker.scared > 0) {
            walker.scared--;
        }
        boolean afraid = walker.scared > 0 || law;
        if (walker.pause > 0 && !afraid) {
            walker.pause--;
            if (away < 6) {
                face(body, player.getX() - body.getX(), player.getZ() - body.getZ(), 12);
            }
            return;
        }
        walker.along += afraid ? 0.29 : walker.speed;
        body.setSprinting(afraid || walker.speed > 0.2);
        while (walker.along >= walker.length) {
            walker.along -= walker.length;
            int came = walker.from;
            walker.from = walker.to;
            int[] ways = this.map.links[walker.from];
            // On roughly the way they were going; away from the player when afraid.
            double hx = this.map.streetX[walker.from] - this.map.streetX[came], hz = this.map.streetZ[walker.from] - this.map.streetZ[came];
            if (afraid) {
                hx = body.getX() - player.getX();
                hz = body.getZ() - player.getZ();
            }
            double heading = Math.max(0.01, Math.hypot(hx, hz));
            int best = came;
            double bestScore = -9;
            for (int way : ways) {
                double wx = this.map.streetX[way] - this.map.streetX[walker.from], wz = this.map.streetZ[way] - this.map.streetZ[walker.from];
                double score = (wx * hx + wz * hz) / Math.max(0.01, Math.hypot(wx, wz)) / heading + random.nextDouble() * (afraid ? 0.3 : 0.55) - (way == came ? 1 : 0);
                if (score > bestScore) {
                    bestScore = score;
                    best = way;
                }
            }
            walker.to = best;
            walker.length = this.length(walker);
            if (!afraid && random.nextInt(26) == 0) {
                walker.pause = 30 + random.nextInt(90);
            }
        }
        this.place(walker, body, 0.35F);
        if (away < 5 && !afraid) {
            // A glance at the player going by.
            float yaw = (float) (Mth.atan2(player.getZ() - body.getZ(), player.getX() - body.getX()) * Mth.RAD_TO_DEG) - 90.0F;
            body.setYHeadRot(body.getYRot() + Mth.clamp(Mth.wrapDegrees(yaw - body.getYRot()), -65, 65));
        }
    }

    private void place(Walker walker, CityPerson body, float ease) {
        double t = walker.along / walker.length;
        double ax = this.map.streetX[walker.from] + 0.5, az = this.map.streetZ[walker.from] + 0.5;
        double dx = this.map.streetX[walker.to] + 0.5 - ax, dz = this.map.streetZ[walker.to] + 0.5 - az;
        double nx = -dz / walker.length * walker.lane, nz = dx / walker.length * walker.lane;
        double x = ax + dx * t + nx, z = az + dz * t + nz;
        if (ease < 1) {
            // Corners are rounded: the lane swings over a few steps.
            x = Mth.lerp(ease, body.getX(), x);
            z = Mth.lerp(ease, body.getZ(), z);
        }
        double mx = x - body.getX(), mz = z - body.getZ();
        body.setPos(x, GROUND, z);
        body.setOnGround(true);
        if (ease >= 1) {
            face(body, dx, dz, 360);
        } else if (mx * mx + mz * mz > 1.0E-4) {
            face(body, mx, mz, 18);
        }
    }

    private static void face(CityPerson body, double dx, double dz, float most) {
        float want = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
        float yaw = Mth.approachDegrees(body.getYRot(), want, most);
        body.setYRot(yaw);
        body.setYHeadRot(yaw);
    }

    /** Someone was struck: they and whoever stands near run. */
    void scare(CityPerson near) {
        for (Walker walker : this.walkers) {
            CityPerson body = walker == null ? null : walker.body;
            if (body != null && body.distanceToSqr(near) < 14 * 14) {
                walker.scared = 160;
            }
        }
    }

    @Nullable CityPerson anyone(Vec3 near) {
        CityPerson best = null;
        for (Walker walker : this.walkers) {
            CityPerson body = walker == null ? null : walker.body;
            if (body != null && body.isAlive() && (best == null || body.distanceToSqr(near) < best.distanceToSqr(near))) {
                best = body;
            }
        }
        return best;
    }

    // The Law.

    boolean lawOut() {
        return this.toCome > 0 || !this.soldiers.isEmpty();
    }

    int standing() {
        return this.toCome + this.soldiers.size();
    }

    void callLaw() {
        if (!this.lawOut()) {
            this.toCome = SOLDIERS;
            this.nextSoldier = 0;
        }
    }

    void sendLawAway() {
        this.toCome = 0;
        this.soldiers.forEach(soldier -> soldier.body.discard());
        this.soldiers.clear();
        this.field.clear();
        this.making = null;
        this.queue.clear();
    }

    /** Everyone goes (leaving the city). */
    void clear() {
        this.sendLawAway();
        for (Walker walker : this.walkers) {
            if (walker != null && walker.body != null) {
                walker.body.discard();
                walker.body = null;
            }
        }
    }

    private void lawTick(ServerLevel level, ServerPlayer player, boolean busy) {
        // Three a tick, so the arrival costs no frame.
        for (int i = 0; i < 3 && this.toCome > 0; i++) {
            int node = this.point(level, player, 20, 46, false);
            if (node < 0) {
                node = this.point(level, player, 8, 60, false);
            }
            if (node < 0) {
                break;
            }
            int id = this.nextSoldier++;
            CityPerson body = new CityPerson(level, CityPerson.Kind.SOLDIER, id, this.watcher);
            Mission.introduce(body, "law_soldier");
            body.setCustomName(Component.literal("Law Soldier"));
            boolean axe = id % 5 == 4;
            for (int slot = 0; slot < 5; slot++) {
                body.setItemSlot(WORN[slot], this.lawKit[slot == 4 && axe ? 5 : slot].copy());
            }
            body.setItemSlot(EquipmentSlot.OFFHAND, MissionKit.shield(body));
            RandomSource random = level.getRandom();
            body.setPos(this.map.streetX[node] + 0.5 + random.nextDouble() - 0.5, GROUND, this.map.streetZ[node] + 0.5 + random.nextDouble() - 0.5);
            level.addFreshEntity(body);
            Soldier soldier = new Soldier(id, body, axe);
            soldier.cooldown = 10 + random.nextInt(15);
            soldier.lane = random.nextDouble() * Math.PI * 2;
            this.soldiers.add(soldier);
            this.toCome--;
        }
        this.spread(level, player);
        for (int i = this.soldiers.size() - 1; i >= 0; i--) {
            Soldier soldier = this.soldiers.get(i);
            if (soldier.body.isRemoved() || soldier.body.isDeadOrDying()) {
                this.soldiers.remove(i);
                this.fallen++;
                continue;
            }
            this.march(level, player, soldier, busy);
        }
    }

    /** A cell's floor height, or NaN where nobody can stand. */
    private double floor(ServerLevel level, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        byte known = this.cells.get(key);
        BlockPos pos = new BlockPos(x, y, z);
        if (known == 0) {
            known = (byte) (level.isLoaded(pos) && GridPath.standable(level, pos) ? 1 : 2);
            if (level.isLoaded(pos)) {
                if (this.cells.size() > 120_000) {
                    this.cells.clear();
                }
                this.cells.put(key, known);
            }
        }
        if (known == 2) {
            return Double.NaN;
        }
        BlockPos below = pos.below();
        VoxelShape shape = level.getBlockState(below).getCollisionShape(level, below);
        return shape.isEmpty() ? y : y - 1 + shape.max(Direction.Axis.Y);
    }

    private boolean stands(ServerLevel level, int x, int y, int z) {
        return !Double.isNaN(this.floor(level, x, y, z));
    }

    /** The shared map: how many steps each cell is from the player, made a slice a tick and then swapped in. */
    private void spread(ServerLevel level, ServerPlayer player) {
        Long2ShortOpenHashMap next = this.making;
        if (next == null) {
            if (this.tick % 8 != 0) {
                return;
            }
            BlockPos at = GridPath.ground(level, player.blockPosition());
            if (at == null) {
                return;
            }
            next = new Long2ShortOpenHashMap(6000);
            next.defaultReturnValue(Short.MAX_VALUE);
            this.queue.clear();
            this.queue.enqueue(at.asLong());
            next.put(at.asLong(), (short) 0);
            this.making = next;
        }
        for (int budget = 700; budget > 0; budget--) {
            if (this.queue.isEmpty() || next.size() > 7000) {
                this.field = next;
                this.making = null;
                return;
            }
            long key = this.queue.dequeueLong();
            int x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);
            short steps = (short) (next.get(key) + 1);
            for (int way = 0; way < 4; way++) {
                int nx = x + (way == 0 ? 1 : way == 1 ? -1 : 0), nz = z + (way == 2 ? 1 : way == 3 ? -1 : 0);
                // From there to here: a step up of one, or a drop of three, at most.
                for (int ny = y - 1; ny <= y + 3; ny++) {
                    long to = BlockPos.asLong(nx, ny, nz);
                    if (!next.containsKey(to) && this.stands(level, nx, ny, nz)) {
                        next.put(to, steps);
                        this.queue.enqueue(to);
                    }
                }
            }
        }
    }

    private void march(ServerLevel level, ServerPlayer player, Soldier soldier, boolean busy) {
        CityPerson body = soldier.body;
        Vec3 me = body.position();
        double dx = player.getX() - me.x, dz = player.getZ() - me.z;
        double flat = Math.hypot(dx, dz);
        int cx = Mth.floor(me.x), cy = Mth.floor(me.y + 0.55), cz = Mth.floor(me.z);
        double wx = 0, wz = 0;
        boolean close = flat < 2.4 && Math.abs(player.getY() - me.y) < 2.5;
        if (!close) {
            short best = this.field.isEmpty() ? Short.MAX_VALUE : this.steps(cx, cy, cz);
            double bestX = 0, bestZ = 0;
            short here = best;
            for (int way = 0; way < 8; way++) {
                int ox = way < 2 ? (way == 0 ? 1 : -1) : way < 4 ? 0 : (way & 1) == 0 ? 1 : -1;
                int oz = way < 2 ? 0 : way < 4 ? (way == 2 ? 1 : -1) : way < 6 ? 1 : -1;
                if (ox != 0 && oz != 0 && (this.steps(cx + ox, cy, cz) == Short.MAX_VALUE || this.steps(cx, cy, cz + oz) == Short.MAX_VALUE)) {
                    continue; // no cutting corners
                }
                short steps = this.steps(cx + ox, cy, cz + oz);
                if (steps < best) {
                    best = steps;
                    bestX = cx + ox + 0.5 - me.x;
                    bestZ = cz + oz + 0.5 - me.z;
                }
            }
            if (best < here || (best != Short.MAX_VALUE && here == Short.MAX_VALUE)) {
                wx = bestX;
                wz = bestZ;
                soldier.lost = 0;
            } else {
                wx = dx;
                wz = dz;
                soldier.lost++;
            }
            if (flat < 7 && best != Short.MAX_VALUE) {
                // Closing in: straight at the player, each from a side of its own.
                wx += dx * 0.5;
                wz += dz * 0.5;
            }
        } else if (flat < 1.5) {
            wx = -dx;
            wz = -dz;
        }
        double length = Math.hypot(wx, wz);
        double speed = close ? 0.08 : 0.285;
        if (length > 0.01) {
            wx = wx / length * speed;
            wz = wz / length * speed;
        }
        // Room between them.
        for (Soldier other : this.soldiers) {
            if (other != soldier) {
                double ox = me.x - other.body.getX(), oz = me.z - other.body.getZ();
                double d2 = ox * ox + oz * oz;
                if (d2 < 0.9 && d2 > 1.0E-4) {
                    double push = (0.9 - d2) * 0.14 / Math.sqrt(d2);
                    wx += ox * push;
                    wz += oz * push;
                }
            }
        }
        // A blow's knockback fades over a few ticks.
        Vec3 thrown = body.getDeltaMovement();
        wx += thrown.x;
        wz += thrown.z;
        body.setDeltaMovement(thrown.x * 0.6, 0, thrown.z * 0.6);
        double x = me.x, z = me.z, floor = this.under(level, cx, cy, cz);
        double nextFloor = this.under(level, Mth.floor(x + wx), cy, Mth.floor(z + wz));
        if (!Double.isNaN(nextFloor)) {
            x += wx;
            z += wz;
            floor = nextFloor;
        } else if (!Double.isNaN(this.under(level, Mth.floor(x + wx), cy, cz))) {
            x += wx;
            floor = this.under(level, Mth.floor(x), cy, cz);
        } else if (!Double.isNaN(this.under(level, cx, cy, Mth.floor(z + wz)))) {
            z += wz;
            floor = this.under(level, cx, cy, Mth.floor(z));
        }
        double y = Double.isNaN(floor) ? me.y : Mth.clamp(floor, me.y - 0.6, me.y + 0.42);
        body.setPos(x, y, z);
        body.setOnGround(true);
        body.setSprinting(!close);
        face(body, dx, dz, 45);
        if (soldier.lost > 60 || flat > 64) {
            // Cut off, or outrun: round again by another street.
            int node = this.point(level, player, 18, 40, false);
            if (node >= 0) {
                body.teleportTo(this.map.streetX[node] + 0.5, GROUND, this.map.streetZ[node] + 0.5);
                soldier.lost = 0;
            }
        }
        if (--soldier.cooldown > 0 || busy || player.isDeadOrDying()) {
            return;
        }
        double reach = Math.sqrt(player.getBoundingBox().distanceToSqr(body.getEyePosition()));
        if (reach < 3.0 && body.hasLineOfSight(player)) {
            soldier.cooldown = 12 + level.getRandom().nextInt(10);
            ItemStack weapon = body.getMainHandItem();
            body.swing(InteractionHand.MAIN_HAND, weapon.getAttackAnimation(), false);
            if (Parry.strike(level, player, body, 11.0F)) {
                soldier.cooldown = 40;
                return;
            }
            if (soldier.axe && player.isBlocking()) {
                // An axe breaks a guard, as it does for anyone.
                ItemStack shield = player.getUseItem().copy();
                player.stopUsingItem();
                player.getCooldowns().addCooldown(shield, 100);
                level.playSound(null, player.blockPosition(), SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 0.8F, 1.0F);
                return;
            }
            boolean hit = player.hurtServer(level, level.damageSources().mobAttack(body), 11.0F);
            level.playSound(null, body.blockPosition(), hit ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_NODAMAGE,
                    SoundSource.HOSTILE, 0.7F, 1.0F);
        }
    }

    /** Steps to the player from a column near this height. */
    private short steps(int x, int y, int z) {
        for (int dy : new int[] {0, 1, -1, -2, -3}) {
            short steps = this.field.get(BlockPos.asLong(x, y + dy, z));
            if (steps != Short.MAX_VALUE) {
                return steps;
            }
        }
        return Short.MAX_VALUE;
    }

    /** The floor in a column within a step up or three down, or NaN. */
    private double under(ServerLevel level, int x, int y, int z) {
        for (int dy : new int[] {0, 1, -1, -2, -3}) {
            double floor = this.floor(level, x, y + dy, z);
            if (!Double.isNaN(floor)) {
                return floor;
            }
        }
        return Double.NaN;
    }
}
