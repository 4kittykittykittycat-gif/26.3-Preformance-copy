package incari.client.mission;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import incari.client.unstable.MenuBridge;
import incari.client.unstable.Unstable;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.component.ResolvableProfile;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The campaign's people's skins, with no skin service: one sheet beside the page (tools/skins), cut up
 * as they're first seen. Their profile's name says which ({@link Skins}); past the sheet's end the
 * same ones come round again with their clothes' colours changed, so nobody in a crowd looks like
 * anybody else. The player's own skin is untouched (incari.client.unstable.LocalSkin). Client.
 */
public final class MissionSkins {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<String, Optional<PlayerSkin>> MADE = new HashMap<>();
    /** The 64 x 64 pixels of the skins drawn with depth (DeepSkin), by texture. */
    static final Map<Identifier, NativeImage> DEEP = new HashMap<>();
    private static @Nullable NativeImage sheet;
    private static boolean none;

    private MissionSkins() {}

    /** Asked for early, so it's there by the time anybody is. */
    static void prepare() {
        if (sheet != null || none) {
            return;
        }
        MenuBridge bridge = Unstable.bridge();
        String data = bridge == null ? "-" : bridge.asset("skins.png");
        if (data.isEmpty()) {
            return;
        }
        try {
            if (data.equals("-")) {
                throw new java.io.IOException("not beside the page");
            }
            sheet = NativeImage.read(Base64.getDecoder().decode(data));
        } catch (java.io.IOException | RuntimeException e) {
            none = true;
            LOGGER.warn("[Unstable] The skins couldn't be read: {}", e.toString());
        }
    }

    /** A campaign character's skin, or empty for anyone else (the game looks those up as usual). */
    public static Optional<PlayerSkin> forProfile(ResolvableProfile profile) {
        String name = profile.name().orElse("");
        int bar = name.indexOf('_');
        String kind = bar < 0 ? "" : name.substring(0, bar);
        if (!kind.equals("skin") && !kind.equals("law") && !kind.equals("trader") && !kind.equals("vip")) {
            return Optional.empty();
        }
        Optional<PlayerSkin> known = MADE.get(name);
        if (known != null) {
            return known;
        }
        prepare();
        NativeImage from = sheet;
        if (from == null) {
            return Optional.of(DefaultPlayerSkin.getDefaultSkin());
        }
        Optional<PlayerSkin> made;
        try {
            made = Optional.of(make(from, name, kind, Integer.parseInt(name.substring(bar + 1))));
        } catch (RuntimeException e) {
            LOGGER.warn("[Unstable] Couldn't make {}", name, e);
            made = Optional.of(DefaultPlayerSkin.getDefaultSkin());
        }
        MADE.put(name, made);
        return made;
    }

    static boolean loaded() {
        prepare();
        return sheet != null || none;
    }

    /** The nth person's skin alone, 64 by 64 (the caller closes it), or null without the sheet. */
    static @Nullable NativeImage pixels(int n) {
        NativeImage from = sheet;
        if (from == null) {
            return null;
        }
        int place = Skins.TRADERS + Math.floorMod(n, Skins.PEOPLE);
        return SkinTextureDownloader.processLegacySkin(cut(from, place % 16 * 64, place / 16 * 32, 32), "far " + n);
    }

    private static PlayerSkin make(NativeImage from, String name, String kind, int n) {
        NativeImage image;
        if (kind.equals("vip")) {
            image = cut(from, n * 64, from.getHeight() - 64, 64);
        } else {
            int place = kind.equals("trader") ? n : Skins.TRADERS + Math.floorMod(n, Skins.PEOPLE);
            image = cut(from, place % 16 * 64, place / 16 * 32, 32);
            int again = kind.equals("trader") ? 0 : n / Skins.PEOPLE;
            if (again > 0) {
                redye(image, again);
            }
            image = SkinTextureDownloader.processLegacySkin(image, name);
        }
        Identifier id = Identifier.fromNamespaceAndPath("unstable", "skins/" + name);
        boolean slim = kind.equals("vip") && (image.getPixel(54, 24) >>> 24) == 0;
        if (kind.equals("vip") && !slim) {
            NativeImage copy = new NativeImage(64, 64, true);
            copy.copyFrom(image);
            DEEP.put(id, copy);
        }
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, image));
        return PlayerSkin.insecure(new ClientAsset.ResourceTexture(id, id), null, null, slim ? PlayerModelType.SLIM : PlayerModelType.WIDE);
    }

    private static NativeImage cut(NativeImage from, int x, int y, int height) {
        NativeImage image = new NativeImage(64, height, true);
        for (int dy = 0; dy < height; dy++) {
            for (int dx = 0; dx < 64; dx++) {
                image.setPixel(dx, dy, from.getPixel(x + dx, y + dy));
            }
        }
        return image;
    }

    /** Turns the clothes' colours round the wheel (the body, arms and legs, but not skin tones). */
    private static void redye(NativeImage image, int turn) {
        for (int y = 16; y < 32; y++) {
            for (int x = 0; x < 64; x++) {
                int argb = image.getPixel(x, y);
                int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
                boolean skin = r > 90 && r > g && g > b && r - b < 110 && r - b > 18 && r - g < 75;
                if ((argb >>> 24) == 0 || skin) {
                    continue;
                }
                // Channels change places: the shading stays, the cloth is another colour.
                int next = turn % 2 == 1 ? g << 16 | b << 8 | r : b << 16 | r << 8 | g;
                image.setPixel(x, y, argb & 0xFF000000 | next);
            }
        }
    }
}
