package incari.client.mission;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.logging.LogUtils;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.io.IOException;
import java.io.InputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Draws the army's far soldiers ({@link Extras}): one model, in the Law's diamond with a sword and its
 * shield, drawn hundreds of times in one or two calls, and posed on the graphics card
 * ({@link ThrongShader}). What each costs the processor is eight numbers a frame. Their faces and armour are the game's own and
 * {@link MissionSkins}'s, laid together on one sheet. Client, render thread.
 */
public final class Throng {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MOST = Extras.MOST;

    // Where each was and is going, in ticks of the client's own clock.
    private static final boolean[] here = new boolean[MOST], fresh = new boolean[MOST];
    private static final float[] x0 = new float[MOST], y0 = new float[MOST], z0 = new float[MOST], yaw0 = new float[MOST];
    private static final float[] x1 = new float[MOST], y1 = new float[MOST], z1 = new float[MOST], yaw1 = new float[MOST];
    private static final float[] x = new float[MOST], y = new float[MOST], z = new float[MOST], yaw = new float[MOST];
    private static final float[] walked = new float[MOST], pace = new float[MOST];
    private static final byte[] skin = new byte[MOST], flags = new byte[MOST];
    private static int count;
    private static int highest;
    private static double toldAt;
    private static double lastFrame;
    private static int every = Extras.EVERY;

    private static @Nullable GpuBuffer model;
    private static int indices;
    private static @Nullable MappableRingBuffer men;
    private static @Nullable NativeImage sheet;
    private static int painted;
    private static @Nullable DynamicTexture texture;
    private static boolean broken;
    private static int drawn;
    private static final GpuBufferSlice[] parts = new GpuBufferSlice[8];
    private static final int[] each = new int[8];

    private Throng() {}

