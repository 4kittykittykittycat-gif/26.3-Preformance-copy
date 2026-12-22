package incari.client.mission;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.component.ResolvableProfile;
import org.slf4j.Logger;

/**
 * The mission characters' skins, with no skin service: each is painted by {@link SkinPainter} from
 * the character's profile name the first time it's seen. The player's own skin is untouched
 * (incari.client.unstable.LocalSkin). Client.
 */
public final class MissionSkins {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<String, Optional<PlayerSkin>> MADE = new HashMap<>();

    private MissionSkins() {}

    /** A mission character's skin, or empty for anyone else (the game looks those up as usual). */
    public static Optional<PlayerSkin> forProfile(ResolvableProfile profile) {
        String name = profile.name().orElse("");
        if (!name.equals("Law Bandit") && name.indexOf('_') < 0) {
            return Optional.empty();
        }
        // The Law's guards, bandits and soldiers wear one uniform.
        return MADE.computeIfAbsent(name.equals("Law Bandit") ? "law_soldier" : name, MissionSkins::make);
    }

    private static Optional<PlayerSkin> make(String name) {
        try {
            int[] pixels = SkinPainter.paint(name);
            if (pixels == null) {
                return Optional.empty();
            }
            NativeImage image = new NativeImage(64, 64, true);
            for (int i = 0; i < pixels.length; i++) {
                image.setPixel(i & 63, i >> 6, pixels[i]);
            }
            Identifier id = Identifier.fromNamespaceAndPath("unstable", "skins/" + name);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, image));
            return Optional.of(PlayerSkin.insecure(new ClientAsset.ResourceTexture(id, id), null, null, PlayerModelType.WIDE));
        } catch (RuntimeException e) {
            LOGGER.warn("[Unstable] Couldn't paint {}", name, e);
            return Optional.empty();
        }
    }
}
