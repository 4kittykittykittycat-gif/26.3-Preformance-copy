package incari.client.mission;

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
 * shield, drawn thousands of times in a few calls, and posed on the graphics card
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
    private static final byte[] skin = new byte[MOST], flags = new byte[MOST], looks = new byte[MOST];
    /** How closely each is drawn this frame: 0 all of him, 1 what can be told apart, 2 far off, -1 not at all. */
    /** What gravity adds between two tellings, for whoever was in the air at either. */
    private static final float[] arc = new float[MOST], hop = new float[MOST];
    private static final byte[] closely = new byte[MOST];
    private static final int CLOSE = 26, MIDDLING = 70;
    private static int count;
    private static int highest;
    private static double toldAt;
    private static double lastFrame;
    private static int every = Extras.EVERY;

    private static final @Nullable GpuBuffer[] model = new GpuBuffer[3];
    private static final int[] indices = new int[3];
    private static @Nullable MappableRingBuffer men;
    private static @Nullable NativeImage sheet;
    private static int painted;
    private static @Nullable DynamicTexture texture;
    private static boolean broken;
    private static int drawn;
    private static final GpuBufferSlice[] parts = new GpuBufferSlice[MOST / ThrongShader.EACH + 3];
    private static final int[] each = new int[parts.length], which = new int[parts.length];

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
        for (int at = 1; at + Extras.BYTES <= in.length; at += Extras.BYTES) {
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
            arc[slot] = ((looks[slot] | in[at + 11]) & 8) != 0 && !far ? 0.04F * every * every : 0;
            looks[slot] = in[at + 11];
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
        if (model[0] == null) {
            for (int close = 0; close < 3; close++) {
                build(close);
            }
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
        org.joml.Vector3fc look = minecraft.gameRenderer.mainCamera().forwardVector(), above = minecraft.gameRenderer.mainCamera().upVector(), beside = minecraft.gameRenderer.mainCamera().leftVector();
        // The last frame's lens, and room for it to have widened since; a scene may have cut to another.
        org.joml.Matrix4f lens = minecraft.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.projectionMatrix;
        float tx = filming ? 2.6F : Mth.clamp(1.25F / Math.abs(lens.m00()), 0.05F, 4), ty = filming ? 2.6F : Mth.clamp(1.25F / Math.abs(lens.m11()), 0.05F, 4);
        int[] many = new int[3];
        for (int i = 0; i < highest; i++) {
            closely[i] = -1;
            if (!here[i]) {
                continue;
            }
            float nx = Mth.lerp(k, x0[i], x1[i]), nz = Mth.lerp(k, z0[i], z1[i]);
            y[i] = Mth.lerp(k, y0[i], y1[i]) + (k < 1 ? arc[i] * k * (1 - k) : 0);
            // A jump once begun is finished: 1.25 up and down in twelve ticks.
            if (hop[i] > 0 || (looks[i] & 4) != 0) {
                hop[i] += step;
                if (hop[i] >= 12) {
                    hop[i] = (looks[i] & 4) != 0 ? hop[i] - 12 + 0.001F : 0;
                }
            }
            yaw[i] = Mth.rotLerp(k, yaw0[i], yaw1[i]);
            if (step > 0) {
                float went = Mth.sqrt((nx - x[i]) * (nx - x[i]) + (nz - z[i]) * (nz - z[i])) / step;
                pace[i] += (Math.min(1, went * 4) - pace[i]) * Math.min(1, 0.4F * step);
                walked[i] += pace[i] * step * 0.6662F;
            }
            x[i] = nx;
            z[i] = nz;
            float ax = nx + ox, ay = y[i] + 1 + oy, az = nz + oz, away = ax * ax + ay * ay + az * az;
            if (filming && away < 6) {
                continue; // in front of the camera
            }
            float ahead = ax * look.x() + ay * look.y() + az * look.z();
            if (ahead < -3 || Math.abs(ax * beside.x() + ay * beside.y() + az * beside.z()) > ahead * tx + 3 * (1 + tx)
                    || Math.abs(ax * above.x() + ay * above.y() + az * above.z()) > ahead * ty + 3 * (1 + ty)) {
                continue; // out of the picture
            }
            closely[i] = (byte) (away < CLOSE * CLOSE ? 0 : away < MIDDLING * MIDDLING ? 1 : 2);
            many[closely[i]]++;
        }
        // Each kind has blocks of numbers of its own, one after another.
        int part = 0;
        int[] from = new int[3];
        java.util.Arrays.fill(each, 0);
        for (int close = 0; close < 3; close++) {
            from[close] = part * ThrongShader.EACH;
            for (int left = many[close]; left > 0 && part < parts.length; left -= ThrongShader.EACH, part++) {
                each[part] = Math.min(left, ThrongShader.EACH);
                which[part] = close;
                parts[part] = buffer.slice((long) part * ThrongShader.EACH * 32, ThrongShader.EACH * 32L);
            }
            drawn += many[close];
        }
        if (drawn == 0) {
            return;
        }
        try (GpuBufferSlice.MappedView view = buffer.slice(0, (long) part * ThrongShader.EACH * 32).map(false, true)) {
            java.nio.ByteBuffer to = view.data().order(java.nio.ByteOrder.nativeOrder());
            int start = to.position();
            for (int i = 0; i < highest; i++) {
                if (closely[i] < 0) {
                    continue;
                }
                int at = start + from[closely[i]]++ * 32, bits = flags[i] & 255, dying = bits >> 1 & 31, own = looks[i];
                if (at + 32 > to.limit()) {
                    continue;
                }
                float fall = dying == 0 ? 0 : Math.min(1, Mth.sqrt(Math.max(0.05F, (dying + k * every - 1) / 20.0F * 1.6F)));
                float up = 0;
                if (hop[i] > 0) {
                    float p = hop[i] / 12;
                    up = 5.0F * p * (1 - p);
                }
                to.putFloat(at, x[i] + ox).putFloat(at + 4, y[i] + up + oy).putFloat(at + 8, z[i] + oz).putFloat(at + 12, yaw[i] * Mth.DEG_TO_RAD);
                to.putFloat(at + 16, walked[i] + i).putFloat(at + 20, pace[i]);
                to.putFloat(at + 24, (skin[i] & 255) + ((bits & 1) != 0 ? 256 : 0) + ((bits & 64) != 0 ? 512 : 0) + ((own & 2) != 0 ? 1024 : 0) + ((own & 1) != 0 ? 2048 : 0));
                to.putFloat(at + 28, fall);
            }
        }
    }

    /** In the level's own pass, before the blocks. */
    public static void draw(RenderPass pass, Matrix4fc view) {
        DynamicTexture faces = texture;
        if (drawn == 0 || model[0] == null || faces == null) {
            return;
        }
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(view), new Vector4f(1, 1, 1, 1));
        RenderSystem.AutoStorageIndexBuffer order = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer index = order.getBuffer(indices[0]);
        pass.pushDebugGroup(() -> "Far soldiers");
        pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.INCARI_THRONG));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        pass.setUniform("Sampler0", faces.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        Minecraft.getInstance().gameRenderer.incariBindLightmap(pass);
        pass.setIndexBuffer(index, order.type());
        for (int i = 0; i < parts.length; i++) {
            GpuBuffer mesh = model[which[i]];
            if (each[i] > 0 && mesh != null) {
                if (i == 0 || which[i] != which[i - 1]) {
                    pass.setVertexBuffer(0, mesh.slice());
                }
                pass.setUniform("ThrongMen", parts[i]);
                pass.drawIndexed(indices[which[i]], each[i], 0, 0, 0);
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

    private static final @Nullable NativeImage[] plate = new NativeImage[2], legs = new NativeImage[2];
    /** What the light of an enchantment does to the dark armour, seen from any way off. */
    private static final int GLINT = 0x070311;

    private static void paint() throws IOException {
        NativeImage all = sheet;
        if (all == null) {
            if (!MissionSkins.loaded()) {
                return;
            }
            all = new NativeImage(16 * 64, 16 * 64, true);
            sheet = all;
            String[] kinds = {"diamond", "netherite"};
            for (int kind = 0; kind < 2; kind++) {
                plate[kind] = load("entity/equipment/humanoid/" + kinds[kind]);
                legs[kind] = load("entity/equipment/humanoid_leggings/" + kinds[kind]);
                try (NativeImage sword = load("item/" + kinds[kind] + "_sword"); NativeImage guard = load("entity/shield/shield_base");
                        NativeImage cloth = load("entity/shield/base"); NativeImage flower = load("entity/shield/flower")) {
                    int tx = 120 % 16 * 64, ty = 120 / 16 * 64 + kind * 512;
                    over(all, tx + 32, ty, sword, 0, 0, 16, 16, 0xFFFFFF);
                    if (kind == 0) { // nobody sees the second army's shields, or who's behind them
                        over(all, tx, ty, guard, 0, 0, 32, 32, 0xFFFFFF);
                        over(all, tx, ty, cloth, 0, 0, 32, 32, 0xF9FFFE);
                        over(all, tx, ty, flower, 0, 0, 32, 32, 0xFED83D);
                    }
                }
            }
            return;
        }
        for (int i = 0; i < 4 && painted < Army.FACES; i++, painted++) {
            NativeImage own = MissionSkins.pixels(painted);
            if (own == null) {
                own = MissionSkins.pixels(0);
            }
            for (int kind = 0; kind < 2; kind++) {
                int tx = painted % 16 * 64, ty = painted / 16 * 64 + kind * 512;
                NativeImage metal = plate[kind], trousers = legs[kind];
                if (own != null && kind == 0) { // the others have drunk invisibility: there's only what they wear
                    over(all, tx, ty, own, 0, 0, 64, 64, 0xFFFFFF);
                    over(all, tx, ty, own, 32, 0, 32, 16, 0xFFFFFF); // hair and hats
                }
                if (metal == null || trousers == null) {
                    continue;
                }
                glint = kind == 0 ? 0 : GLINT;
                over(all, tx, ty, trousers, 0, 16, 16, 16, 0xFFFFFF, 0, 16);
                over(all, tx, ty, trousers, 0, 16, 16, 16, 0xFFFFFF, 16, 48);
                over(all, tx, ty, metal, 0, 0, 64, 32, 0xFFFFFF);
                over(all, tx, ty, metal, 0, 16, 16, 16, 0xFFFFFF, 16, 48);
                over(all, tx, ty, metal, 40, 16, 16, 16, 0xFFFFFF, 32, 48);
                glint = 0;
            }
            if (own != null) {
                own.close();
            }
        }
        if (painted >= Army.FACES) {
            for (int kind = 0; kind < 2; kind++) {
                NativeImage metal = plate[kind], trousers = legs[kind];
                if (metal != null && trousers != null) {
                    metal.close();
                    trousers.close();
                }
                plate[kind] = null;
                legs[kind] = null;
            }
            sheet = null;
            texture = new DynamicTexture(() -> "Far soldiers", all);
            LOGGER.info("[Unstable] The far soldiers' sheet is ready");
        }
    }

    private static int glint;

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
                if (glint != 0) {
                    r = Math.min(255, r + (glint >> 16 & 255));
                    g = Math.min(255, g + (glint >> 8 & 255));
                    b = Math.min(255, b + (glint & 255));
                }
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

    // Which of a box's faces: front, back, the two sides, top, bottom.
    private static final int ALL = 63, ROUND = 15, FACE = 3;

    private static void build(int close) {
        try (ByteBufferBuilder room = new ByteBufferBuilder(16384)) {
            BufferBuilder out = new BufferBuilder(room, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            boolean whole = close == 0, far = close == 2;
            box(out, 0, -4, -8, -4, 8, 8, 8, 0.8F, 0, 0, whole ? ALL : ROUND | 16);
            box(out, 1, -4, 0, -2, 8, 12, 4, 0.7F, 16, 16, whole ? ALL : FACE);
            box(out, 2, -3, -2, -2, 4, 12, 4, 0.6F, 40, 16, whole ? ALL : far ? FACE | 4 : FACE | 4 | 16);
            box(out, 3, -1, -2, -2, 4, 12, 4, 0.6F, 32, 48, whole ? ALL : far ? FACE | 8 : FACE | 8 | 16);
            box(out, 4, -2, 0, -2, 4, 12, 4, 0.45F, 0, 16, whole ? ALL : far ? FACE | 4 : ROUND);
            box(out, 5, -2, 0, -2, 4, 12, 4, 0.45F, 16, 48, whole ? ALL : far ? FACE | 8 : ROUND);
            // The shield, face forward, turned by the shader to where it's held.
            box(out, 7, -6, -11, -1, 12, 22, 1, 0, 0, 0, whole ? ALL : FACE);
            if (!far) {
                sword(out);
            }
            try (MeshData data = out.buildOrThrow()) {
                model[close] = RenderSystem.getDevice().createBuffer(() -> "Far soldier", GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
                indices[close] = data.drawState().indexCount();
            }
        }
    }

    private static final int SKY = 15 << 20;

    private static void point(BufferBuilder out, int part, float x, float y, float z, float u, float v, float nx, float ny, float nz) {
        out.addVertex(x / 16, y / 16, z / 16).setColor(-1).setUv(u / 64, v / 64).setUv1(part, 0).setLight(SKY).setNormal(nx, ny, nz);
    }

    /** A box as the game unfolds one from its texture. */
    private static void box(BufferBuilder out, int part, float x, float y, float z, int w, int h, int d, float grow, int u, int v, int faces) {
        float ax = x - grow, ay = y - grow, az = z - grow, bx = x + w + grow, by = y + h + grow, bz = z + d + grow;
        // front, back, the two sides, top, bottom
        if ((faces & 1) != 0) {
            side(out, part, ax, ay, az, bx, ay, az, bx, by, az, ax, by, az, u + d, v + d, w, h, 0, 0, -1);
        }
        if ((faces & 2) != 0) {
            side(out, part, bx, ay, bz, ax, ay, bz, ax, by, bz, bx, by, bz, u + d + w + d, v + d, w, h, 0, 0, 1);
        }
        if ((faces & 4) != 0) {
            side(out, part, ax, ay, bz, ax, ay, az, ax, by, az, ax, by, bz, u, v + d, d, h, -1, 0, 0);
        }
        if ((faces & 8) != 0) {
            side(out, part, bx, ay, az, bx, ay, bz, bx, by, bz, bx, by, az, u + d + w, v + d, d, h, 1, 0, 0);
        }
        if ((faces & 16) != 0) {
            side(out, part, ax, ay, bz, bx, ay, bz, bx, ay, az, ax, ay, az, u + d, v, w, d, 0, -1, 0);
        }
        if ((faces & 32) != 0) {
            side(out, part, ax, by, bz, bx, by, bz, bx, by, az, ax, by, az, u + d + w, v, w, d, 0, 1, 0);
        }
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
