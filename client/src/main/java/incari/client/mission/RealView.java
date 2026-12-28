package incari.client.mission;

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
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import incari.client.unstable.MenuBridge;
import incari.client.unstable.Unstable;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The great maps themselves where their chunks aren't drawn: every block face the scenes' cameras can
 * see, found once beforehand (tools/maps/real), merged, with the blocks' own pictures and light. Sixteen
 * blocks at a time it gives way to the real thing, just as that's drawn: so a scene shows the whole
 * place however small the render distance is, and costs a few draws of one still mesh. What none
 * of them can see, and the land past the map, is {@link FarView}'s. Render thread.
 */
public final class RealView {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Quads made a frame while it's being put together. */
    private static final int SLICE = 30_000;
    private static final float[] SHADE = {0.6F, 0.6F, 1.0F, 0.5F, 0.8F, 0.8F};

    private static final Map<Region, RealView> VIEWS = new HashMap<>();
    private static @Nullable RealView now;

    private final Region region;
    private byte[] data = new byte[0];
    private int at;
    private int left, top, bottom, width, depth;
    /** Each material's picture on the game's sheet, and its tint. */
    private int[] pictures = new int[0];
    private int[] tints = new int[0];
    private boolean failed;
    private @Nullable ByteBufferBuilder room;
    private @Nullable BufferBuilder out;
    private @Nullable GpuBuffer mesh;
    /** Each group's corner in blocks, and its first quad and how many. */
    private int[] groups = new int[0];
    private int count;
    private int quads;
    /** How many of each group's quads look each way (east, west, up, down, south, north), and how many aren't whole faces. */
    private int[] ways = new int[0];
    /** What of it can be seen at all from each part of the council's yard (tools/maps/real/vis.c): a byte a group, a bit a way. */
    private byte[] seen = new byte[0];
    private boolean seenAsked;
    private static final int CELL = 48, CELLS = 5;
    /** The most quads one draw may have. */
    private int widest = 1;
    private int drawn;
    /** The pieces the game hasn't drawn itself, as of the last look. */
    private boolean[] wanted = new boolean[0];
    /** The council's floor, whose blocks the strikes take: each column's material, and the mesh of what's left of it. */
    private short @Nullable [] floor;
    private @Nullable GpuBuffer pit;
    private int pitQuads;
    private int[] pitRuns = new int[0];
    private int holes = -1;
    private static final int AREA = 120, ACROSS = AREA * 2, PIECES = ACROSS / 16 + 1;

    private RealView(Region region) {
        this.region = region;
    }

    /** Whether a region's is ready to draw (or never will be). */
    static boolean ready(Region region) {
        RealView view = VIEWS.computeIfAbsent(region, RealView::new);
        wantedAt = net.minecraft.util.Util.getMillis();
        return view.failed || view.mesh != null || view.load();
    }

    /** Whether a column's land is this one's to draw. */
    static boolean covers(Region region, int x, int z, int cell) {
        RealView view = VIEWS.get(region);
        return view != null && view.mesh != null && x >= region.x + view.left && z >= region.z + view.top
                && x + cell <= region.x + view.left + view.width && z + cell <= region.z + view.top + view.depth;
    }

    /** Nothing of it's wanted for now. */
    static void rest() {
        now = null;
    }

    static boolean shown() {
        return now != null;
    }

    private static long wantedAt;

    /** Only one map's is kept, and not for long after its last scene: they're a few megabytes each. */
    static void forget() {
        if (net.minecraft.util.Util.getMillis() - wantedAt < 30_000) {
            return; // a scene's about to begin, or only just over
        }
        now = null;
        VIEWS.values().removeIf(view -> {
            if (view.mesh != null) {
                view.close();
                return true;
            }
            return false;
        });
    }

    private void close() {
        if (this.mesh != null) {
            this.mesh.close();
            this.mesh = null;
        }
        if (this.pit != null) {
            this.pit.close();
            this.pit = null;
        }
    }

    // Reading it.

    private int u8() {
        return this.data[this.at++] & 255;
    }

    private int u16() {
        return this.u8() << 8 | this.u8();
    }

    private boolean load() {
        try {
            if (this.data.length == 0 && !this.open()) {
                return this.failed;
            }
            this.more();
        } catch (RuntimeException | DataFormatException e) {
            this.failed = true;
            LOGGER.error("[Unstable] The true land of {} can't be read", this.region.root, e);
        }
        return this.failed || this.mesh != null;
    }

