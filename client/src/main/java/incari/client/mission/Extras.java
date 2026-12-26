package incari.client.mission;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The part of an army that's too far off to touch: soldiers who are a few numbers each instead of an
 * entity, so hundreds cost the server next to nothing. They keep the same ranks, run over the same
 * ground, are thrown and killed by the same blasts, and fall down when they die. {@link Army}
 * makes one a real fighter as soon as anybody could reach it, and the client draws them
 * ({@link Throng}). Server thread.
 */
final class Extras {

    static final int MOST = 8192 + 512;
    /** Ticks lying down before one's gone. */
    static final int DYING = 22;
    /** Ticks between what's sent: fewer times a second when there are more than ever before to tell of. */
    static final int EVERY = 4;
    private static final int MANY = 4600;
    static final int BYTES = 12;

    int every() {
        return this.living > MANY ? 6 : EVERY;
    }

    static final class Extra extends Army.Man {
        final int slot;
        final int name;
        double x, y, z, vx, vy, vz;
        float yaw;
        boolean air;
        boolean guard;
        /** His sword's on the ground: it's over. */
        boolean bare;
        int dying;
        /** Thrown so high that it's the landing that does it. */
        boolean plunge;
        /** On his knees behind the wall; running and jumping as anyone does who's in a hurry. */
        boolean crouch, hop;
        /** How often in a row he's got nowhere. */
        int stuck;

        Extra(int slot, int id, int name) {
            super(id);
            this.slot = slot;
            this.name = name;
        }

        @Override
        double x() {
            return this.x;
        }

        @Override
        double y() {
            return this.y;
        }

        @Override
        double z() {
            return this.z;
        }
    }

    private final Army army;
    final List<Extra> all = new ArrayList<>();
    private final boolean[] taken = new boolean[MOST];
    private int living;
    private int free;
    private boolean told;

    Extras(Army army) {
        this.army = army;
    }

    int living() {
        return this.living;
    }

    @Nullable Extra add(ServerLevel level, int id, int name, double x, double y, double z, float yaw) {
        int slot = this.free;
        for (int looked = 0; this.taken[slot]; slot = (slot + 1) % MOST) {
            if (++looked >= MOST) {
                return null;
            }
        }
        this.free = (slot + 1) % MOST;
        this.taken[slot] = true;
        Extra one = new Extra(slot, id, name);
        one.x = x;
        one.y = y;
        one.z = z;
        one.yaw = yaw;
        this.all.add(one);
        this.living++;
        return one;
    }

    /** Taken off the field, standing (it's becoming real). */
    void take(Extra one) {
        if (this.all.remove(one)) {
            this.taken[one.slot] = false;
            this.living--;
        }
    }

    void clear() {
        this.all.clear();
        java.util.Arrays.fill(this.taken, false);
        this.living = 0;
        this.free = 0;
    }

    void kill(Extra one) {
        if (one.dying == 0) {
            one.dying = 1;
            this.living--;
        }
    }

