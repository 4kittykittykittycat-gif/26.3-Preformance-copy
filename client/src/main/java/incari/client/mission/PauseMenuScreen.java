package incari.client.mission;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The campaign's own pause menu, in place of the game's: this stops the world and frees the mouse, and
 * the page draws the menu ({@link MissionClient}, "pause" in its HUD). Client, render thread.
 */
public final class PauseMenuScreen extends Screen {

    public PauseMenuScreen() {
        super(Component.literal("Paused"));
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {}
}
