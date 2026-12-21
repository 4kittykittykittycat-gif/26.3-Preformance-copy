package incari.client.mission;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Frees the mouse for the page's mission card (Continue, Inventory, Main Menu) after a mission is
 * passed; draws nothing and doesn't pause: the page draws the card. Client, render thread.
 */
final class MissionCardScreen extends Screen {

    MissionCardScreen() {
        super(Component.literal("Mission passed"));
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
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {}
}
