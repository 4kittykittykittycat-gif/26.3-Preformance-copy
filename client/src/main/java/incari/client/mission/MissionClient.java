package incari.client.mission;

import com.google.gson.JsonObject;
import incari.client.unstable.MenuBridge;
import incari.client.unstable.Unstable;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.ScoreHolder;
import org.jspecify.annotations.Nullable;

/**
 * The mission on the player's side: the briefing (Cinema, its subtitles and skip), and each frame
 * the HUD the page draws over the game: one objective line with its icon, the marker for the
 * current goal (projected, with its distance, clamped to the screen's edge when behind), the key
 * prompt near what can be hit or used, the chapter and completion titles, and which music plays.
 * The server's state comes through the scoreboard ({@link Mission#OBJECTIVE}). Client, render thread.
 */
public final class MissionClient {

    /** The storyboard's four lines (START-HERE.txt), by when they show. */
    private static final double[][] LINE_TIMES = {{0.3, 4.3}, {4.7, 8.7}, {9.1, 13.1}, {13.5, 16.7}};
    private static final String[] LINES = {
        "The Law took our friend last night. I lost them at the bridge.",
        "Two guards at the gate. Take them out.",
        "Grab the book from the vault chest. It\u2019s got the prison coords.",
        "Back left, under the red awning. Leave it in the marked barrel.",
    };
    /** The three documents' titles and text (Trading-Road.md), in Mission.DOCS's order. */
    static final String[][] DOC_TEXT = {
        {"Night Watch", "The east road washed out. Send every prison cart over the south bridge. Two guards stay at the gate."},
        {"Seizure Receipt", "Six pearls. Thirty-two wind charges. Sixteen golden apples. Taken from a trader at the bridge. No payment recorded."},
        {"A folded note", "If you found my shipment, keep it. Bring me the receipt when the market opens. I want to know who signed it."},
        {"Trader's Ledger", "Crate seven: six pearls, thirty-two wind charges, sixteen golden apples. Lost at the south bridge, seized by the Law. Never paid for."},
    };
    private static final Vec3 GATE = new Vec3(0.5, 67.0, 74.5);
    private static final Vec3 VAULT_ARCH = new Vec3(0.5, 66.0, 13.5);
    private static final Vec3 CHEST = new Vec3(0.5, 67.0, -8.5);
    private static final Vec3 WEST_WAY = new Vec3(-25.5, 66.0, -5.5);
    private static final Vec3 BACK_DOOR = new Vec3(-51.5, 66.0, -33.5);
    private static final Vec3 BARREL = new Vec3(-51.5, 67.2, -46.5);
    private static final Vec3 TRADER = new Vec3(7.5, 67.4, 186.5);

    private static boolean shown;
    private static boolean briefingDone;
    private static boolean briefingStarted;
    private static int sentShot;
    private static boolean leaveNow;
    private static int heldShot;
    private static long holdStarted;
    private static boolean hudWasHidden;
    private static long titleUntil;
    private static long passedAt;
    private static int framesInWorld;
    /** When this world's first frame was drawn: the briefing waits for terrain at most 15 s. */
    private static long worldAt;
    private static long fightStarted;
    private static int lastStage = -1;
    private static long difficultySent;
    private static long downedAt;
    private static long bookAt;
    private static long clearedAt;
    private static long graceAt;
    private static long m2At;
    private static long m2DoneAt;
    private static boolean replayNow;
    private static boolean loadoutSent;
    private static int lastReads = -1;
    private static long docAt;
    private static int docShown = -1;
    private static int lastParries = -1;
    private static long parryAt;
    private static int parryEvents;
    private static long lowSince;
    private static long highSince;
    private static boolean danger;
    private static int lastAttempt = -1;
    private static int musicEpoch;
    private static boolean tipShown;
    private static long tipAt;
    private static int lastLost = -1;
    private static long lostAt;

    private MissionClient() {}

