package incari.client.mission;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.component.ResolvableProfile;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The mission characters' skins, with no skin service: maz_35 wears the handoff's 64x64
 * {@code maz_35.png} (outer layers, nearest sampling, as any skin), and the bandits share one
 * default skin. The player's own skin is untouched (incari.client.unstable.LocalSkin). Client.
 */
public final class MissionSkins {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Identifier MAZ = Identifier.fromNamespaceAndPath("unstable", "skins/maz_35");
    private static final UUID BANDIT = UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7");
    private static @Nullable PlayerSkin maz;

    private MissionSkins() {}

    /** A mission character's skin, or empty for anyone else (the game looks those up as usual). */
    public static Optional<PlayerSkin> forProfile(ResolvableProfile profile) {
        String name = profile.name().orElse("");
        if (name.equals("maz_35")) {
            return Optional.ofNullable(maz);
        }
        if (name.equals("Law Bandit")) {
            return Optional.of(DefaultPlayerSkin.get(BANDIT));
        }
        return Optional.empty();
    }

    /** maz_35's PNG (Base64), from the page; once. */
    static void setMaz(String base64) {
        if (maz != null || base64.isEmpty()) {
            return;
        }
        try {
            NativeImage image = NativeImage.read(Base64.getDecoder().decode(base64));
            Minecraft.getInstance().getTextureManager().register(MAZ, new DynamicTexture(MAZ::toString, image));
            maz = PlayerSkin.insecure(new ClientAsset.ResourceTexture(MAZ, MAZ), null, null, PlayerModelType.WIDE);
        } catch (Exception e) {
            LOGGER.warn("Couldn't load maz_35's skin", e);
        }
    }

    static boolean hasMaz() {
        return maz != null;
    }
}
