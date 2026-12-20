package incari.client.mission;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Holds the player's input while the briefing plays (nothing drawn: the page shows the subtitles
 * and the skip hint). Space, Enter, Escape or a click skips; the end is the same either way.
 */
final class CutsceneScreen extends Screen {

    CutsceneScreen() {
        super(Component.literal("The Prison Book"));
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
        if (key == 32 || key == 257 || key == 256 || key == 335) {
            MissionClient.skipBriefing();
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick) {
        MissionClient.skipBriefing();
        return true;
    }

    @Override
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {}
}