    /** Gui.extractRenderState's hook, each frame. */
    public static void frame(Minecraft minecraft) {
        MenuBridge bridge = Unstable.bridge();
        if (bridge == null) {
            return;
        }
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        Objective objective = level == null ? null : level.getScoreboard().getObjective(Mission.OBJECTIVE);
        if (level == null || player == null || objective == null) {
            if (shown) {
                shown = false;
                bridge.hud("{}");
            }
            reset(minecraft);
            return;
        }
        shown = true;
        if (framesInWorld++ == 0) {
            worldAt = Util.getMillis();
        }
        // The mission's own HUD only: no tutorial hints, recipe or advancement toasts over it.
        if (minecraft.options.tutorialStep != net.minecraft.client.tutorial.TutorialSteps.NONE) {
            minecraft.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        }
        minecraft.gui.toastManager().clear();
        if (replayNow) {
            replayNow = false;
            player.connection.sendCommand("unstable replay");
        }
        String dev = bridge.takeDev();
        if (dev.equals("client leave")) {
            leaveNow = true; // the browser check's way back to the menu outside a mission card
        } else if (!dev.isEmpty()) {
            // "unstable dev lock" goes out as "unstable dev <key> lock", the key from the server.
            String sent = dev.startsWith("unstable dev ") ? "unstable dev " + score(level, objective, "#key") + dev.substring("unstable dev".length()) : dev;
            player.connection.sendCommand(sent);
        }
        if (!MissionSkins.hasMaz()) {
            MissionSkins.setMaz(bridge.missionSkin());
        }
        int stage = score(level, objective, "stage");
        int down = score(level, objective, "down");
        int guardsDown = score(level, objective, "guards");
        int missing = Math.max(0, score(level, objective, "missing"));
        // The page's difficulty, to the server once it differs (and again a second later if not taken).
        int wanted = bridge.difficulty();
        if (wanted >= 0 && wanted != score(level, objective, "#difficulty") && Util.getMillis() - difficultySent > 1000) {
            difficultySent = Util.getMillis();
            player.connection.sendCommand("unstable difficulty " + wanted);
        }
        // A death: the result card while the checkpoint is put back.
        if (player.isDeadOrDying()) {
            downedAt = Util.getMillis();
        }
        if (stage == Mission.Stage.BRIEF.ordinal() && !loadoutSent) {
            loadoutSent = true;
            sendLoadout(player);
        }
        if (stage != lastStage) {
            if (stage == Mission.Stage.BRIEF.ordinal() && lastStage >= 0) {
                // Again from the start (a replay): the briefing plays anew.
                briefingDone = false;
                briefingStarted = false;
                sentShot = 0;
                heldShot = 0;
                passedAt = 0;
                framesInWorld = 1;
                worldAt = Util.getMillis();
                if (minecraft.gui.screen() instanceof MissionCardScreen) {
                    minecraft.gui.setScreen(null);
                }
            }
            if (stage == Mission.Stage.BOOK.ordinal() && lastStage == Mission.Stage.GATE_FIGHT.ordinal()) {
                clearedAt = Util.getMillis();
            }
            if (stage == Mission.Stage.GRACE.ordinal()) {
                bookAt = Util.getMillis();
                graceAt = Util.getMillis();
            }
            if (stage == Mission.Stage.VAULT_FIGHT.ordinal()) {
                fightStarted = Util.getMillis();
            }
            if (stage == Mission.Stage.GATE_FIGHT.ordinal() && !tipShown) {
                tipShown = true;
                tipAt = Util.getMillis();
            }
            if (stage == Mission.Stage.PASSED.ordinal() && passedAt == 0) {
                // Opened already passed: straight to the card.
                passedAt = Util.getMillis() - (lastStage < 0 ? 9001 : 0);
            }
            if (stage == Mission.Stage.M2_BRIEF.ordinal()) {
                m2At = Util.getMillis();
                if (minecraft.gui.screen() instanceof MissionCardScreen) {
                    minecraft.gui.setScreen(null);
                }
            }
            if (stage == Mission.Stage.M2_DONE.ordinal() && lastStage == Mission.Stage.M2_TRADE.ordinal()) {
                m2DoneAt = Util.getMillis();
            }
            lastStage = stage;
        }

        JsonObject hud = new JsonObject();
        // The loading screen stays up until the briefing can start on drawn terrain.
        hud.addProperty("ready", stage != Mission.Stage.BRIEF.ordinal() || briefingStarted || briefingDone);
        // The briefing.
        if (stage == Mission.Stage.BRIEF.ordinal() && !briefingDone) {
            // The section the first shot looks at is meshed (the whole queue is never empty in a browser).
            boolean drawn = minecraft.levelRenderer.isSectionCompiledAndVisible(BlockPos.containing(Cinema.shotTarget(0)), 0L);
            if (!briefingStarted && framesInWorld > 30 && minecraft.gui.screen() == null && (drawn || framesInWorld > 240 || Util.getMillis() - worldAt > 15000)) {
                startBriefing(minecraft, player);
            }
            if (briefingStarted) {
                if (Cinema.done()) {
                    finishBriefing(minecraft);
                } else {
                    hud.addProperty("cine", true);
                    hud.addProperty("fade", cut(minecraft, player));
                    double t = Cinema.time();
                    for (int i = 0; i < LINES.length; i++) {
                        if (t >= LINE_TIMES[i][0] && t < LINE_TIMES[i][1]) {
                            hud.addProperty("speaker", "maz_35");
                            hud.addProperty("caption", LINES[i]);
                        }
                    }
                    hud.addProperty("skip", "Hold Space \u2022 Skip");
                    hud.addProperty("skipHold", CutsceneScreen.holdProgress());
                }
            }
        } else if (Cinema.active()) {
            finishBriefing(minecraft);
        }
        if (!hud.has("cine")) {
            objective(minecraft, player, stage, down, guardsDown, missing, hud);
        }
        if (Util.getMillis() < titleUntil) {
            hud.addProperty("title", "THE PRISON BOOK");
        }
        long now = Util.getMillis();
        if (stage == Mission.Stage.PASSED.ordinal()) {
            // The receipt's actual quantities, and what's next.
            JsonObject passed = new JsonObject();
            passed.addProperty("apples", Math.max(0, score(level, objective, "rApples")));
            passed.addProperty("charges", Math.max(0, score(level, objective, "rCharges")));
            passed.addProperty("pearls", Math.max(0, score(level, objective, "rPearls")));
            passed.addProperty("tray", Math.max(0, score(level, objective, "rTray")));
            passed.addProperty("saved", true);
            boolean replayed = score(level, objective, "rReplay") == 1;
            passed.addProperty("replay", replayed);
            boolean next = now - passedAt > 9000;
            passed.addProperty("next", next);
            hud.add("passed", passed);
            if (next && minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new MissionCardScreen());
            }
            if (now - passedAt < 9000 && !replayed) {
                boolean found = score(level, objective, "rFound") == 1;
                double t = (now - passedAt) / 1000.0;
                if (t > 2.5 && t < 6.0) {
                    hud.addProperty("speaker", "maz_35");
                    hud.addProperty("caption", "See that stamp on the crate? I know the trader. He can get us through the prison checkpoint.");
                } else if (t >= 6.0 && t < 9.0) {
                    hud.addProperty("speaker", "maz_35");
                    hud.addProperty("caption", found ? "And you found the seizure receipt yourself. That\u2019s his shipment, all right."
                            : "I copied the seizure receipt off their board. It\u2019s in your documents.");
                }
            }
        }
        if (stage == Mission.Stage.M2_BRIEF.ordinal()) {
            double t = (now - m2At) / 1000.0;
            if (t < 4.5) {
                hud.addProperty("speaker", "maz_35");
                hud.addProperty("caption", "The trader keeps a stall past the bridge. That stamp was his.");
            } else if (t < 9.0) {
                hud.addProperty("speaker", "maz_35");
                hud.addProperty("caption", "Show him what we found. If anyone can get us through the prison checkpoint, it\u2019s him.");
            }
            if (t < 3.0) {
                hud.addProperty("title", "Mission 02: The Trading Post");
            }
        }
        if (stage == Mission.Stage.M2_DONE.ordinal() && now - m2DoneAt < 6000) {
            hud.addProperty("title", "Trading Outpost unlocked");
        }
        // Music (Last Crossing): one mix per moment; the page keeps all four stems on one clock.
        int attemptNow = score(level, objective, "attempt");
        if (attemptNow != lastAttempt) {
            if (lastAttempt >= 0) {
                musicEpoch++; // a retry: the old sources stop, the score starts again
            }
            lastAttempt = attemptNow;
        }
        int parries = Math.max(0, score(level, objective, "parry"));
        if (lastParries >= 0 && parries > lastParries) {
            parryEvents++;
            parryAt = now;
        }
        lastParries = parries;
        boolean combat = stage == Mission.Stage.GATE_FIGHT.ordinal() || stage == Mission.Stage.VAULT_FIGHT.ordinal();
        float health = player.getHealth() / Math.max(1.0F, player.getMaxHealth());
        if (!combat) {
            danger = false;
        } else if (health < 0.30F) {
            danger = true;
            highSince = 0;
        } else if (danger && health > 0.45F) {
            if (highSince == 0) {
                highSince = now;
            } else if (now - highSince >= 2000) {
                danger = false;
            }
        } else {
            highSince = 0;
        }
        String mode = switch (Mission.Stage.values()[Math.max(0, Math.min(stage, Mission.Stage.values().length - 1))]) {
            case BRIEF -> "";
            case APPROACH, BOOK -> "road";
            case GATE_FIGHT -> danger ? "danger" : "gate";
            case GRACE -> "warning";
            case VAULT_FIGHT -> danger ? "danger" : "fight";
            case STASH -> "escape";
            case PASSED -> "delivered";
            case M2_BRIEF, M2_MEET, M2_TRADE, M2_DONE -> "road";
        };
        JsonObject music = new JsonObject();
        music.addProperty("mode", hud.has("cine") ? "" : mode);
        music.addProperty("epoch", musicEpoch);
        music.addProperty("parry", parryEvents);
        music.addProperty("volume", minecraft.options.getSoundSourceOptionInstance(SoundSource.MASTER).get()
                * minecraft.options.getSoundSourceOptionInstance(SoundSource.MUSIC).get());
        music.addProperty("sfx", minecraft.options.getSoundSourceOptionInstance(SoundSource.MASTER).get()
                * minecraft.options.getSoundSourceOptionInstance(SoundSource.PLAYERS).get());
        music.addProperty("paused", minecraft.isPaused() || !minecraft.isWindowActive());
        // Ducked under dialogue.
        music.addProperty("duck", hud.has("caption"));
        if (now - parryAt < 900) {
            hud.addProperty("parry", true);
        }
        // Documents: a card while reading, never a pause.
        int reads = score(level, objective, "#reads");
        if (lastReads >= 0 && reads > lastReads) {
            docAt = now;
        }
        lastReads = reads;
        // Read each frame: the document's number may arrive a frame after the count.
        docShown = score(level, objective, "#readDoc");
        if (docShown >= 0 && docShown < DOC_TEXT.length && docAt > 0 && now - docAt < 9000) {
            JsonObject doc = new JsonObject();
            doc.addProperty("title", DOC_TEXT[docShown][0]);
            doc.addProperty("text", DOC_TEXT[docShown][1]);
            hud.add("doc", doc);
        }
        hud.addProperty("docs", Math.max(0, score(level, objective, "docs")));
        hud.addProperty("reads", reads + "/" + docShown + "/" + (docAt == 0 ? -1 : now - docAt));
        int lost = score(level, objective, "#lost");
        if (lastLost >= 0 && lost > lastLost) {
            lostAt = now;
        }
        lastLost = lost;
        if (now - bookAt < 2600) {
            hud.addProperty("toast", "Prison coordinates found \u00B7 they\u2019re coming");
        } else if (now - clearedAt < 4500) {
            hud.addProperty("toast", "Gate cleared \u00B7 follow the marker to the vault");
        } else if (now - lostAt < 3200) {
            hud.addProperty("toast", "The book was lost \u00B7 back to the vault");
        } else if (now - tipAt < 6000) {
            hud.addProperty("toast", "Tip: raise your shield just as a blow lands to Perfect Parry");
        }
        if (stage == Mission.Stage.GRACE.ordinal()) {
            hud.addProperty("grace", Math.max(0, 3 - (int) ((now - graceAt) / 1000)));
        }
        if (missing > 0) {
            hud.addProperty("missing", Math.max(0, (Mission.MISSING_LIMIT - missing) / 20 + 1));
        }
        if (Util.getMillis() - downedAt < 2400) {
            hud.addProperty("downed", true);
        }
        hud.add("music", music);
        // For the browser check: the player's height, so a rebound jump key can be seen to work in play.
        hud.addProperty("py", Math.round(player.getY() * 100) / 100.0);
        // For the browser check (section 4): every slot, the selected one, and the difficulty in force.
        StringBuilder inv = new StringBuilder();
        net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            net.minecraft.world.item.ItemStack item = inventory.getItem(i);
            if (!item.isEmpty()) {
                inv.append(i).append('=').append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()).getPath())
                        .append('x').append(item.getCount()).append(' ');
            }
        }
        inv.append("sel=").append(inventory.getSelectedSlot());
        hud.addProperty("inv", inv.toString());
        hud.addProperty("diff", score(level, objective, "#difficulty"));
        net.minecraft.client.gui.screens.Screen open = minecraft.gui.screen();
        if (open != null && !(open instanceof CutsceneScreen) && !(open instanceof MissionCardScreen)) {
            // A chest, the inventory or the pause menu is open: nothing of the HUD on top of it.
            for (String part : new String[] {"marker", "prompt", "doc", "toast", "passed", "caption", "speaker", "title"}) {
                hud.remove(part);
            }
        }
        bridge.hud(hud.toString());
    }

    /**
     * The briefing's cuts to far places. The server can only send the client the terrain near the
     * player, so half a second before each cut the screen fades to black and the server moves the
     * (unseen) player next to the next shot; at the cut the clock holds, black, until that shot's
     * terrain is drawn (four seconds at most), then the shot plays from its start and the black lifts.
     * Returns the black's opacity.
     */
    private static float cut(Minecraft minecraft, LocalPlayer player) {
        double t = Cinema.time();
        for (int shot = 1; shot < Cinema.shots(); shot++) {
            double start = Cinema.shotStart(shot);
            if (t >= start - 0.5 && sentShot < shot) {
                sentShot = shot;
                player.connection.sendCommand("unstable briefing shot " + shot);
            }
        }
        int next = -1;
        for (int shot = 1; shot < Cinema.shots(); shot++) {
            if (t >= Cinema.shotStart(shot) - 0.5 && t < Cinema.shotStart(shot) + 0.5) {
                next = shot;
            }
        }
        if (next < 0) {
            return 0.0F;
        }
        double start = Cinema.shotStart(next);
        if (t < start) {
            return (float) Mth.clamp((t - (start - 0.5)) / 0.5, 0.0, 1.0);
        }
        if (!Cinema.held() && heldShot != next) {
            heldShot = next;
            holdStarted = Util.getMillis();
            Cinema.hold();
        }
        if (Cinema.held()) {
            boolean drawn = minecraft.levelRenderer.isSectionCompiledAndVisible(BlockPos.containing(Cinema.shotTarget(next)), 0L)
                    && Util.getMillis() - holdStarted > 600;
            if (drawn || Util.getMillis() - holdStarted > 4000) {
                Cinema.resume();
            }
            return 1.0F;
        }
        return (float) Mth.clamp(1.0 - (t - start) / 0.5, 0.0, 1.0);
    }

    /** Unstable.tick's hook, between frames: leaves the world once the mission has passed. */
    public static void tick(Minecraft minecraft) {
        if (leaveNow) {
            leaveNow = false;
            if (minecraft.level != null) {
                minecraft.disconnectFromWorld(Component.literal("Mission passed"));
            }
        }
    }

    /** The mission card's Play Again: the mission once more, on a copy of the inventory. */
    public static void requestReplay() {
        replayNow = true;
    }

    /** The kit as arranged on the menu, to the server, once, as a new campaign's briefing starts. */
    private static void sendLoadout(LocalPlayer player) {
        java.nio.file.Path file = CampaignInventoryScreen.loadoutFile();
        try {
            if (java.nio.file.Files.isRegularFile(file)) {
                player.connection.sendCommand("unstable loadout " + java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8).trim());
                java.nio.file.Files.deleteIfExists(file);
            }
        } catch (java.io.IOException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Couldn't hand over the kit's arrangement", e);
        }
    }

    /** The mission card's Main Menu: leaves at the next client tick. */
    public static void requestLeave() {
        leaveNow = true;
    }

    static void skipBriefing() {
        Minecraft minecraft = Minecraft.getInstance();
        if (briefingStarted && !briefingDone) {
            finishBriefing(minecraft);
        }
    }

    private static void startBriefing(Minecraft minecraft, LocalPlayer player) {
        briefingStarted = true;
        hudWasHidden = minecraft.gui.hud.isHidden();
        if (!hudWasHidden) {
            minecraft.gui.hud.toggle();
        }
        Cinema.settleTo(player.getEyePosition(), 180.0F, 0.0F);
        Cinema.start();
        minecraft.gui.setScreen(new CutsceneScreen());
    }

    /** The briefing's end, skipped or not: camera, HUD and controls back exactly once; the server hears of it. */
    private static void finishBriefing(Minecraft minecraft) {
        if (briefingDone) {
            return;
        }
        briefingDone = true;
        Cinema.stop();
        if (minecraft.gui.screen() instanceof CutsceneScreen) {
            minecraft.gui.setScreen(null);
        }
        if (minecraft.gui.hud.isHidden() != hudWasHidden) {
            minecraft.gui.hud.toggle();
        }
        titleUntil = Util.getMillis() + 2000;
        LocalPlayer player = minecraft.player;
        if (player != null) {
            player.connection.sendCommand("unstable briefing");
        }
    }

    private static void reset(Minecraft minecraft) {
        if (Cinema.active()) {
            Cinema.stop();
        }
        briefingDone = false;
        briefingStarted = false;
        sentShot = 0;
        heldShot = 0;
        passedAt = 0;
        framesInWorld = 0;
        lastStage = -1;
        titleUntil = 0;
        loadoutSent = false;
    }

    /** The one objective line, its marker and the key prompt. */
    private static void objective(Minecraft minecraft, LocalPlayer player, int stage, int down, int guardsDown, int missing, JsonObject hud) {
        Vec3 at = player.position();
        String text;
        String icon;
        String color;
        Vec3 target = null;
        String prompt = null;
        String name = "";
        Mission.Stage[] stages = Mission.Stage.values();
        Mission.Stage current = stage >= 0 && stage < stages.length ? stages[stage] : Mission.Stage.BRIEF;
        switch (current) {
            case APPROACH -> {
                text = "Reach the Law outpost";
                icon = "diamond";
                color = "gold";
                target = at.z > 78 ? GATE : VAULT_ARCH;
                name = "The Law outpost";
            }
            case GATE_FIGHT -> {
                text = "Defeat the guards \u00B7 " + Math.max(0, guardsDown) + "/2";
                icon = "swords";
                color = "red";
                // A guard left behind (the player slipped past): marked, to be chased down.
                Vec3 soldier = nearestLawSoldier(minecraft, player);
                if (soldier != null && soldier.distanceTo(at) > 6) {
                    target = soldier.add(0, 2.2, 0);
                    name = "Law guard";
                }
            }
            case BOOK -> {
                text = "Take the book from the vault chest";
                icon = "book";
                color = "gold";
                target = at.z > 12 ? VAULT_ARCH : CHEST;
                name = at.z > 12 ? "The vault" : "Vault chest";
                if (at.distanceTo(CHEST) < 4.5) {
                    prompt = key(minecraft.options.keyUse) + " \u2022 Open the chest";
                }
            }
            case GRACE -> {
                text = "Get ready";
                icon = "swords";
                color = "red";
            }
            case VAULT_FIGHT -> {
                text = "Defeat the bandits \u00B7 " + Math.max(0, down) + "/5";
                icon = "swords";
                color = "red";
            }
            case STASH -> {
                text = "Leave the book in the marked barrel";
                icon = "stash";
                color = "green";
                boolean inVault = Math.abs(at.x) < 23.5 && at.z > -23.5 && at.z < 11.5;
                boolean inBack = at.x < -36 && at.z < -34;
                name = inVault ? "Way out" : inBack ? "Marked barrel" : "Red awning";
                if (inVault) {
                    target = WEST_WAY;
                } else if (!inBack) {
                    target = BACK_DOOR;
                } else {
                    target = BARREL;
                }
                if (at.distanceTo(BARREL) < 4.5) {
                    prompt = key(minecraft.options.keyUse) + " \u2022 Open the barrel";
                }
            }
            case PASSED -> {
                text = "Mission passed";
                icon = "stash";
                color = "green";
            }
            case M2_BRIEF -> {
                text = "Mission 02 \u00B7 The Trading Post";
                icon = "diamond";
                color = "gold";
            }
            case M2_MEET -> {
                text = "Meet the trader at the bridge market";
                icon = "diamond";
                color = "gold";
                target = TRADER;
            }
            case M2_TRADE -> {
                text = "Trade with Oskar for a checkpoint pass";
                icon = "stash";
                color = "gold";
                target = TRADER;
                if (at.distanceTo(TRADER) < 4.5) {
                    prompt = key(minecraft.options.keyUse) + " \u2022 Trade";
                }
            }
            case M2_DONE -> {
                text = "Trading Outpost open \u00B7 Oskar trades with you";
                icon = "stash";
                color = "green";
            }
            default -> {
                text = "";
                icon = "diamond";
                color = "gold";
            }
        }
        if (missing > 0 && current.ordinal() >= Mission.Stage.GRACE.ordinal() && current.ordinal() < Mission.Stage.PASSED.ordinal()) {
            // mission.mjs "markBook, warnLoss": the book is the goal until it's back.
            text = "Get the book back \u00B7 " + Math.max(0, (Mission.MISSING_LIMIT - missing) / 20 + 1) + "s";
            icon = "book";
            color = "red";
            target = droppedBook(minecraft);
            name = "The book";
            prompt = null;
        }
        JsonObject line = new JsonObject();
        line.addProperty("text", text);
        line.addProperty("icon", icon);
        line.addProperty("color", color);
        hud.add("objective", line);
        if (prompt != null) {
            hud.addProperty("prompt", prompt);
        }
        if (target != null) {
            JsonObject marker = project(minecraft, target, icon, color);
            marker.addProperty("name", name);
            // Fresh from the gate fight: the marker calls for attention.
            marker.addProperty("fresh", Util.getMillis() - clearedAt < 8000);
            // Which way to turn, in degrees (0 ahead, 90 to the right).
            double yaw = Math.toRadians(player.getYRot());
            double ahead = -Math.sin(yaw) * (target.x - at.x) + Math.cos(yaw) * (target.z - at.z);
            double right = -Math.cos(yaw) * (target.x - at.x) - Math.sin(yaw) * (target.z - at.z);
            marker.addProperty("turn", Math.round(Math.toDegrees(Math.atan2(right, ahead))));
            hud.add("marker", marker);
        }
    }

    /** Where the dropped quest book lies, if the client can see it. */
    private static @Nullable Vec3 droppedBook(Minecraft minecraft) {
        ClientLevel level = minecraft.level;
        if (level == null) {
            return null;
        }
        for (net.minecraft.world.entity.Entity entity : level.entitiesForRendering()) {
            if (entity instanceof net.minecraft.world.entity.item.ItemEntity item && MissionKit.isQuestBook(item.getItem())) {
                return entity.position().add(0, 0.6, 0);
            }
        }
        return null;
    }

    /** The nearest standing Law soldier the client can see (only the gate's two are out before the book). */
    private static @Nullable Vec3 nearestLawSoldier(Minecraft minecraft, LocalPlayer player) {
        ClientLevel level = minecraft.level;
        if (level == null) {
            return null;
        }
        Vec3 best = null;
        double bestDistance = Double.MAX_VALUE;
        for (net.minecraft.world.entity.Entity entity : level.entitiesForRendering()) {
            if (entity instanceof net.minecraft.world.entity.decoration.Mannequin mannequin && mannequin.isAlive()
                    && "Law Bandit".equals(mannequin.getProfile().name().orElse(""))) {
                double distance = entity.distanceTo(player);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = entity.position();
                }
            }
        }
        return best;
    }

    /** The target on the screen, as fractions; or, behind or off the screen, an arrow at the edge. */
    private static JsonObject project(Minecraft minecraft, Vec3 target, String icon, String color) {
        Camera camera = minecraft.gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        Vec3 d = target.subtract(eye);
        float yaw = camera.yRot() * Mth.DEG_TO_RAD;
        float pitch = camera.xRot() * Mth.DEG_TO_RAD;
        double c = Mth.cos(yaw), s = Mth.sin(yaw), cp = Mth.cos(pitch), sp = Mth.sin(pitch);
        // Camera axes: right, up and forward (Minecraft's yaw 0 looks along +z).
        double x = d.x * -c + d.z * -s;
        double y = d.x * (-s * sp) + d.y * cp + d.z * (c * sp);
        double z = d.x * (-s * cp) + d.y * -sp + d.z * (c * cp);
        double aspect = (double) minecraft.getWindow().getScreenWidth() / Math.max(1, minecraft.getWindow().getScreenHeight());
        double tan = Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2.0);
        JsonObject marker = new JsonObject();
        marker.addProperty("icon", icon);
        marker.addProperty("color", color);
        marker.addProperty("dist", Math.round(target.distanceTo(minecraft.player == null ? eye : minecraft.player.position())));
        double sx = 0.5 + x / (Math.max(z, 1e-3) * tan * aspect) * 0.5;
        double sy = 0.5 - y / (Math.max(z, 1e-3) * tan) * 0.5;
        boolean onScreen = z > 0.1 && sx > 0.04 && sx < 0.96 && sy > 0.06 && sy < 0.94;
        if (!onScreen) {
            // At the edge, pointing the way to turn (behind: left or right, a little toward the horizon).
            double angle = z > 0 ? Math.atan2(-y, x) : Math.atan2(-y * 0.3, x == 0 ? 1e-3 : x);
            double ex = Math.cos(angle), ey = Math.sin(angle);
            double scale = 0.42 / Math.max(Math.abs(ex), Math.abs(ey));
            sx = 0.5 + ex * scale;
            sy = 0.5 + ey * scale;
            marker.addProperty("edge", true);
            marker.addProperty("angle", Math.toDegrees(angle));
        }
        marker.addProperty("x", sx);
        marker.addProperty("y", sy);
        return marker;
    }

    /** The player's own binding, as a prompt names it ("Right Click"). */
    private static String key(KeyMapping mapping) {
        String name = mapping.getTranslatedKeyMessage().getString();
        return switch (name) {
            case "Left Button" -> "Left Click";
            case "Right Button" -> "Right Click";
            case "Middle Button" -> "Middle Click";
            default -> name;
        };
    }

    private static int score(ClientLevel level, Objective objective, String name) {
        ReadOnlyScoreInfo info = level.getScoreboard().getPlayerScoreInfo(ScoreHolder.forNameOnly(name), objective);
        return info == null ? -1 : info.value();
    }
}
