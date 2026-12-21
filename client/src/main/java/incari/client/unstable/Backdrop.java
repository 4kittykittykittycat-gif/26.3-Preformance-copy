package incari.client.unstable;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.logging.LogUtils;
import java.util.Base64;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;

/**
 * The main menu's picture behind the game's own screens (the Inventory and any other screen with no
 * world behind it), in place of vanilla's panorama. The page hands the picture over once
 * ({@link MenuBridge#takeBackdrop}). Render thread.
 */
public final class Backdrop {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("unstable", "backdrop");

    private static int width;
    private static int height;

    private Backdrop() {}

    static void update(String base64) {
        try {
            NativeImage image = NativeImage.read(Base64.getDecoder().decode(base64));
            width = image.getWidth();
            height = image.getHeight();
            Minecraft.getInstance().getTextureManager().register(TEXTURE, new Smooth(image));
            LOGGER.info("[Unstable] Backdrop ready: {}x{}", width, height);
        } catch (Exception e) {
            width = 0;
            LOGGER.warn("Couldn't use the menu's backdrop", e);
        }
    }

    /** Fills the screen with the picture, cropped to fit; false when there's none yet. */
    public static boolean draw(GuiGraphicsExtractor graphics, int w, int h) {
        if (width <= 0 || w <= 0 || h <= 0) {
            return false;
        }
        float scale = Math.max((float) w / width, (float) h / height);
        int srcW = Math.min(width, Math.round(w / scale));
        int srcH = Math.min(height, Math.round(h / scale));
        graphics.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, 0, 0, (width - srcW) / 2.0F, (height - srcH) / 2.0F, w, h, srcW, srcH, width, height);
        return true;
    }

    /** Scaled smoothly: it's a picture, not pixel art. */
    private static final class Smooth extends DynamicTexture {
        Smooth(NativeImage image) {
            super(() -> "unstable backdrop", image);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
    }
}
