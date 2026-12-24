package incari.client.mission;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Capital City's people. {@link #PEOPLE} passers-by, half of them in some kind of armour, walk and run
 * between the street points round the player: one who falls too far behind is taken away and comes
 * back further up the street, so the city is always busy and never more than this many are out. They
 * follow lines already checked to be clear, which costs next to nothing. Server thread.
 */
final class Crowd {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int PEOPLE = 120;
    /** How many wear each kind: netherite, diamond, iron, gold, chain, leather. */
    private static final int[] WEARING = {5, 24, 14, 5, 8, 10};
    /** How far out people are, in blocks. */
    private static final double NEAR = 26, FAR = 74, GONE = 86;
    private static final double GROUND = 41.0;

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

    private final CityMap map;
    private final CityPerson.Watcher watcher;
    private final Walker[] walkers = new Walker[PEOPLE];
    private int tick;
    /** Time spent here lately, for the log. */
    private long spent;
    private boolean dressed;
    Crowd(CityMap map, CityPerson.Watcher watcher) {
        this.map = map;
        this.watcher = watcher;
    }

    // Who they are.

    private void dress(ServerLevel level) {
        this.dressed = true;
        RandomSource random = RandomSource.create(41);
        HolderLookup.RegistryLookup<Enchantment> enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        String[] kinds = {"NETHERITE", "DIAMOND", "IRON", "GOLDEN", "CHAINMAIL", "LEATHER"};
        String[] weapons = {"NETHERITE", "DIAMOND", "IRON", "GOLDEN", "STONE", "WOODEN"};
        Item[] carried = {Items.BREAD, Items.APPLE, Items.BOOK, Items.IRON_PICKAXE, Items.POPPY, Items.COD, Items.LANTERN, Items.COOKIE};
        for (int i = 0; i < PEOPLE; i++) {
            Walker walker = new Walker(i, Skins.name(i));
            // Mixed through the crowd, so any street has some of each.
            int kind = 0, at = i * 47 % PEOPLE;
            while (kind < WEARING.length && at >= WEARING[kind]) {
                at -= WEARING[kind++];
            }
            Item[] set = null;
            if (kind < WEARING.length) {
                set = new Item[] {piece(kinds[kind], "HELMET"), piece(kinds[kind], "CHESTPLATE"), piece(kinds[kind], "LEGGINGS"), piece(kinds[kind], "BOOTS"),
                        piece(weapons[kind], random.nextInt(4) == 0 ? "AXE" : "SWORD")};
            }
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
                    if (piece < 4 && random.nextInt(5) == 0) {
                        continue; // not everyone wears the whole set
                    }
                    walker.worn[piece] = stack;
                }
            } else if (random.nextInt(3) == 0) {
                walker.worn[4] = new ItemStack(carried[random.nextInt(carried.length)]);
            }
            this.walkers[i] = walker;
        }
    }

    private static Item piece(String kind, String what) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace((kind + "_" + what).toLowerCase(java.util.Locale.ROOT)));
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

    /** Everyone's tick; while the Law's out ({@code law}) the streets empty. */
    void tick(ServerLevel level, ServerPlayer player, boolean law) {
        this.tick++;
        long began = System.nanoTime();
        if (!this.dressed) {
            this.dress(level);
        }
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
        this.spent += System.nanoTime() - began;
        if (this.tick % 100 == 0) {
            LOGGER.info("[Unstable] City: {} people out, {} ms a tick, player {} {} {} hp {}", this.out(), Math.round(this.spent / 1.0E6) / 100.0,
                    Math.round(player.getX()), Math.round(player.getY()), Math.round(player.getZ()), Math.round(player.getHealth()));
            this.spent = 0;
        }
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
        Mission.introduce(body, Skins.people(walker.id));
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

    /** Whether anyone but them stands within so many blocks. */
    boolean seenBy(CityPerson struck, Vec3 near, double within) {
        for (Walker walker : this.walkers) {
            CityPerson body = walker == null ? null : walker.body;
            if (body != null && body != struck && body.isAlive() && body.position().distanceTo(near) < within) {
                return true;
            }
        }
        return false;
    }

    /** A street point for the Law to come in by, or null. */
    @Nullable Vec3 street(ServerLevel level, ServerPlayer player, double near, double far) {
        int node = this.point(level, player, near, far, false);
        return node < 0 ? null : new Vec3(this.map.streetX[node] + 0.5, GROUND, this.map.streetZ[node] + 0.5);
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

    /** Everyone goes (leaving the city). */
    void clear() {
        for (Walker walker : this.walkers) {
            if (walker != null && walker.body != null) {
                walker.body.discard();
                walker.body = null;
            }
        }
    }
}
