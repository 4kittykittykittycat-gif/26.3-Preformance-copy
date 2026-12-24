package incari.client.mission;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A passer-by, a trader or one of the Law's soldiers. To the client it's the game's mannequin (a
 * player's body, skin and armour). On the server it never walks by itself: {@link Crowd} and
 * {@link Army} move it along ground already known to be clear, so none of the game's own movement,
 * pushing or fluid work runs for it, and it's never saved. Server thread.
 */
final class CityPerson extends Mannequin {

    enum Kind { CITIZEN, TRADER, SOLDIER }

    interface Watcher {
        /** Struck by the player; whether the blow counts. */
        boolean struck(CityPerson person, ServerPlayer by);

        void used(CityPerson person, ServerPlayer by);
    }

    final Kind kind;
    final int index;
    private final Watcher watcher;
    /** Nothing about it changes for now: only its clocks run (most of a big crowd, most of the time). */
    private int quiet;

    CityPerson(Level level, Kind kind, int index, Watcher watcher) {
        super(level);
        this.kind = kind;
        this.index = index;
        this.watcher = watcher;
        this.setNoGravity(true);
    }

    /** The crater's still hot, and so are the carts' fires: neither is what anyone here dies of. */
    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    /** The whole tick only now and then, and while hurt, dying or swinging: a crowd of hundreds is mostly standing. */
    @Override
    public void tick() {
        if (this.hurtTime > 0 || this.deathTime > 0 || this.isDeadOrDying() || this.damageCooldownTime > 0 || ++this.quiet >= 10) {
            this.quiet = 0;
            super.tick();
        } else {
            this.xo = this.getX();
            this.yo = this.getY();
            this.zo = this.getZ();
            this.yRotO = this.getYRot();
            this.xRotO = this.getXRot();
        }
    }

    /** Nothing here moves by itself. */
    @Override
    public void aiStep() {}

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isInWall() {
        return false;
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        if (source.getEntity() instanceof ServerPlayer player) {
            if (!this.watcher.struck(this, player)) {
                return false;
            }
        } else if (this.kind != Kind.SOLDIER) {
            return false;
        }
        return this.kind != Kind.TRADER && super.hurtServer(level, source, damage);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
        if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer by) {
            this.watcher.used(this, by);
        }
        return InteractionResult.PASS;
    }
}