    private boolean open() throws DataFormatException {
        Minecraft minecraft = Minecraft.getInstance();
        MenuBridge bridge = Unstable.bridge();
        String packed = bridge == null ? "-" : bridge.asset(this.region.root.substring("/incari-".length()) + ".real");
        if (packed.isEmpty() || minecraft.level == null || minecraft.player == null) {
            return false;
        }
        if (packed.equals("-")) {
            this.failed = true;
            return false;
        }
        Inflater inflater = new Inflater();
        inflater.setInput(Base64.getDecoder().decode(packed));
        java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream(1 << 20);
        byte[] some = new byte[1 << 16];
        while (!inflater.finished()) {
            int got = inflater.inflate(some);
            if (got == 0 && inflater.needsInput()) {
                break;
            }
            all.write(some, 0, got);
        }
        inflater.end();
        this.data = all.toByteArray();
        this.left = this.u16();
        this.top = this.u16();
        this.bottom = this.u16();
        int materials = this.u16();
        this.pictures = new int[materials];
        this.tints = new int[materials];
        TextureAtlas atlas = (TextureAtlas) minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        GpuTextureView view = atlas.getTextureView();
        BlockPos here = minecraft.player.blockPosition();
        int[] tint = {0xFFFFFF, BiomeColors.getAverageGrassColor(minecraft.level, here), BiomeColors.getAverageFoliageColor(minecraft.level, here),
                BiomeColors.getAverageWaterColor(minecraft.level, here)};
        for (int i = 0; i < materials; i++) {
            this.tints[i] = tint[this.u8()] & 0xFFFFFF;
            int length = this.u8();
            TextureAtlasSprite sprite = atlas.getSprite(Identifier.withDefaultNamespace(new String(this.data, this.at, length, StandardCharsets.UTF_8)));
            this.at += length;
            this.pictures[i] = Math.round(sprite.getU0() * view.getWidth(0)) << 16 | Math.round(sprite.getV0() * view.getHeight(0));
        }
        this.width = this.u16();
        this.depth = this.u16();
        this.groups = new int[4000];
        this.ways = new int[5600];
        this.room = new ByteBufferBuilder(1 << 22);
        this.out = new BufferBuilder(this.room, PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK);
        if (this.region == Region.COUNCIL) {
            this.floor = new short[ACROSS * ACROSS];
            java.util.Arrays.fill(this.floor, (short) -1);
        }
        return true;
    }

    /** A slice more of the mesh; the last one sends it to the graphics card. */
    private void more() {
        BufferBuilder to = this.out;
        if (to == null) {
            return;
        }
        int until = this.quads + SLICE;
        while (this.at < this.data.length && this.quads < until) {
            int gx = this.u8() * 16, gz = this.u8() * 16, gy = this.u8() * 16, n = this.u16(), small = this.u16();
            if (this.count * 5 + 5 > this.groups.length) {
                this.groups = java.util.Arrays.copyOf(this.groups, this.groups.length * 2);
                this.ways = java.util.Arrays.copyOf(this.ways, this.ways.length * 2);
            }
            int begins = this.quads;
            for (int i = 0; i < n; i++) {
                int way = this.data[this.at] >> 4 & 15, had = this.quads;
                this.quad(to, gx, gy, gz);
                this.ways[this.count * 7 + way] += this.quads - had;
            }
            for (int i = 0; i < small; i++) {
                this.small(to, gx, gy, gz);
            }
            this.ways[this.count * 7 + 6] = small;
            this.widest = Math.max(this.widest, this.quads - begins);
            int g = this.count++ * 5;
            this.groups[g] = this.region.x + this.left + gx;
            this.groups[g + 1] = this.bottom + gy;
            this.groups[g + 2] = this.region.z + this.top + gz;
            this.groups[g + 3] = begins;
            this.groups[g + 4] = this.quads - begins;
        }
        if (this.at >= this.data.length) {
            try (MeshData made = to.buildOrThrow()) {
                this.mesh = RenderSystem.getDevice().createBuffer(() -> "True land", GpuBuffer.USAGE_VERTEX, made.vertexBuffer());
            }
            if (this.room != null) {
                this.room.close();
            }
            this.room = null;
            this.out = null;
            this.data = new byte[1];
            LOGGER.info("[Unstable] The true land of {}: {} quads in {} pieces", this.region.root, this.quads, this.count);
        }
    }

