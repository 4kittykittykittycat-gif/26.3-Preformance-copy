package incari.client.mission;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

/**
 * A skin's second layer with real depth, for the story's three: each pixel of it a small raised block,
 * instead of a flat shell round the body. Built once a skin; the flat layer is hidden for them
 * (AvatarRenderer). Client, render thread.
 */
public final class DeepSkin extends RenderLayer<AvatarRenderState, PlayerModel> {

    /** How far a pixel stands out, in the model's sixteenths, and how far the first is off the body. */
    private static final float DEPTH = 0.75F, GAP = 0.02F;
    /** Faces of eleven numbers: four corners would repeat, so x0 y0 z0 x1 y1 z1, the side, u, v, and nothing more. */
    private static final int STRIDE = 9;
    private static final Map<Identifier, float[][]> BUILT = new HashMap<>();

    public DeepSkin(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
        super(parent);
    }

    public static boolean has(Identifier texture) {
        return MissionSkins.DEEP.containsKey(texture);
    }

    @Override
    public void submit(PoseStack poses, SubmitNodeCollector out, int light, AvatarRenderState state, float yRot, float xRot) {
        Identifier texture = state.skin.body().texturePath();
        NativeImage image = MissionSkins.DEEP.get(texture);
        if (image == null || state.isInvisible) {
            return;
        }
        float[][] parts = BUILT.computeIfAbsent(texture, k -> build(image));
        PlayerModel model = this.getParentModel();
        ModelPart[] on = {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        int overlay = OverlayTexture.pack(0.0F, state.hasRedOverlay);
        for (int i = 0; i < on.length; i++) {
            float[] boxes = parts[i];
            if (boxes.length == 0) {
                continue;
            }
            poses.pushPose();
            model.root().translateAndRotate(poses);
            on[i].translateAndRotate(poses);
            out.submitCustomGeometry(poses, RenderTypes.entityCutout(texture), (pose, to) -> {
                for (int b = 0; b < boxes.length; b += STRIDE) {
                    face(pose, to, boxes, b, light, overlay);
                }
            });
            poses.popPose();
        }
    }

    private static void face(PoseStack.Pose pose, VertexConsumer to, float[] f, int at, int light, int overlay) {
        float s = 1 / 16.0F;
        float x0 = f[at] * s, y0 = f[at + 1] * s, z0 = f[at + 2] * s, x1 = f[at + 3] * s, y1 = f[at + 4] * s, z1 = f[at + 5] * s, u = f[at + 7], v = f[at + 8];
        switch ((int) f[at + 6]) {
            case 0 -> quad(pose, to, x0, y0, z0, x0, y1, z0, x0, y1, z1, x0, y0, z1, -1, 0, 0, u, v, light, overlay);
            case 1 -> quad(pose, to, x1, y0, z1, x1, y1, z1, x1, y1, z0, x1, y0, z0, 1, 0, 0, u, v, light, overlay);
            case 2 -> quad(pose, to, x0, y0, z0, x0, y0, z1, x1, y0, z1, x1, y0, z0, 0, -1, 0, u, v, light, overlay);
            case 3 -> quad(pose, to, x0, y1, z1, x0, y1, z0, x1, y1, z0, x1, y1, z1, 0, 1, 0, u, v, light, overlay);
            case 4 -> quad(pose, to, x1, y0, z0, x1, y1, z0, x0, y1, z0, x0, y0, z0, 0, 0, -1, u, v, light, overlay);
            default -> quad(pose, to, x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1, 0, 0, 1, u, v, light, overlay);
        }
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer to, float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz,
            float dx, float dy, float dz, float nx, float ny, float nz, float u, float v, int light, int overlay) {
        to.addVertex(pose, ax, ay, az).setColor(-1).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        to.addVertex(pose, bx, by, bz).setColor(-1).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        to.addVertex(pose, cx, cy, cz).setColor(-1).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        to.addVertex(pose, dx, dy, dz).setColor(-1).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
    }

    private static float[][] build(NativeImage image) {
        return new float[][] {
            part(image, 32, 0, -4, -8, -4, 8, 8, 8),
            part(image, 16, 32, -4, 0, -2, 8, 12, 4),
            part(image, 40, 32, -3, -2, -2, 4, 12, 4),
            part(image, 48, 48, -1, -2, -2, 4, 12, 4),
            part(image, 0, 32, -2, 0, -2, 4, 12, 4),
            part(image, 0, 48, -2, 0, -2, 4, 12, 4),
        };
    }

    /** One limb's second layer: the skin's six faces round a box, as the game unfolds them. */
    private static float[] part(NativeImage image, int tx, int ty, float bx, float by, float bz, int w, int h, int d) {
        FloatArrayList out = new FloatArrayList();
        // side, texture corner, size; the direction each texel runs on the box.
        side(out, image, 4, tx + d, ty + d, w, h, bx, by, bz, w, h, d);
        side(out, image, 5, tx + d + w + d, ty + d, w, h, bx, by, bz, w, h, d);
        side(out, image, 0, tx, ty + d, d, h, bx, by, bz, w, h, d);
        side(out, image, 1, tx + d + w, ty + d, d, h, bx, by, bz, w, h, d);
        side(out, image, 2, tx + d, ty, w, d, bx, by, bz, w, h, d);
        side(out, image, 3, tx + d + w, ty, w, d, bx, by, bz, w, h, d);
        return out.toFloatArray();
    }

    private static boolean solid(NativeImage image, int x, int y, int x0, int y0, int w, int h) {
        return x >= x0 && y >= y0 && x < x0 + w && y < y0 + h && (image.getPixel(x, y) >>> 24) > 100;
    }

    private static void side(FloatArrayList out, NativeImage image, int side, int tx, int ty, int across, int down, float bx, float by, float bz, int w, int h, int d) {
        for (int j = 0; j < down; j++) {
            for (int i = 0; i < across; i++) {
                if (!solid(image, tx + i, ty + j, tx, ty, across, down)) {
                    continue;
                }
                float x0, y0, z0, x1, y1, z1;
                switch (side) {
                    case 4 -> { x0 = bx + i; y0 = by + j; z0 = bz - GAP - DEPTH; x1 = x0 + 1; y1 = y0 + 1; z1 = bz - GAP; }
                    case 5 -> { x0 = bx + w - 1 - i; y0 = by + j; z0 = bz + d + GAP; x1 = x0 + 1; y1 = y0 + 1; z1 = z0 + DEPTH; }
                    case 0 -> { x0 = bx - GAP - DEPTH; y0 = by + j; z0 = bz + d - 1 - i; x1 = bx - GAP; y1 = y0 + 1; z1 = z0 + 1; }
                    case 1 -> { x0 = bx + w + GAP; y0 = by + j; z0 = bz + i; x1 = x0 + DEPTH; y1 = y0 + 1; z1 = z0 + 1; }
                    case 2 -> { x0 = bx + i; y0 = by - GAP - DEPTH; z0 = bz + d - 1 - j; x1 = x0 + 1; y1 = by - GAP; z1 = z0 + 1; }
                    default -> { x0 = bx + i; y0 = by + h + GAP; z0 = bz + d - 1 - j; x1 = x0 + 1; y1 = y0 + DEPTH; z1 = z0 + 1; }
                }
                float u = (tx + i + 0.5F) / 64, v = (ty + j + 0.5F) / 64;
                boolean left = solid(image, tx + i - 1, ty + j, tx, ty, across, down), right = solid(image, tx + i + 1, ty + j, tx, ty, across, down);
                boolean over = solid(image, tx + i, ty + j - 1, tx, ty, across, down), under = solid(image, tx + i, ty + j + 1, tx, ty, across, down);
                for (int face = 0; face < 6; face++) {
                    boolean hidden = switch (side) {
                        case 4 -> face == 5 || face == 0 && left || face == 1 && right || face == 2 && over || face == 3 && under;
                        case 5 -> face == 4 || face == 1 && left || face == 0 && right || face == 2 && over || face == 3 && under;
                        case 0 -> face == 1 || face == 5 && left || face == 4 && right || face == 2 && over || face == 3 && under;
                        case 1 -> face == 0 || face == 4 && left || face == 5 && right || face == 2 && over || face == 3 && under;
                        case 2 -> face == 3 || face == 0 && left || face == 1 && right || face == 5 && over || face == 4 && under;
                        default -> face == 2 || face == 0 && left || face == 1 && right || face == 5 && over || face == 4 && under;
                    };
                    if (!hidden) {
                        for (float value : new float[] {x0, y0, z0, x1, y1, z1, face, u, v}) {
                            out.add(value);
                        }
                    }
                }
            }
        }
    }

}
