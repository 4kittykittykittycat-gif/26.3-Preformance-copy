package incari.client.mission;

import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The marked places drawn in the world: where to dig, where the TNT goes. Called while the game collects its gizmos. Client. */
public final class Outlines {

    private Outlines() {}

    public static void draw() {
        if (Cinema.active() || Minecraft.getInstance().player == null) {
            return;
        }
        float beat = 0.5F + 0.5F * Mth.sin((Util.getMillis() % 1200) / 1200.0F * Mth.TWO_PI);
        for (Object[] spot : MissionClient.spots) {
            boolean tnt = spot[0].equals("tnt");
            int color = tnt ? 0xFF3B2F : 0xFFC93C;
            AABB box = new AABB((Double) spot[1], (Double) spot[2], (Double) spot[3], (Double) spot[4], (Double) spot[5], (Double) spot[6]);
            int fill = (int) (70 + 90 * beat) << 24 | color;
            Gizmos.cuboid(box.inflate(0.012), GizmoStyle.strokeAndFill(0xFF000000 | color, 4.0F, fill));
            Gizmos.cuboid(box.inflate(0.03 + 0.10 * beat), GizmoStyle.stroke(0xFFFFFFFF, 2.0F)).setAlwaysOnTop();
            Vec3 over = new Vec3(box.getCenter().x, box.maxY + 0.55, box.getCenter().z);
            Gizmos.billboardText((String) spot[7], over, TextGizmo.Style.forColorAndCentered(0xFF000000 | color).withScale(0.5F)).setAlwaysOnTop();
        }
    }
}