    private static double clock(Minecraft minecraft) {
        return minecraft.player == null ? 0 : minecraft.player.tickCount + (double) minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    static int count() {
        return count;
    }

    /** From the server. */
    public static void read(byte[] in) {
        double now = clock(Minecraft.getInstance());
        java.util.Arrays.fill(fresh, false);
        every = Math.max(1, in[0]);
        count = 0;
        highest = 0;
        for (int at = 1; at + 11 <= in.length; at += 11) {
            int slot = Region.u16(in, at);
            if (slot >= MOST) {
                continue;
            }
            fresh[slot] = true;
            x1[slot] = (short) Region.u16(in, at + 2) / 128.0F;
            y1[slot] = (short) Region.u16(in, at + 4) / 128.0F;
            z1[slot] = (short) Region.u16(in, at + 6) / 128.0F;
            yaw1[slot] = in[at + 8] * 360 / 256.0F;
            boolean far = Math.abs(x1[slot] - x[slot]) + Math.abs(z1[slot] - z[slot]) > 12;
            if (!here[slot] || far || skin[slot] != in[at + 10]) {
                x[slot] = x1[slot];
                y[slot] = y1[slot];
                z[slot] = z1[slot];
                yaw[slot] = yaw1[slot];
                pace[slot] = 0;
            }
            x0[slot] = x[slot];
            y0[slot] = y[slot];
            z0[slot] = z[slot];
            yaw0[slot] = yaw[slot];
            flags[slot] = in[at + 9];
            skin[slot] = in[at + 10];
            count++;
            highest = Math.max(highest, slot + 1);
        }
        System.arraycopy(fresh, 0, here, 0, MOST);
        toldAt = now;
    }

    /** Whether they can be drawn yet; the sheet's made a little a frame, from when it's first asked for. */
    static boolean ready() {
        if (texture != null || broken) {
            return true;
        }
        try {
            paint();
        } catch (IOException | RuntimeException e) {
            broken = true;
            LOGGER.error("[Unstable] The far soldiers can't be drawn", e);
        }
        return texture != null || broken;
    }

    /** Each frame, once the camera's in place and before anything's drawn. */
    public static void prepare(Vec3 camera) {
        drawn = 0;
        Minecraft minecraft = Minecraft.getInstance();
        if (count == 0 || minecraft.level == null) {
            if (minecraft.level == null) {
                count = 0;
                java.util.Arrays.fill(here, false);
            }
            return;
        }
        if (!ready() || broken) {
            return;
        }
        if (model == null) {
            build();
        }
        MappableRingBuffer ring = men;
        if (ring == null) {
            ring = new MappableRingBuffer(() -> "Far soldiers", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, ThrongShader.EACH * 32 * parts.length);
            men = ring;
        } else {
            ring.rotate();
        }
        double now = clock(minecraft);
        float step = (float) Mth.clamp(now - lastFrame, 0, 3);
        lastFrame = now;
        float k = (float) Mth.clamp((now - toldAt) / every, 0, 1.4);
        float ox = (float) (Council.MIDDLE.x - camera.x), oy = (float) (Council.MIDDLE.y - camera.y), oz = (float) (Council.MIDDLE.z - camera.z);
        GpuBuffer buffer = ring.currentBuffer();
        boolean filming = Cinema.active();
        org.joml.Vector3fc look = minecraft.gameRenderer.mainCamera().forwardVector();
        try (GpuBufferSlice.MappedView view = buffer.map(false, true)) {
            Std140Builder to = Std140Builder.intoBuffer(view.data());
            int most = ThrongShader.EACH * parts.length;
            for (int i = 0; i < highest && drawn < most; i++) {
                if (!here[i]) {
                    continue;
                }
                float nx = Mth.lerp(k, x0[i], x1[i]), nz = Mth.lerp(k, z0[i], z1[i]);
                y[i] = Mth.lerp(k, y0[i], y1[i]);
                yaw[i] = Mth.rotLerp(k, yaw0[i], yaw1[i]);
                if (step > 0) {
                    float went = Mth.sqrt((nx - x[i]) * (nx - x[i]) + (nz - z[i]) * (nz - z[i])) / step;
                    pace[i] += (Math.min(1, went * 4) - pace[i]) * Math.min(1, 0.4F * step);
                    walked[i] += pace[i] * step * 0.6662F;
                }
                x[i] = nx;
                z[i] = nz;
                float ax = nx + ox, ay = y[i] + 1 + oy, az = nz + oz;
                if (filming && ax * ax + ay * ay + az * az < 6) {
                    continue; // in front of the camera
                }
                if (ax * look.x() + ay * look.y() + az * look.z() < 0.35F * Mth.sqrt(ax * ax + ay * ay + az * az) - 3) {
                    continue; // behind, or well off to the side
                }
                int bits = flags[i] & 255, dying = bits >> 1 & 31;
                float fall = dying == 0 ? 0 : Math.min(1, Mth.sqrt(Math.max(0.05F, (dying + k * every - 1) / 20.0F * 1.6F)));
                to.putVec4(nx + ox, y[i] + oy, nz + oz, yaw[i] * Mth.DEG_TO_RAD);
                to.putVec4(walked[i] + i, pace[i], (skin[i] & 255) + ((bits & 1) != 0 ? 256 : 0) + ((bits & 64) != 0 ? 512 : 0), fall);
                drawn++;
            }
        }
        for (int i = 0; i < parts.length; i++) {
            each[i] = Mth.clamp(drawn - i * ThrongShader.EACH, 0, ThrongShader.EACH);
            parts[i] = buffer.slice((long) i * ThrongShader.EACH * 32, ThrongShader.EACH * 32L);
        }
    }

    /** In the level's own pass, before the blocks. */
    public static void draw(RenderPass pass, Matrix4fc view) {
        GpuBuffer mesh = model;
        DynamicTexture faces = texture;
        if (drawn == 0 || mesh == null || faces == null) {
            return;
        }
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(view), new Vector4f(1, 1, 1, 1));
        RenderSystem.AutoStorageIndexBuffer order = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer index = order.getBuffer(indices);
        pass.pushDebugGroup(() -> "Far soldiers");
        pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.INCARI_THRONG));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        pass.setUniform("Sampler0", faces.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        Minecraft.getInstance().gameRenderer.incariBindLightmap(pass);
        pass.setVertexBuffer(0, mesh.slice());
        pass.setIndexBuffer(index, order.type());
        for (int i = 0; i < parts.length; i++) {
            if (each[i] > 0) {
                pass.setUniform("ThrongMen", parts[i]);
                pass.drawIndexed(indices, each[i], 0, 0, 0);
            }
        }
        pass.popDebugGroup();
    }

    // The sheet: 120 faces in the Law's armour, and one place for the sword and the shield.

    private static NativeImage load(String path) throws IOException {
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(Identifier.withDefaultNamespace("textures/" + path + ".png"))) {
            return NativeImage.read(in);
        }
    }

    private static @Nullable NativeImage plate;
    private static @Nullable NativeImage legs;

    private static void paint() throws IOException {
        NativeImage all = sheet, metal = plate, trousers = legs;
        if (all == null || metal == null || trousers == null) {
            if (!MissionSkins.loaded()) {
                return;
            }
            all = new NativeImage(16 * 64, 8 * 64, true);
            metal = load("entity/equipment/humanoid/diamond");
            trousers = load("entity/equipment/humanoid_leggings/diamond");
            sheet = all;
            plate = metal;
            legs = trousers;
            try (NativeImage sword = load("item/diamond_sword"); NativeImage guard = load("entity/shield/shield_base"); NativeImage flower = load("entity/shield/flower")) {
                int tx = 120 % 16 * 64, ty = 120 / 16 * 64;
                over(all, tx + 32, ty, sword, 0, 0, 16, 16, 0xFFFFFF);
                over(all, tx, ty, guard, 0, 0, 32, 32, 0xFFFFFF);
                over(all, tx, ty, flower, 0, 0, 32, 32, 0xFED83D);
            }
            return;
        }
        for (int i = 0; i < 6 && painted < Army.FACES; i++, painted++) {
            int tx = painted % 16 * 64, ty = painted / 16 * 64;
            NativeImage own = MissionSkins.pixels(painted);
            if (own == null) {
                own = MissionSkins.pixels(0);
            }
            if (own != null) {
                over(all, tx, ty, own, 0, 0, 64, 64, 0xFFFFFF);
                over(all, tx, ty, own, 32, 0, 32, 16, 0xFFFFFF); // hair and hats
                own.close();
            }
            over(all, tx, ty, trousers, 0, 16, 16, 16, 0xFFFFFF, 0, 16);
            over(all, tx, ty, trousers, 0, 16, 16, 16, 0xFFFFFF, 16, 48);
            over(all, tx, ty, metal, 0, 0, 64, 32, 0xFFFFFF);
            over(all, tx, ty, metal, 0, 16, 16, 16, 0xFFFFFF, 16, 48);
            over(all, tx, ty, metal, 40, 16, 16, 16, 0xFFFFFF, 32, 48);
        }
        if (painted >= Army.FACES) {
            metal.close();
            trousers.close();
            plate = null;
            legs = null;
            sheet = null;
            texture = new DynamicTexture(() -> "Far soldiers", all);
            LOGGER.info("[Unstable] The far soldiers' sheet is ready");
        }
    }

    private static void over(NativeImage to, int tx, int ty, NativeImage from, int x, int y, int w, int h, int tint) {
        over(to, tx, ty, from, x, y, w, h, tint, x == 32 && y == 0 && w == 32 ? 0 : x, y);
    }

    /** Lays a part of one image over another at (px, py) of its tile, where it isn't clear. */
    private static void over(NativeImage to, int tx, int ty, NativeImage from, int x, int y, int w, int h, int tint, int px, int py) {
        for (int dy = 0; dy < h && y + dy < from.getHeight(); dy++) {
            for (int dx = 0; dx < w && x + dx < from.getWidth(); dx++) {
                int c = from.getPixel(x + dx, y + dy), a = c >>> 24;
                if (a < 26) {
                    continue;
                }
                int r = (c >> 16 & 255) * (tint >> 16 & 255) / 255, g = (c >> 8 & 255) * (tint >> 8 & 255) / 255, b = (c & 255) * (tint & 255) / 255;
                int was = to.getPixel(tx + px + dx, ty + py + dy);
                if (a < 250) {
                    r = (r * a + (was >> 16 & 255) * (255 - a)) / 255;
                    g = (g * a + (was >> 8 & 255) * (255 - a)) / 255;
                    b = (b * a + (was & 255) * (255 - a)) / 255;
                }
                to.setPixel(tx + px + dx, ty + py + dy, 0xFF000000 | r << 16 | g << 8 | b);
            }
        }
    }

    // The model: the game's player, each limb about its joint, in blocks.

    private static void build() {
        try (ByteBufferBuilder room = new ByteBufferBuilder(16384)) {
            BufferBuilder out = new BufferBuilder(room, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            box(out, 0, -4, -8, -4, 8, 8, 8, 0.8F, 0, 0);
            box(out, 1, -4, 0, -2, 8, 12, 4, 0.7F, 16, 16);
            box(out, 2, -3, -2, -2, 4, 12, 4, 0.6F, 40, 16);
            box(out, 3, -1, -2, -2, 4, 12, 4, 0.6F, 32, 48);
            box(out, 4, -2, 0, -2, 4, 12, 4, 0.45F, 0, 16);
            box(out, 5, -2, 0, -2, 4, 12, 4, 0.45F, 16, 48);
            // The shield, face forward, turned by the shader to where it's held.
            box(out, 7, -6, -11, -1, 12, 22, 1, 0, 0, 0);
            sword(out);
            try (MeshData data = out.buildOrThrow()) {
                model = RenderSystem.getDevice().createBuffer(() -> "Far soldier", GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
                indices = data.drawState().indexCount();
            }
        }
    }

    private static final int SKY = 15 << 20;

    private static void point(BufferBuilder out, int part, float x, float y, float z, float u, float v, float nx, float ny, float nz) {
        out.addVertex(x / 16, y / 16, z / 16).setColor(-1).setUv(u / 64, v / 64).setUv1(part, 0).setLight(SKY).setNormal(nx, ny, nz);
    }

    /** A box as the game unfolds one from its texture. */
    private static void box(BufferBuilder out, int part, float x, float y, float z, int w, int h, int d, float grow, int u, int v) {
        float ax = x - grow, ay = y - grow, az = z - grow, bx = x + w + grow, by = y + h + grow, bz = z + d + grow;
        // front, back, the two sides, top, bottom
        side(out, part, ax, ay, az, bx, ay, az, bx, by, az, ax, by, az, u + d, v + d, w, h, 0, 0, -1);
        side(out, part, bx, ay, bz, ax, ay, bz, ax, by, bz, bx, by, bz, u + d + w + d, v + d, w, h, 0, 0, 1);
        side(out, part, ax, ay, bz, ax, ay, az, ax, by, az, ax, by, bz, u, v + d, d, h, -1, 0, 0);
        side(out, part, bx, ay, az, bx, ay, bz, bx, by, bz, bx, by, az, u + d + w, v + d, d, h, 1, 0, 0);
        side(out, part, ax, ay, bz, bx, ay, bz, bx, ay, az, ax, ay, az, u + d, v, w, d, 0, -1, 0);
        side(out, part, ax, by, bz, bx, by, bz, bx, by, az, ax, by, az, u + d + w, v, w, d, 0, 1, 0);
    }

    private static void side(BufferBuilder out, int part, float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz,
            float dx, float dy, float dz, float u, float v, float w, float h, float nx, float ny, float nz) {
        point(out, part, ax, ay, az, u, v, nx, ny, nz);
        point(out, part, dx, dy, dz, u, v + h, nx, ny, nz);
        point(out, part, cx, cy, cz, u + w, v + h, nx, ny, nz);
        point(out, part, bx, by, bz, u + w, v, nx, ny, nz);
    }

    /** The item's picture, edge on, from the fist forward and up, as a sword's held. */
    private static void sword(BufferBuilder out) {
        // The hilt's corner of the picture is in the fist; its other diagonal end is the point.
        float hy = 10.5F, hz = 0.5F, length = 19.5F, tilt = 0.35F;
        float fy = -Mth.sin(tilt), fz = -Mth.cos(tilt), half = length / 2;
        float my = hy + fy * half * 0.72F, mz = hz + fz * half * 0.72F;
        // Across the blade.
        float sy = fz, sz = -fy;
        float[][] c = {
            {my - fy * half, mz - fz * half, 0, 16}, {my - sy * half, mz - sz * half, 0, 0},
            {my + fy * half, mz + fz * half, 16, 0}, {my + sy * half, mz + sz * half, 16, 16},
        };
        for (float[] p : c) {
            point(out, 6, -1.0F, p[0], p[1], 32 + p[2], p[3], 0.6F, -0.8F, 0);
        }
    }
}
