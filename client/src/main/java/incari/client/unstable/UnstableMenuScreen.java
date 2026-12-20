package incari.client.unstable;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The main menu while the page draws the Unstable SMP menu over the game ({@link MenuBridge}): a
 * screen with nothing of its own, so the game draws only a plain backdrop under the page's menu.
 * It takes the title screen's place ({@link Unstable#tick}).
 */
public final class UnstableMenuScreen extends Screen {

    public UnstableMenuScreen() {
        super(Component.literal("Unstable SMP"));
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
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
        graphics.fill(0, 0, this.width, this.height, 0xFF12122C);
    }
}
