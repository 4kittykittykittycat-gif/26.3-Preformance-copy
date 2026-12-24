package incari.client.mission;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A mission on a map of its own (the prison, the council): its steps, its people and its scenes.
 * {@link Mission} owns the stage, the save, the scenes' clock and the player; this says what
 * happens. Server thread.
 */
abstract class Chapter {

    /** The one line at the top left, its marker, and the key prompt. */
    record Goal(String text, String icon, String color, @Nullable Vec3 at, String name, String prompt) {
        static Goal of(String text, String icon, String color) {
            return new Goal(text, icon, color, null, "", "");
        }

        static Goal to(String text, String icon, String color, Vec3 at, String name) {
            return new Goal(text, icon, color, at, name, "");
        }

        Goal prompt(String words) {
            return new Goal(this.text, this.icon, this.color, this.at, this.name, words);
        }
    }

    /** A place outlined in the world: "dig", "tnt" or "ring" (radius in {@code x1}). */
    record Outline(String kind, double x0, double y0, double z0, double x1, double y1, double z1, String label) {}

    final Mission mission;
    /** How far along; each step's start is a checkpoint. */
    int step;
    /** Ticks in this step. */
    int age;
    boolean here;
    Goal goal = Goal.of("", "diamond", "gold");
    final List<Outline> outlines = new ArrayList<>();
    /** Seconds left on a clock the client shows, or -1. */
    int clock = -1;
    String count = "";

    Chapter(Mission mission) {
        this.mission = mission;
    }

    abstract Region region();

    /** Where the player is while the opening plays, and where a retry begins. */
    abstract Vec3 start();

    /** The opening scene's number (Cinema.SCENES). */
    abstract int opening();

    abstract void begin(ServerLevel level, ServerPlayer player);

    abstract void tick(ServerLevel level, ServerPlayer player);

    /** While a scene plays: shot and the ticks since it began. */
    abstract void scene(ServerLevel level, ServerPlayer player, int scene, int shot, int time);

    abstract void sceneOver(ServerLevel level, ServerPlayer player, int scene);

    /** Everyone it has out goes. */
    abstract void clear(ServerLevel level);

    /** Back at the step's start after a death. */
    abstract void retry(ServerLevel level, ServerPlayer player);

    /** Where the (unseen) player stands for a shot of a scene, so its ground is sent; null to leave them. */
    abstract @Nullable Vec3 anchor(int scene, int shot);

    /** An item thrown by the player: true when it's taken as meant for the story. */
    boolean thrown(ServerPlayer player, net.minecraft.world.item.ItemStack stack) {
        return false;
    }

    void used(ServerPlayer player, net.minecraft.world.entity.Entity target) {}

    /** The player would have died: true when the mission won't have it. */
    boolean spare(ServerLevel level, ServerPlayer player) {
        return false;
    }

    void dev(ServerLevel level, ServerPlayer player, int to) {}

    void enter() {
        this.here = true;
        Region region = this.region();
        // A hundred blocks inside the land's end, all round.
        int across = Math.min(region.width, region.depth) - 200;
        this.mission.command("worldborder center " + (region.x + region.width / 2) + " " + (region.z + region.depth / 2));
        this.mission.command("worldborder set " + across);
        this.mission.command("worldborder warning distance 0");
    }

    void leave(ServerLevel level) {
        this.here = false;
        this.clear(level);
        this.outlines.clear();
        Spots.set(Set.of(), Set.of());
    }

    /** The outlines made, and with them the only blocks that may be broken or placed. */
    void mark() {
        Set<BlockPos> dig = new HashSet<>(), place = new HashSet<>();
        for (Outline o : this.outlines) {
            Set<BlockPos> into = o.kind.equals("dig") ? dig : o.kind.equals("tnt") ? place : null;
            if (into != null) {
                for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(o.x0, o.y0, o.z0), BlockPos.containing(o.x1 - 0.5, o.y1 - 0.5, o.z1 - 0.5))) {
                    into.add(pos.immutable());
                }
            }
        }
        Spots.set(dig, place);
    }

    void write(JsonObject wire) {
        JsonObject to = new JsonObject();
        to.addProperty("text", this.goal.text);
        to.addProperty("icon", this.goal.icon);
        to.addProperty("color", this.goal.color);
        Vec3 at = this.goal.at;
        if (at != null) {
            to.addProperty("x", Math.round(at.x * 10) / 10.0);
            to.addProperty("y", Math.round(at.y * 10) / 10.0);
            to.addProperty("z", Math.round(at.z * 10) / 10.0);
            to.addProperty("name", this.goal.name);
        }
        if (!this.goal.prompt.isEmpty()) {
            to.addProperty("prompt", this.goal.prompt);
        }
        wire.add("goal", to);
        JsonArray list = new JsonArray();
        for (Outline o : this.outlines) {
            JsonArray one = new JsonArray();
            one.add(o.kind);
            for (double v : new double[] {o.x0, o.y0, o.z0, o.x1, o.y1, o.z1}) {
                one.add(v);
            }
            one.add(o.label);
            list.add(one);
        }
        wire.add("spots", list);
        if (this.clock >= 0) {
            wire.addProperty("left", this.clock);
        }
        if (!this.count.isEmpty()) {
            wire.addProperty("count", this.count);
        }
        wire.addProperty("step", this.step);
    }
}