    private void quad(BufferBuilder to, int gx, int gy, int gz) {
        int first = this.u8(), corner = this.u8(), size = this.u8();
        int packed = this.u8() << 12 | this.u8() << 4;
        packed |= this.u8();
        int corners = this.u8();
        int way = first >> 4, p = first & 15, a = corner & 15, b = corner >> 4, w = (size & 15) + 1, h = (size >> 4) + 1;
        int material = packed >> 4;
        float light = (packed & 15) / 15.0F;
        // The game's own curve from light to brightness.
        light = 0.05F + 0.95F * light / (4 - 3 * light);
        float x = gx, y = gy, z = gz;
        short[] flat = this.floor;
        if (flat != null && way == 2 && gy + p + this.bottom == Mth.floor(Council.MIDDLE.y) - 1) {
            int fx = this.region.x + this.left + gx - Mth.floor(Council.MIDDLE.x) + AREA, fz = this.region.z + this.top + gz - Mth.floor(Council.MIDDLE.z) + AREA;
            if (fx >= 0 && fz >= 0 && fx + 16 <= ACROSS && fz + 16 <= ACROSS) {
                for (int dz = b; dz < b + h; dz++) {
                    for (int dx = a; dx < a + w; dx++) {
                        flat[(fz + dz) * ACROSS + fx + dx] = (short) material;
                    }
                }
                return;
            }
        }
        this.face(to, way, x, y, z, p, a, b, w, h, material, light, corners);
        this.quads++;
    }

    private static int dim(int tint, float shade, int crowded) {
        float by = shade * (1 - 0.2F * crowded);
        return 0xFF000000 | (int) ((tint >> 16 & 255) * by) << 16 | (int) ((tint >> 8 & 255) * by) << 8 | (int) ((tint & 255) * by);
    }

    /** A face of anything that isn't a whole block (a stair, a fence, a flower): any four corners, and see-through where its picture is. */
    private void small(BufferBuilder to, int gx, int gy, int gz) {
        int material = this.u16();
        int tint = this.tints[material], picture = this.pictures[material];
        int colour = dim(tint, this.u8() / 255.0F, 0) & 0xFFFFFF | 0x80000000;
        int corner = this.at, uv = this.at + 24;
        for (int i = 0; i < 4; i++) {
            this.at = corner + i * 6;
            float x = gx + (this.u16() - 1024) / 512.0F, y = gy + (this.u16() - 1024) / 512.0F, z = gz + (this.u16() - 1024) / 512.0F;
            this.at = uv + i * 2;
            point(to, x, y, z, this.u8() / 128.0F, this.u8() / 128.0F, colour, picture);
        }
        this.quads++;
    }

    /** One face: which way it looks, its corner's plane and place in it, and how many blocks across and up. */
    private void face(BufferBuilder to, int way, float x, float y, float z, int p, int a, int b, int w, int h, int material, float light, int corners) {
        int tint = this.tints[material], picture = this.pictures[material];
        float shade = SHADE[way] * light;
        // The game's own shading in the corners: a fifth darker for each block that crowds one.
        int low = dim(tint, shade, corners & 3), lowRight = dim(tint, shade, corners >> 2 & 3), high = dim(tint, shade, corners >> 4 & 3), highRight = dim(tint, shade, corners >> 6 & 3);
        if (way < 2) {
            float at = x + p + (way == 0 ? 1 : 0), y0 = y + b, y1 = y0 + h, z0 = z + a, z1 = z0 + w;
            boolean turned = way == 0;
            point(to, at, y1, turned ? z1 : z0, 0, 0, turned ? highRight : high, picture);
            point(to, at, y0, turned ? z1 : z0, 0, h, turned ? lowRight : low, picture);
            point(to, at, y0, turned ? z0 : z1, w, h, turned ? low : lowRight, picture);
            point(to, at, y1, turned ? z0 : z1, w, 0, turned ? high : highRight, picture);
        } else if (way < 4) {
            float at = y + p + (way == 2 ? 1 : 0), x0 = x + a, x1 = x0 + w, z0 = z + b, z1 = z0 + h;
            point(to, x0, at, z0, 0, 0, low, picture);
            point(to, x0, at, z1, 0, h, high, picture);
            point(to, x1, at, z1, w, h, highRight, picture);
            point(to, x1, at, z0, w, 0, lowRight, picture);
        } else {
            float at = z + p + (way == 4 ? 1 : 0), x0 = x + a, x1 = x0 + w, y0 = y + b, y1 = y0 + h;
            boolean turned = way == 5;
            point(to, turned ? x1 : x0, y1, at, 0, 0, turned ? highRight : high, picture);
            point(to, turned ? x1 : x0, y0, at, 0, h, turned ? lowRight : low, picture);
            point(to, turned ? x0 : x1, y0, at, w, h, turned ? low : lowRight, picture);
            point(to, turned ? x0 : x1, y1, at, w, 0, turned ? high : highRight, picture);
        }
    }