    void tick(ServerLevel level, int tick) {
        for (int i = this.all.size() - 1; i >= 0; i--) {
            Extra one = this.all.get(i);
            if (one.dying > 0 && ++one.dying > DYING) {
                this.taken[one.slot] = false;
                this.all.set(i, this.all.get(this.all.size() - 1));
                this.all.remove(this.all.size() - 1);
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, one.x, one.y + 0.4, one.z, 5, 0.3, 0.2, 0.3, 0.02);
                continue;
            }
            if (one.doom > 0 && --one.doom == 0) {
                this.army.burst(level, one);
                one.air = true;
                one.vy = Math.max(one.vy, 0.42);
                this.army.fell(one, one.by, false);
            }
            if (one.air) {
                this.fly(level, one);
                if (!one.air && one.plunge) {
                    one.plunge = false;
                    this.army.fell(one, one.by, true);
                }
            } else if (one.dying == 0) {
                // Those with nobody near think half as often, and take the longer step.
                int every = this.living > MANY ? one.radius > 22 ? 6 : 3 : one.radius > 34 && this.all.size() > 900 ? 4 : 2;
                if ((tick + one.slot) % every == 0) {
                    this.walk(level, one, every);
                }
            }
        }
    }

    private void fly(ServerLevel level, Extra one) {
        one.x += one.vx;
        one.z += one.vz;
        one.y += one.vy;
        one.vx *= 0.95;
        one.vz *= 0.95;
        one.vy = (one.vy - 0.08) * 0.98;
        if (!Bounds.in(one.x, one.z)) {
            one.x -= one.vx * 1.6;
            one.z -= one.vz * 1.6;
            one.vx *= -0.3;
            one.vz *= -0.3;
        }
        if (one.vy < 0) {
            double floor = this.army.ground.column(level, Mth.floor(one.x), Mth.floor(one.z));
            if (Double.isNaN(floor) ? one.y < Council.MIDDLE.y - 30 : one.y <= floor) {
                one.y = Double.isNaN(floor) ? Council.MIDDLE.y : floor;
                one.air = false;
            }
        }
    }

    /** A few ticks' going, the way anybody plays: a sprint and a jump at whoever he's after, and once he's there, never still. */
    private void walk(ServerLevel level, Extra one, int ticks) {
        LivingEntity prey = one.prey;
        Vec3 post = one.post;
        if (one.crouch) {
            return;
        }
        double px = prey == null ? one.x : prey.getX(), pz = prey == null ? one.z : prey.getZ();
        double wx, wz;
        if (post != null) {
            wx = post.x - one.x;
            wz = post.z - one.z;
        } else if (prey == null) {
            return;
        } else {
            double t = this.army.age(), out = one.radius + Army.lunge(one.id, t), side = Army.strafe(one.id, t) / Math.max(4, out);
            wx = px + Math.cos(one.angle + side) * out - one.x;
            wz = pz + Math.sin(one.angle + side) * out - one.z;
        }
        double length = Math.hypot(wx, wz), pace = this.army.orders.speed;
        boolean sprint = post == null && length > 4.5;
        double speed = ticks * (post != null ? one.hop ? pace : 0.2 : sprint ? pace * (0.92 + one.id * 7 % 11 * 0.02) : 0.19);
        if (length > 0.2) {
            double run = Math.min(speed, length);
            wx = wx / length * run;
            wz = wz / length * run;
            if (sprint) {
                // Nobody runs dead straight.
                double weave = Math.sin(this.army.age() * 0.09 + one.id * 1.7) * 0.35, c = Math.cos(weave), s = Math.sin(weave), was = wx;
                wx = wx * c - wz * s;
                wz = was * s + wz * c;
            }
        } else {
            wx = 0;
            wz = 0;
        }
        double[] push = this.army.room(one.x, one.z, one);
        wx += push[0] * ticks;
        wz += push[1] * ticks;
        double floor = one.y;
        if (wx * wx + wz * wz > 1.0E-4) {
            boolean went = false;
            for (int way = 0; way < 3 && !went; way++) {
                double turn = way == 0 ? 0 : (way == 1 ? 1.1 : -1.1) * ((one.id & 1) == 0 ? 1 : -1), c = Math.cos(turn), s = Math.sin(turn);
                double tx = one.x + wx * c - wz * s, tz = one.z + wx * s + wz * c;
                double there = this.army.ground.column(level, Mth.floor(tx), Mth.floor(tz));
                if (!Double.isNaN(there) && there - one.y < Army.CLIMB + one.stuck && Bounds.in(tx, tz)) {
                    if (one.y - there > 1.3) {
                        // Over the edge: off it he jumps, the way he was going.
                        double fast = Math.max(0.16, Math.hypot(wx, wz) / ticks), over = Math.max(1.0E-3, Math.hypot(tx - one.x, tz - one.z));
                        one.vx = (tx - one.x) / over * fast;
                        one.vz = (tz - one.z) / over * fast;
                        one.vy = 0.36;
                        one.air = true;
                        one.hop = false;
                        one.guard = false;
                        one.yaw = (float) (Mth.atan2(one.vz, one.vx) * Mth.RAD_TO_DEG) - 90.0F;
                        return;
                    }
                    one.x = tx;
                    one.z = tz;
                    floor = there;
                    went = true;
                }
            }
            // Nowhere to go but up: he pillars, like anybody would.
            one.stuck = went ? 0 : Math.min(12, one.stuck + 1);
            if (!went) {
                floor = this.army.ground.column(level, Mth.floor(one.x), Mth.floor(one.z));
            }
        } else if ((one.slot + this.army.age()) % 15 < ticks) {
            floor = this.army.ground.column(level, Mth.floor(one.x), Mth.floor(one.z));
        }
        if (!Double.isNaN(floor)) {
            one.y = Mth.clamp(floor, one.y - 0.7 * ticks, one.y + 0.5 * ticks);
        }
        boolean still = wx * wx + wz * wz < 0.02;
        // Eyes on where he's running, then on whoever he's after.
        boolean ahead = post == null ? sprint && length > 9 : length > 0.6;
        float yaw = post != null && length < 0.6 ? one.postYaw : (float) (Mth.atan2(ahead ? wz : pz - one.z, ahead ? wx : px - one.x) * Mth.RAD_TO_DEG) - 90.0F;
        one.yaw = Mth.approachDegrees(one.yaw, yaw, 20 * ticks);
        int beat = Math.floorMod(this.army.age() + one.id * 37, 100);
        if (post == null) {
            one.hop = sprint ? one.id % 9 != 0 || beat < 50 : beat < 12;
            one.guard = !sprint && beat >= 45 && beat < 45 + one.id % 5 * 10;
        } else if (still) {
            one.guard = false;
        }
    }

    /** What the client needs to draw them: twelve bytes each, a few times a second. */
    void tell(ServerPlayer player, int tick, boolean now) {
        if (this.all.isEmpty() && !this.told || !now && tick % this.every() != 0) {
            return;
        }
        this.told = !this.all.isEmpty();
        byte[] out = new byte[1 + this.all.size() * BYTES];
        out[0] = (byte) this.every();
        int at = 1;
        for (Extra one : this.all) {
            int x = (int) Math.round((one.x - Council.MIDDLE.x) * 128), y = (int) Math.round((one.y - Council.MIDDLE.y) * 128), z = (int) Math.round((one.z - Council.MIDDLE.z) * 128);
            out[at] = (byte) (one.slot >> 8);
            out[at + 1] = (byte) one.slot;
            out[at + 2] = (byte) (x >> 8);
            out[at + 3] = (byte) x;
            out[at + 4] = (byte) (y >> 8);
            out[at + 5] = (byte) y;
            out[at + 6] = (byte) (z >> 8);
            out[at + 7] = (byte) z;
            out[at + 8] = (byte) Math.round(one.yaw * 256 / 360);
            out[at + 9] = (byte) (one.dying << 1 | (one.guard ? 1 : 0) | (one.bare ? 64 : 0));
            out[at + 10] = (byte) (one.name % Army.FACES + (this.army.great ? 128 : 0));
            out[at + 11] = (byte) ((one.crouch ? 1 : 0) | (this.army.ghost(one.id) ? 2 : 0) | (one.hop && !one.air && one.dying == 0 ? 4 : 0));
            at += BYTES;
        }
        player.connection.send(new net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket(new ThrongPayload(out)));
    }

    @Nullable Extra first(Predicate<Extra> which) {
        for (Extra one : this.all) {
            if (one.dying == 0 && which.test(one)) {
                return one;
            }
        }
        return null;
    }
}
