package incari.client.mission;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.logging.LogUtils;
import incari.client.unstable.MenuBridge;
import incari.client.unstable.Unstable;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The land beyond the render distance, in the great maps' scenes: every map's ground as coarse coloured
 * columns (tools/maps/far.py), standing in wherever the real blocks aren't drawn, out to the
 * horizon. One static mesh, made again when the camera has gone a way or the blocks have caught up, so
 * a scene looks as big on a small computer as on a big one. Render thread.
 */
public final class FarView {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Where the haze begins and has everything. */
    public static final float HAZE = 420, GONE = 2100;
    private static final double MOVED = 20;

    /** A grid of columns: world x and z of its corner, and each one's top and colours. */
    private record Layer(int cell, int w, int d, int x, int z, short[] top, short[] up, short[] side) {}

    private static final Map<Region, Layer[]> LANDS = new HashMap<>();
    private static @Nullable GpuBuffer mesh;
    private static int indices;
    private static Vec3 builtAt = Vec3.ZERO;
    private static long builtTime;
    private static @Nullable Region builtFor;
    private static @Nullable ByteBufferBuilder bytes;
    private static boolean on;
    /** Whether the map itself was drawn by its true faces when this was made ({@link RealView}). */
    private static boolean real;

    private FarView() {}

    /** Whether it's drawn this frame (the haze and the far plane follow it). */
    public static boolean on() {
        return on;
    }

    private static @Nullable Region region(Vec3 at) {
        for (Region region : Region.ALL) {
            if (at.x > region.x - 900 && at.x < region.x + region.width + 900 && at.z > region.z - 900 && at.z < region.z + region.depth + 900) {
                return region;
            }
        }
        return null;
    }

    /** Whether the land round a place can be drawn by now (or never will be, and isn't worth waiting for). */
    static boolean ready(Vec3 at) {
        Region region = region(at);
        return region == null || (land(region) != null || LANDS.containsKey(region)) && RealView.ready(region);
    }

    /** Whether the map's own land stands in for whatever ground isn't built yet, seen from here: then there's nothing to wait for. */
    static boolean whole(Vec3 from) {
        Region region = region(from);
        return region != null && !(region == Region.PRISON && from.y < 100) && RealView.ready(region) && RealView.covers(region, region.x + region.width / 2, region.z + region.depth / 2, 1);
    }

    /** Each frame, once the camera's in place. */
    public static void prepare(Vec3 camera) {
        on = false;
        Region region = Cinema.active() || MissionClient.vista() ? region(camera) : null;
        if (region == null || (region == Region.PRISON && camera.y < 100)) {
            if (region == null) {
                RealView.rest();
            } else {
                RealView.prepare(region, "", new double[Scars.STRIKES.length], 0); // deep under the prison: its own halls, but nothing far off
            }
            if (mesh != null && Util.getMillis() - builtTime > 20_000) {
                mesh.close();
                mesh = null;
            }
            if (region == null && Util.getMillis() - builtTime > 20_000) {
                RealView.forget();
            }
            return;
        }
        Layer[] land = land(region);
        if (land == null) {
            return;
        }
        long now = Util.getMillis();
        double[] out = region == Region.COUNCIL ? MissionClient.holes() : new double[Scars.STRIKES.length];
        String times = region == Region.COUNCIL ? MissionClient.struck() : "";
        int gone = times.hashCode();
        for (int n = 0; n < Council.DROPS.length; n++) {
            gone = gone * 31 + (int) (Math.min(out[n], 40) / 20);
        }
        RealView.prepare(region, times, out, gone);
        boolean covered = RealView.covers(region, region.x + region.width / 2, region.z + region.depth / 2, 1);
        if (mesh == null || builtFor != region || real != covered || camera.distanceTo(builtAt) > MOVED || now - builtTime > (Cinema.active() ? 700 : 3000)) {
            real = covered;
            build(region, land, camera);
            builtTime = now;
        }
        on = mesh != null;
    }

    private static Layer @Nullable [] land(Region region) {
        if (LANDS.containsKey(region)) {
            return LANDS.get(region);
        }
        MenuBridge bridge = Unstable.bridge();
        String data = bridge == null ? "-" : bridge.asset(region.root.substring("/incari-".length()) + ".far");
        if (data.isEmpty()) {
            return null;
        }
        Layer[] made = null;
        if (!data.equals("-")) {
            byte[] in = Base64.getDecoder().decode(data);
            made = new Layer[in[0]];
            int at = 1;
            int lift = region == Region.COUNCIL ? 64 : 0;
            for (int i = 0; i < made.length; i++) {
                int cell = Region.u16(in, at), w = Region.u16(in, at + 2), d = Region.u16(in, at + 4);
                int x = (short) Region.u16(in, at + 6), z = (short) Region.u16(in, at + 8);
                at += 10;
                short[] top = new short[w * d], up = new short[w * d], side = new short[w * d];
                for (int k = 0; k < top.length; k++, at += 6) {
                    top[k] = (short) ((short) Region.u16(in, at) + lift);
                    up[k] = (short) Region.u16(in, at + 2);
                    side[k] = (short) Region.u16(in, at + 4);
                }
                made[i] = new Layer(cell, w, d, region.x + x, region.z + z, top, up, side);
            }
            LOGGER.info("[Unstable] Far view of {}: {} layers", region.root, made.length);
        }
        LANDS.put(region, made);
        return made;
    }

    /** Whether a finer layer covers this place. */
    private static boolean finer(Layer[] land, int layer, int x, int z, int cell) {
        for (int i = 0; i < layer; i++) {
            Layer l = land[i];
            if (x >= l.x && z >= l.z && x + cell <= l.x + l.w * l.cell && z + cell <= l.z + l.d * l.cell) {
                return true;
            }
        }
        return false;
    }