    private static void point(BufferBuilder to, float x, float y, float z, float u, float v, int colour, int picture) {
        to.addVertex(x, y, z).setColor(colour).setUv(u, v).setUv2(picture >>> 16, picture & 0xFFFF);
    }

    // The council's floor, holes and all.

    private void dig(String times, double[] out, int stage) {
        short[] flat = this.floor;
        if (flat == null || this.holes == stage) {
            return;
        }
        this.holes = stage;
        int stone = 0;
        for (int i = flat.length / 2 + ACROSS / 2; i < flat.length; i++) {
            if (flat[i] >= 0) {
                stone = this.stone(flat[i]);
                break;
            }
        }
        int[] down = new int[flat.length], field = Scars.field(times, out);
        for (int z = 0; z < ACROSS; z++) {
            for (int x = 0; x < ACROSS; x++) {
                down[z * ACROSS + x] = flat[z * ACROSS + x] < 0 ? 0 : field[z * Scars.SIDE + x];
            }
        }
        float ox = (float) (Mth.floor(Council.MIDDLE.x) - AREA - this.region.x - this.left), oz = (float) (Mth.floor(Council.MIDDLE.z) - AREA - this.region.z - this.top);
        float top = Mth.floor(Council.MIDDLE.y) - this.bottom;
        this.pitQuads = 0;
        // Piece by piece as the game's own sections lie, so one's drawn just where the game has none.
        int offX = Math.floorMod(Mth.floor(Council.MIDDLE.x) - AREA, 16), offZ = Math.floorMod(Mth.floor(Council.MIDDLE.z) - AREA, 16);
        this.pitRuns = new int[PIECES * PIECES * 6];
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 20)) {
            BufferBuilder to = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK);
            for (int pz = 0; pz < PIECES; pz++) {
                for (int px = 0; px < PIECES; px++) {
                    int begins = this.pitQuads, x0 = Math.max(0, px * 16 - offX), x1 = Math.min(ACROSS, px * 16 - offX + 16), z0 = Math.max(0, pz * 16 - offZ), z1 = Math.min(ACROSS, pz * 16 - offZ + 16);
                    // Its floor, then its sides a way at a time.
                    int g = (pz * PIECES + px) * 6;
                    this.pitRuns[g] = begins;
                    for (int look = 0; look < 5; look++) {
                        int had = this.pitQuads;
                        for (int z = z0; z < z1; z++) {
                            for (int x = x0; x < x1; x++) {
                                int i = z * ACROSS + x, d = down[i], what = flat[i], run = 1;
                                if (look == 0) {
                                    if (what >= 0) {
                                        while (x + run < x1 && down[i + run] == d && (d > 0 ? flat[i + run] >= 0 : flat[i + run] == what)) {
                                            run++;
                                        }
                                        this.face(to, 2, ox + x, top - d - 1, oz + z, 0, 0, 0, run, 1, d > 0 ? stone : what, d > 1 ? 0.92F : 1, 0);
                                        this.pitQuads++;
                                    }
                                    x += run - 1;
                                    continue;
                                }
                                // Wherever the ground beside it's gone: under whatever stands there too.
                                int way = look < 3 ? look - 1 : look + 1;
                                int nx = x + (way == 0 ? 1 : way == 1 ? -1 : 0), nz = z + (way == 4 ? 1 : way == 5 ? -1 : 0);
                                int beside = nx < 0 || nz < 0 || nx >= ACROSS || nz >= ACROSS ? 0 : down[nz * ACROSS + nx];
                                if (beside > d) {
                                    this.face(to, way, ox + x, top - beside, oz + z, 0, 0, 0, 1, beside - d, stone, 0.85F, 0);
                                    this.pitQuads++;
                                }
                            }
                        }
                        this.pitRuns[g + 1 + look] = this.pitQuads - had;
                    }
                    this.widest = Math.max(this.widest, this.pitQuads - begins);
                }
            }
            GpuBuffer old = this.pit;
            this.pit = null;
            try (MeshData made = to.build()) {
                if (made != null) {
                    this.pit = RenderSystem.getDevice().createBuffer(() -> "The circle's floor", GpuBuffer.USAGE_VERTEX, made.vertexBuffer());
                }
            }
            if (old != null) {
                old.close();
            }
        }
    }

    private int stone(int other) {
        TextureAtlasSprite sprite = ((TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS)).getSprite(Identifier.withDefaultNamespace("block/stone"));
        GpuTextureView view = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
        int picture = Math.round(sprite.getU0() * view.getWidth(0)) << 16 | Math.round(sprite.getV0() * view.getHeight(0));
        for (int i = 0; i < this.pictures.length; i++) {
            if (this.pictures[i] == picture) {
                return i;
            }
        }
        return other;
    }

    // Each frame.

    /** Which of it is wanted: whatever the game itself hasn't drawn. */
    static void prepare(Region region, String times, double[] out, int stage) {
        now = null;
        if (!ready(region)) {
            return;
        }
        RealView view = VIEWS.get(region);
        if (view == null || view.mesh == null) {
            return;
        }
        now = view;
        view.dig(times, out, stage);
    }

    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet DRAWN = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    private void choose() {
        Minecraft minecraft = Minecraft.getInstance();
        // Not only what's built: from a camera in the sky the game leaves out sections it takes to be hidden.
        DRAWN.clear();
        minecraft.levelRenderer.incariDrawn(DRAWN);
        if (this.wanted.length < this.count) {
            this.wanted = new boolean[this.count];
        }
        for (int i = 0; i < this.count; i++) {
            int g = i * 5, x = this.groups[g] + 8, y = this.groups[g + 1] + 8, z = this.groups[g + 2] + 8;
            this.wanted[i] = this.groups[g + 4] > 0 && !DRAWN.contains(net.minecraft.core.SectionPos.asLong(x >> 4, y >> 4, z >> 4));
        }
    }

    private static final int FAR = 128, COMMAND = 20;
    private final int[] heads = new int[FAR + 1];
    private int[] near = new int[0], where = new int[0];
    private static java.nio.ByteBuffer commands = java.nio.ByteBuffer.allocateDirect(1 << 14).order(java.nio.ByteOrder.nativeOrder());
    private static @Nullable GpuBuffer orders;

    /** Whether a ball that wide, there from the camera, may be in the picture. */
    private static boolean seen(Matrix4fc view, float tx, float ty, float x, float y, float z, float r) {
        float ahead = -(x * view.m02() + y * view.m12() + z * view.m22());
        if (ahead < -r) {
            return false;
        }
        float right = Math.abs(x * view.m00() + y * view.m10() + z * view.m20()), up = Math.abs(x * view.m01() + y * view.m11() + z * view.m21());
        return right - ahead * tx < r * (1 + tx) && up - ahead * ty < r * (1 + ty);
    }

    /** What of that is in the picture, nearest first: what's behind it then costs next to nothing. */
    private void aim(Matrix4fc view, float tx, float ty, Vec3 camera) {
        int most = Math.min(this.count, this.wanted.length);
        if (this.near.length < most) {
            this.near = new int[this.count];
            this.where = new int[this.count];
        }
        java.util.Arrays.fill(this.heads, 0);
        this.drawn = 0;
        for (int i = 0; i < most; i++) {
            this.where[i] = -1;
            if (!this.wanted[i]) {
                continue;
            }
            int g = i * 5;
            float x = (float) (this.groups[g] + 8 - camera.x), y = (float) (this.groups[g + 1] + 8 - camera.y), z = (float) (this.groups[g + 2] + 8 - camera.z);
            if (seen(view, tx, ty, x, y, z, 17)) {
                this.where[i] = Math.min(FAR - 1, (int) (Mth.sqrt(x * x + y * y + z * z) / 12));
                this.heads[this.where[i] + 1]++;
                this.drawn++;
            }
        }
        for (int i = 0; i < FAR; i++) {
            this.heads[i + 1] += this.heads[i];
        }
        for (int i = 0; i < most; i++) {
            if (this.where[i] >= 0) {
                this.near[this.heads[this.where[i]]++] = i;
            }
        }
    }

    /** Where in {@link #seen} the part of the yard the camera's in begins, or -1 where all of it may be in sight (high up, or outside). */
    private int part(Vec3 camera) {
        if (this.region != Region.COUNCIL || camera.y < Council.MIDDLE.y - 14 || camera.y > Council.MIDDLE.y + 9 || !Council.inside(camera.x, camera.z, 1)) {
            return -1;
        }
        if (!this.seenAsked) {
            MenuBridge bridge = Unstable.bridge();
            String packed = bridge == null ? "-" : bridge.asset("council.vis");
            if (packed.isEmpty()) {
                return -1; // on its way
            }
            this.seenAsked = true;
            try {
                Inflater inflater = new Inflater();
                inflater.setInput(packed.equals("-") ? new byte[0] : Base64.getDecoder().decode(packed));
                byte[] all = new byte[this.count * CELLS * CELLS];
                int got = 0, some;
                while (got < all.length && (some = inflater.inflate(all, got, all.length - got)) > 0) {
                    got += some;
                }
                boolean whole = got == all.length && inflater.inflate(new byte[1]) == 0;
                inflater.end();
                this.seen = whole ? all : new byte[0];
                LOGGER.info("[Unstable] What the yard can see: {}", whole ? "known" : "not known, so all of it");
            } catch (IllegalArgumentException | DataFormatException e) {
                LOGGER.warn("[Unstable] What the yard can see isn't known, so all of it", e);
            }
        }
        if (this.seen.length == 0) {
            return -1;
        }
        int x = Mth.floor((camera.x - Region.COUNCIL.x - 492) / CELL), z = Mth.floor((camera.z - Region.COUNCIL.z - 374) / CELL);
        return x < 0 || z < 0 || x >= CELLS || z >= CELLS ? -1 : (z * CELLS + x) * this.count;
    }

    private static int order(int from, int quads) {
        if (quads == 0) {
            return 0;
        }
        if (commands.remaining() < COMMAND) {
            commands = java.nio.ByteBuffer.allocateDirect(commands.capacity() * 2).order(java.nio.ByteOrder.nativeOrder()).put(commands.flip());
        }
        commands.putInt(quads * 6).putInt(1).putInt(0).putInt(from * 4).putInt(0);
        return 1;
    }

    /** The whole blocks' faces that look the camera's way: the others are the backs of what's in front of them. */
    private int faces(Vec3 camera, int part) {
        int made = 0;
        for (int n = 0; n < this.drawn; n++) {
            int i = this.near[n], g = i * 5, from = this.groups[g + 3], quads = 0, ways = part < 0 ? 127 : this.seen[part + i];
            for (int way = 0; way < 6; way++) {
                int many = this.ways[i * 7 + way];
                boolean toward = switch (way) {
                    case 0 -> camera.x > this.groups[g];
                    case 1 -> camera.x < this.groups[g] + 16;
                    case 2 -> camera.y > this.groups[g + 1];
                    case 3 -> camera.y < this.groups[g + 1] + 16;
                    case 4 -> camera.z > this.groups[g + 2];
                    default -> camera.z < this.groups[g + 2] + 16;
                };
                if (toward && (ways >> way & 1) != 0 || !culls) {
                    quads += many;
                } else {
                    made += order(from, quads);
                    from += quads + many;
                    quads = 0;
                }
            }
            made += order(from, quads);
        }
        return made;
    }

    /** Everything else: seen from both sides. */
    private int smalls(int part) {
        int made = 0;
        for (int n = 0; n < this.drawn; n++) {
            int i = this.near[n], g = i * 5, many = this.ways[i * 7 + 6];
            if (culls && part >= 0 && (this.seen[part + i] & 64) == 0) {
                continue;
            }
            made += order(this.groups[g + 3] + this.groups[g + 4] - many, many);
        }
        return made;
    }

    private int floors(Matrix4fc view, float tx, float ty, Vec3 camera) {
        int made = 0, y = Mth.floor(Council.MIDDLE.y) - 1 >> 4;
        for (int g = 0; g < this.pitRuns.length; g += 6) {
            int x = (Mth.floor(Council.MIDDLE.x) - AREA >> 4) + g / 6 % PIECES, z = (Mth.floor(Council.MIDDLE.z) - AREA >> 4) + g / 6 / PIECES;
            if (!DRAWN.contains(net.minecraft.core.SectionPos.asLong(x, y, z))
                    && seen(view, tx, ty, (float) (x * 16 + 8 - camera.x), (float) (Council.MIDDLE.y - 16 - camera.y), (float) (z * 16 + 8 - camera.z), 48)) {
                int from = this.pitRuns[g];
                for (int look = 0; look < 5; look++) {
                    int many = this.pitRuns[g + 1 + look];
                    boolean toward = switch (look) {
                        case 0 -> true;
                        case 1 -> camera.x > x * 16;
                        case 2 -> camera.x < x * 16 + 16;
                        case 3 -> camera.z > z * 16;
                        default -> camera.z < z * 16 + 16;
                    };
                    if (toward || !culls) {
                        made += order(from, many);
                    }
                    from += many;
                }
            }
        }
        return made;
    }

    /** For a look at what leaving the backs out changes (the workshop's own check). */
    static boolean culls = true;

    private static int faceDraws, smallDraws, floorDraws;

    /** Before the level's pass: what of it is to be drawn. */
    public static void list(Matrix4fc view, Matrix4fc projection, Vec3 camera) {
        faceDraws = smallDraws = floorDraws = 0;
        RealView land = now;
        if (land == null || land.mesh == null) {
            return;
        }
        // By what's really about to be drawn this very frame: a camera that's just jumped leaves no gaps.
        land.choose();
        // A little wider than the picture: it sways as one walks, and tips when one's hit.
        float tx = 1.12F / Math.abs(projection.m00()), ty = 1.12F / Math.abs(projection.m11());
        land.aim(view, tx, ty, camera);
        commands.clear();
        int part = land.part(camera), faces = land.faces(camera, part), smalls = land.smalls(part), floors = land.pit == null ? 0 : land.floors(view, tx, ty, camera);
        int bytes = commands.position();
        if (bytes == 0) {
            return;
        }
        GpuBuffer list = orders;
        if (list == null || list.size() < bytes) {
            if (list != null) {
                list.close();
            }
            list = RenderSystem.getDevice().createBuffer(() -> "True land's draws", GpuBuffer.USAGE_INDIRECT_PARAMETERS | GpuBuffer.USAGE_COPY_DST, commands.capacity());
            orders = list;
        }
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(list.slice(0, bytes), commands.flip());
        faceDraws = faces;
        smallDraws = smalls;
        floorDraws = floors;
    }

    private static void some(RenderPass pass, GpuBuffer list, int from, int many) {
        if (many > 0) {
            pass.drawIndexedIndirect(list.slice((long) from * COMMAND, (long) many * COMMAND), many);
        }
    }

    /** After the blocks, and only where there's nothing yet: what they hide isn't drawn at all. */
    public static void draw(RenderPass pass, Matrix4fc view, Vec3 camera, GpuSampler sampler) {
        RealView land = now;
        GpuBuffer list = orders;
        if (land == null || land.mesh == null || list == null || faceDraws + smallDraws + floorDraws == 0) {
            return;
        }
        float dx = (float) (land.region.x + land.left - camera.x), dy = (float) (land.bottom - camera.y), dz = (float) (land.region.z + land.top - camera.z);
        Matrix4f placed = new Matrix4f(view).translate(dx, dy, dz);
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(placed, new Vector4f(1, 1, 1, 1), new Vector3f(dx, dy, dz), new Matrix4f());
        RenderSystem.AutoStorageIndexBuffer order = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer index = order.getBuffer(land.widest * 6);
        pass.pushDebugGroup(() -> "True land");
        // The whole blocks first, whose picture never has holes in it: they hide things soonest.
        for (int round = 0; round < 2; round++) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(round == 0 ? RenderPipelines.INCARI_LAND_WHOLE : RenderPipelines.INCARI_LAND));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.setUniform("Sampler0", Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView(), sampler);
            pass.setIndexBuffer(index, order.type());
            if (round == 0 && floorDraws > 0 && land.pit != null) {
                pass.setVertexBuffer(0, land.pit.slice());
                some(pass, list, faceDraws + smallDraws, floorDraws);
            }
            pass.setVertexBuffer(0, land.mesh.slice());
            some(pass, list, round == 0 ? 0 : faceDraws, round == 0 ? faceDraws : smallDraws);
        }
        pass.popDebugGroup();
    }
}
