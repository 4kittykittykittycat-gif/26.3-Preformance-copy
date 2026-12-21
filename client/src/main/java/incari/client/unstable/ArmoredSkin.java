package incari.client.unstable;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.InputStream;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The player's skin wearing armour, for the main menu's Inventory: no world is open there, so the
 * game's armour layers can't run. The armour's own textures are laid onto the skin's outer layer
 * (hat, jacket, sleeves and trousers unwrap the same way as the armour's boxes). Remade only when
 * the skin or a worn piece changes. Render thread.
 */
public final class ArmoredSkin {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("unstable", "skins/armored");

    private static String key = "";
    private static @Nullable PlayerSkin made;

    private ArmoredSkin() {}

    /** The skin with these item IDs worn: head, chest, legs, feet ("" for none). */
    public static PlayerSkin of(List<String> worn) {
        PlayerSkin base = LocalSkin.current();
        String wanted = base.body().texturePath() + "#" + LocalSkin.serial() + worn;
        PlayerSkin ready = made;
        if (ready != null && wanted.equals(key)) {
            return ready;
        }
        key = wanted;
        PlayerSkin next = base;
        if (worn.stream().anyMatch(id -> !material(id).isEmpty())) {
            try {
                next = dress(base, worn);
            } catch (Exception e) {
                LOGGER.warn("Couldn't dress the skin", e);
            }
        }
        made = next;
        return next;
    }

    private static PlayerSkin dress(PlayerSkin base, List<String> worn) throws java.io.IOException {
        boolean slim = base.model() == PlayerModelType.SLIM;
        NativeImage out = new NativeImage(64, 64, true);
        try (NativeImage own = LocalSkin.pixels(base)) {
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    out.setPixel(x, y, own.getPixel(x, y));
                }
            }
        }
        // Inside out: trousers, boots, chestplate, helmet.
        String legs = material(worn.get(2));
        if (!legs.isEmpty()) {
            try (NativeImage armour = layer("humanoid_leggings", legs)) {
                int tint = tint(legs);
                box(armour, out, 16, 16, 16, 32, 8, 4, 8, false, tint);
                box(armour, out, 0, 16, 0, 32, 4, 4, 4, false, tint);
                box(armour, out, 0, 16, 0, 48, 4, 4, 4, true, tint);
            }
        }
        String feet = material(worn.get(3));
        if (!feet.isEmpty()) {
            try (NativeImage armour = layer("humanoid", feet)) {
                int tint = tint(feet);
                box(armour, out, 0, 16, 0, 32, 4, 4, 4, false, tint);
                box(armour, out, 0, 16, 0, 48, 4, 4, 4, true, tint);
            }
        }
        String chest = material(worn.get(1));
        if (!chest.isEmpty()) {
            try (NativeImage armour = layer("humanoid", chest)) {
                int tint = tint(chest);
                int arm = slim ? 3 : 4;
                box(armour, out, 16, 16, 16, 32, 8, 4, 8, false, tint);
                box(armour, out, 40, 16, 40, 32, 4, 4, arm, false, tint);
                box(armour, out, 40, 16, 48, 48, 4, 4, arm, true, tint);
            }
        }
        String head = material(worn.get(0));
        if (!head.isEmpty()) {
            try (NativeImage armour = layer("humanoid", head)) {
                cube(armour, out, 0, 0, 32, 0, 8, 8, 8, 8, false, tint(head));
            }
        }
        Minecraft.getInstance().getTextureManager().register(TEXTURE, new DynamicTexture(TEXTURE::toString, out));
        return PlayerSkin.insecure(new ClientAsset.ResourceTexture(TEXTURE, TEXTURE), null, null, base.model());
    }

    private static NativeImage layer(String kind, String material) throws java.io.IOException {
        Identifier path = Identifier.withDefaultNamespace("textures/entity/equipment/" + kind + "/" + material + ".png");
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(path)) {
            return NativeImage.read(in);
        }
    }

    /** The armour texture's name for an item ID, or "" for anything that isn't armour. */
    private static String material(String id) {
        String path = id.substring(id.indexOf(':') + 1);
        if (path.equals("turtle_helmet")) {
            return "turtle_scute";
        }
        for (String piece : new String[] {"_helmet", "_chestplate", "_leggings", "_boots"}) {
            if (path.endsWith(piece)) {
                String name = path.substring(0, path.length() - piece.length());
                return name.equals("golden") ? "gold" : name;
            }
        }
        return "";
    }

    private static int tint(String material) {
        return material.equals("leather") ? 0xA06540 : 0xFFFFFF;
    }

    /** A 12-high box (body, arm or leg). */
    private static void box(NativeImage from, NativeImage to, int sx, int sy, int dx, int dy, int w, int d, int toW, boolean mirror, int tint) {
        cube(from, to, sx, sy, dx, dy, w, d, 12, toW, mirror, tint);
    }

    /** One box's unwrapped faces: {@code w} wide, {@code d} deep, {@code h} high, onto one {@code toW} wide; mirrored for the left limbs. */
    private static void cube(NativeImage from, NativeImage to, int sx, int sy, int dx, int dy, int w, int d, int h, int toW, boolean mirror, int tint) {
        face(from, to, sx + d, sy, w, dx + d, dy, toW, d, mirror, tint);
        face(from, to, sx + d + w, sy, w, dx + d + toW, dy, toW, d, mirror, tint);
        int right = sx, left = sx + d + w;
        face(from, to, mirror ? left : right, sy + d, d, dx, dy + d, d, h, mirror, tint);
        face(from, to, sx + d, sy + d, w, dx + d, dy + d, toW, h, mirror, tint);
        face(from, to, mirror ? right : left, sy + d, d, dx + d + toW, dy + d, d, h, mirror, tint);
        face(from, to, sx + d + w + d, sy + d, w, dx + d + toW + d, dy + d, toW, h, mirror, tint);
    }

    private static void face(NativeImage from, NativeImage to, int sx, int sy, int sw, int dx, int dy, int dw, int h, boolean mirror, int tint) {
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < dw; x++) {
                // A narrower face (slim arms) keeps its edges and leaves out a middle column.
                int column = dw < sw && x >= dw / 2 + 1 ? x + sw - dw : x;
                int pixel = from.getPixel(sx + (mirror ? sw - 1 - column : column), sy + y);
                if (pixel >>> 24 > 127) {
                    to.setPixel(dx + x, dy + y, 0xFF000000 | multiply(pixel, tint));
                }
            }
        }
    }

    private static int multiply(int color, int tint) {
        int r = (color >> 16 & 255) * (tint >> 16 & 255) / 255;
        int g = (color >> 8 & 255) * (tint >> 8 & 255) / 255;
        int b = (color & 255) * (tint & 255) / 255;
        return r << 16 | g << 8 | b;
    }
}
