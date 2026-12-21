package incari.client.unstable;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import com.mojang.authlib.GameProfile;
import java.util.Base64;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The skin the player uploaded on the menu, on their own player: in third person, the first-person
 * arms and the player list, through the one lookup every player's skin goes through ({@code
 * PlayerInfo}). Legacy 64x32 skins are widened as the game widens downloaded ones. Game thread.
 */
public final class LocalSkin {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("unstable", "skins/local");

    private static @Nullable PlayerSkin skin;
    private static @Nullable DynamicTexture texture;
    private static int serial;

    private LocalSkin() {}

    /** Every player's skin lookup: the uploaded skin for the player themself, else the game's. */
    public static Supplier<PlayerSkin> lookup(GameProfile profile, Supplier<PlayerSkin> vanilla) {
        return () -> {
            PlayerSkin own = skin;
            return own != null && Minecraft.getInstance().isLocalPlayer(profile.id()) ? own : vanilla.get();
        };
    }

    /** The skin the player shows: the uploaded one, else the game's default for this profile. */
    public static PlayerSkin current() {
        PlayerSkin own = skin;
        return own != null ? own : net.minecraft.client.resources.DefaultPlayerSkin.get(Minecraft.getInstance().getUser().getProfileId());
    }

    /** Goes up with each change of the uploaded skin. */
    static int serial() {
        return serial;
    }

    /** A copy of a skin's 64x64 pixels: the uploaded one's, else the game's own texture's. */
    static NativeImage pixels(PlayerSkin of) throws java.io.IOException {
        DynamicTexture own = texture;
        if (own != null && of.body().texturePath().equals(TEXTURE)) {
            NativeImage copy = new NativeImage(64, 64, true);
            copy.copyFrom(own.getPixels());
            return copy;
        }
        try (java.io.InputStream in = Minecraft.getInstance().getResourceManager().open(of.body().texturePath())) {
            return NativeImage.read(in);
        }
    }

    /** Takes the uploaded PNG (base64), or "" to go back to the game's own skin. */
    static void update(String base64, boolean slim) {
        serial++;
        texture = null;
        if (base64.isEmpty()) {
            skin = null;
            Minecraft.getInstance().getTextureManager().release(TEXTURE);
            return;
        }
        try {
            NativeImage image = SkinTextureDownloader.processLegacySkin(
                    NativeImage.read(Base64.getDecoder().decode(base64)), "the uploaded skin");
            // Registering again under the same id closes the texture it replaces.
            DynamicTexture made = new DynamicTexture(TEXTURE::toString, image);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, made);
            texture = made;
            skin = PlayerSkin.insecure(
                    new ClientAsset.ResourceTexture(TEXTURE, TEXTURE),
                    null,
                    null,
                    slim ? PlayerModelType.SLIM : PlayerModelType.WIDE);
            LOGGER.info("Using the uploaded skin ({} arms)", slim ? "slim" : "classic");
        } catch (Exception e) {
            LOGGER.warn("Couldn't use the uploaded skin", e);
            skin = null;
        }
    }
}
