package incari.client.mission;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Holds the player's input while the briefing plays (nothing drawn: the page shows the subtitles
 * and the skip hint). Holding Space, Enter, Escape or a mouse button for 750 ms skips, with the
 * hold's progress shown bottom right; letting go before then cancels. The end is the same either way.
 */
final class CutsceneScreen extends Screen {

    /** How long a hold takes to skip. */
    static final long HOLD_MILLIS = 750;
    /** When the current hold began, or 0. */
    private static long heldSince;
    private static int heldKey = -1;

    CutsceneScreen() {
        super(Component.literal("The Prison Book"));
        heldSince = 0;
    }

    /** The hold's progress, 0 to 1; the briefing ends when it reaches 1. */
    static float holdProgress() {
        if (heldSince == 0) {
            return 0.0F;
        }
        float progress = Math.min(1.0F, (net.minecraft.util.Util.getMillis() - heldSince) / (float) HOLD_MILLIS);
        if (progress >= 1.0F) {
            heldSince = 0;
            MissionClient.skipBriefing();
        }
        return progress;
    }

    private static void press(int key) {
        if (heldSince == 0) {
            heldSince = net.minecraft.util.Util.getMillis();
            heldKey = key;
        }
    }

    private static void release(int key) {
        if (key == heldKey) {
            heldSince = 0;
            heldKey = -1;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean keyPressed(final KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_SPACE || key == InputConstants.KEY_RETURN
                || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_ESCAPE) {
            press(key);
        }
        return true;
    }

    @Override
    public boolean keyReleased(final KeyEvent event) {
        release(event.key());
        return true;
    }

    @Override
    public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick) {
        press(-2 - event.button());
        return true;
    }

    @Override
    public boolean mouseReleased(final MouseButtonEvent event) {
        release(-2 - event.button());
        return true;
    }

    @Override
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {}
}
