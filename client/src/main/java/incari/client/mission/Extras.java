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

    static final int MOST = 4096;
    /** Ticks lying down before one's gone. */
    static final int DYING = 22;
    /** Ticks between what's sent. */
    static final int EVERY = 4;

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
        /** Caught by a blast: the ticks till it's his turn to go, or thrown so high that it's the landing that does it. */
        int doom;
        boolean plunge;
        @Nullable LivingEntity by;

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
                this.army.fell(one, one.by, false);
            }
            if (one.air) {
                this.fly(level, one);
                if (!one.air && one.plunge) {
                    one.plunge = false;
                    this.army.fell(one, one.by, true);
                }
            } else if (one.dying == 0 && one.doom == 0) {
                // Those with nobody near think half as often, and take the longer step.
                int every = one.rank == 99 && this.all.size() > 900 ? 4 : 2;
                if ((tick + one.slot & every - 1) == 0) {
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
        if (!Council.inside(one.x, one.z, 1.5)) {
            one.x -= one.vx * 1.6;
            one.z -= one.vz * 1.6;
            one.vx *= -0.3;
            one.vz *= -0.3;
        }
        if (one.vy < 0) {
            double floor = this.army.ground.column(level, Mth.floor(one.x), Mth.floor(one.z));
            if (Double.isNaN(floor) ? one.y < Council.MIDDLE.y - 8 : one.y <= floor) {
                one.y = Double.isNaN(floor) ? Council.MIDDLE.y : floor;
                one.air = false;
            }
        }
    }

    /** Two ticks' walk, toward the place in the ranks (or where a scene has put it). */
    private void walk(ServerLevel level, Extra one, int ticks) {
        LivingEntity prey = one.prey;
        Vec3 post = one.post;
        double px = prey == null ? one.x : prey.getX(), pz = prey == null ? one.z : prey.getZ();
        double wx, wz;
        if (post != null) {
            wx = post.x - one.x;
            wz = post.z - one.z;
        } else if (prey == null) {
            return;
        } else {
            wx = px + Math.cos(one.angle) * one.radius - one.x;
            wz = pz + Math.sin(one.angle) * one.radius - one.z;
        }
        double length = Math.hypot(wx, wz);
        double speed = ticks * (post != null ? 0.2 : length > 3 ? this.army.orders.speed * (0.8 + one.slot % 7 * 0.05) : one.rank == 99 ? 0.2 : 0.13);
        if (length > (post != null ? 0.2 : 0.7)) {
            double run = Math.min(speed, length);
            wx = wx / length * run;
            wz = wz / length * run;
        } else {
            wx = 0;
            wz = 0;
        }
        double[] push = this.army.room(one.x, one.z, one);
        wx += push[0] * ticks;
        wz += push[1] * ticks;
        double floor = one.y;
        if (wx * wx + wz * wz > 1.0E-4) {
            double there = this.army.ground.column(level, Mth.floor(one.x + wx), Mth.floor(one.z + wz));
            if (!Double.isNaN(there) && there - one.y < 2.6 && Council.inside(one.x + wx, one.z + wz, 1)) {
                one.x += wx;
                one.z += wz;
                floor = there;
            } else {
                floor = this.army.ground.column(level, Mth.floor(one.x), Mth.floor(one.z));
            }
        } else if ((one.slot + this.army.age() & 14) == 0) {
            floor = this.army.ground.column(level, Mth.floor(one.x), Mth.floor(one.z));
        }
        if (!Double.isNaN(floor)) {
            one.y = Mth.clamp(floor, one.y - 1.2, one.y + 0.9);
        }
        boolean still = wx * wx + wz * wz < 0.02;
        boolean ahead = this.army.orders.scatter && one.rank == 99 && !still && post == null;
        float yaw = post != null && length < 0.3 ? one.postYaw : (float) (Mth.atan2(ahead ? wz : pz - one.z, ahead ? wx : px - one.x) * Mth.RAD_TO_DEG) - 90.0F;
        one.yaw = Mth.approachDegrees(one.yaw, yaw, 40);
        one.guard = post == null && one.rank < 90 && (still || length < 3) && (one.slot * 7 + this.army.age() / 60) % 3 != 0;
    }

    /** What the client needs to draw them: eleven bytes each, a few times a second. */
    void tell(ServerPlayer player, int tick, boolean now) {
        if (this.all.isEmpty() && !this.told || !now && tick % EVERY != 0) {
            return;
        }
        this.told = !this.all.isEmpty();
        byte[] out = new byte[1 + this.all.size() * 11];
        out[0] = EVERY;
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
            out[at + 10] = (byte) (one.name % Army.FACES);
            at += 11;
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