    private static void build(Region region, Layer[] land, Vec3 camera) {
        Minecraft minecraft = Minecraft.getInstance();
        ByteBufferBuilder room = bytes;
        if (room == null) {
            room = new ByteBufferBuilder(1 << 20);
            bytes = room;
        }
        BufferBuilder out = new BufferBuilder(room, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR_LIGHTMAP);
        int quads = 0;
        double drawn = minecraft.options.getEffectiveRenderDistance() * 16 + 40;
        Vec3 stand = minecraft.player == null ? camera : minecraft.player.position();
        for (int n = 0; n < land.length; n++) {
            Layer l = land[n];
            int cell = l.cell;
            for (int cz = 0; cz < l.d; cz++) {
                for (int cx = 0; cx < l.w; cx++) {
                    int x = l.x + cx * cell, z = l.z + cz * cell;
                    int k = cz * l.w + cx;
                    int top = l.top[k];
                    double away = Math.hypot(x + cell * 0.5 - camera.x, z + cell * 0.5 - camera.z);
                    if (away > GONE + 60 || finer(land, n, x, z, cell) || RealView.covers(region, x, z, cell)) {
                        continue;
                    }
                    if (away < drawn - 56 && Math.abs(x + cell * 0.5 - stand.x) < drawn && Math.abs(z + cell * 0.5 - stand.z) < drawn
                            && minecraft.levelRenderer.isSectionCompiledAndVisible(new BlockPos(x + cell / 2, top - 3, z + cell / 2), MissionClient.solid(minecraft))
                            && minecraft.levelRenderer.isSectionCompiledAndVisible(new BlockPos(x + cell / 2, top - 19, z + cell / 2), MissionClient.solid(minecraft))) {
                        continue; // the real thing's there
                    }
                    float x0 = (float) (x - camera.x), x1 = x0 + cell, z0 = (float) (z - camera.z), z1 = z0 + cell, y = (float) (top - camera.y);
                    int up = colour(l.up[k], 1.0F);
                    quad(out, x0, y, z0, x0, y, z1, x1, y, z1, x1, y, z0, up);
                    quads++;
                    int low;
                    if (cx > 0 && (low = l.top[k - 1]) < top && x0 > 0 || cx == 0 && x0 > 0 && (low = top - cell) < top) {
                        float b = (float) (low - camera.y);
                        quad(out, x0, y, z0, x0, b, z0, x0, b, z1, x0, y, z1, colour(l.side[k], 0.66F));
                        quads++;
                    }
                    if (cx < l.w - 1 && (low = l.top[k + 1]) < top && x1 < 0 || cx == l.w - 1 && x1 < 0 && (low = top - cell) < top) {
                        float b = (float) (low - camera.y);
                        quad(out, x1, y, z1, x1, b, z1, x1, b, z0, x1, y, z0, colour(l.side[k], 0.66F));
                        quads++;
                    }
                    if (cz > 0 && (low = l.top[k - l.w]) < top && z0 > 0 || cz == 0 && z0 > 0 && (low = top - cell) < top) {
                        float b = (float) (low - camera.y);
                        quad(out, x1, y, z0, x1, b, z0, x0, b, z0, x0, y, z0, colour(l.side[k], 0.84F));
                        quads++;
                    }
                    if (cz < l.d - 1 && (low = l.top[k + l.w]) < top && z1 < 0 || cz == l.d - 1 && z1 < 0 && (low = top - cell) < top) {
                        float b = (float) (low - camera.y);
                        quad(out, x0, y, z1, x0, b, z1, x1, b, z1, x1, y, z1, colour(l.side[k], 0.84F));
                        quads++;
                    }
                }
            }
        }
        GpuBuffer old = mesh;
        mesh = null;
        try (MeshData data = out.build()) {
            if (data != null) {
                mesh = RenderSystem.getDevice().createBuffer(() -> "Far view", GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
                indices = data.drawState().indexCount();
            }
        }
        if (old != null) {
            old.close();
        }
        builtAt = camera;
        builtFor = region;
    }

    private static int colour(short c, float shade) {
        int r = (c >> 11 & 31) << 3, g = (c >> 5 & 63) << 2, b = (c & 31) << 3;
        return 0xFF000000 | (int) (r * shade) << 16 | (int) (g * shade) << 8 | (int) (b * shade);
    }

    private static final int SKY = 15 << 20;

    private static void quad(BufferBuilder out, float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz, float dx, float dy, float dz, int color) {
        out.addVertex(ax, ay, az).setColor(color).setLight(SKY);
        out.addVertex(bx, by, bz).setColor(color).setLight(SKY);
        out.addVertex(cx, cy, cz).setColor(color).setLight(SKY);
        out.addVertex(dx, dy, dz).setColor(color).setLight(SKY);
    }

    /** At the start of the level's own pass: the blocks go over it. */
    public static void draw(RenderPass pass, Matrix4fc view, Vec3 camera) {
        GpuBuffer land = mesh;
        if (!on || land == null) {
            return;
        }
        Matrix4f placed = new Matrix4f(view).translate((float) (builtAt.x - camera.x), (float) (builtAt.y - camera.y), (float) (builtAt.z - camera.z));
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(placed, new Vector4f(1, 1, 1, 1));
        RenderSystem.AutoStorageIndexBuffer order = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer index = order.getBuffer(indices);
        pass.pushDebugGroup(() -> "Far view");
        pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.INCARI_FAR));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        Minecraft.getInstance().gameRenderer.incariBindLightmap(pass);
        pass.setVertexBuffer(0, land.slice());
        pass.setIndexBuffer(index, order.type());
        pass.drawIndexed(indices, 1, 0, 0, 0);
        pass.popDebugGroup();
    }
}
