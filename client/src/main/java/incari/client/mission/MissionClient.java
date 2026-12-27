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

    /** The three documents' titles and text (Trading-Road.md), in Mission.DOCS's order. */
    static final String[][] DOC_TEXT = {
        {"Night Watch", "The east road washed out. Send every prison cart over the south bridge. Two guards stay at the gate."},
        {"Seizure Receipt", "Six pearls. Thirty-two wind charges. Sixteen golden apples. Taken from a trader at the bridge. No payment recorded."},
        {"A folded note", "If you found my shipment, keep it. Bring me the receipt when the market opens. I want to know who signed it."},
    };
    private static final Vec3 GATE = new Vec3(0.5, 67.0, 74.5);
    private static final Vec3 VAULT_ARCH = new Vec3(0.5, 66.0, 13.5);
    private static final Vec3 CHEST = new Vec3(0.5, 67.0, -8.5);
    private static final Vec3 WEST_WAY = new Vec3(-25.5, 66.0, -5.5);
    private static final Vec3 BACK_DOOR = new Vec3(-51.5, 66.0, -33.5);
    private static final Vec3 BARREL = new Vec3(-51.5, 67.2, -46.5);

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
    private static long m2DoneAt;
    /** The market's result card was closed to look round the city. */
    private static boolean cityClosed = true;
    private static long lootAt;
    /** The server's text state (Mission.syncWire), as last read. */
    private static @Nullable Component wireSeen;
    private static JsonObject wire = new JsonObject();
    /** The caption showing: lines said in play, one after another. */
    private static final java.util.ArrayDeque<String[]> saying = new java.util.ArrayDeque<>();
    private static int lastSaid = -1;
    private static long sayingSince;
    private static int lastTalk = -1;
    /** A briefing has played in this world: the loading screen is long gone. */
    private static boolean lastBriefed;
    private static long lawAt;
    private static boolean lawWas;
    /** The missions card, opened from the pause menu. */
    private static boolean cardOpen;
    private static String ask = "";
    private static boolean goOn;

    /** The menu's journey button was pressed: if a mission's just been passed, on with the next. */
    public static void goOn() {
        goOn = true;
    }
    /** The scene playing, by the server's count, and which it is; -1 for none. */
    private static int sceneSeen = -1;
    private static int scene = -1;
    private static long passedLater;
    /** The outlined places, for the renderer (Outlines). */
    static volatile java.util.List<Object[]> spots = java.util.List.of();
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
        if (!ask.isEmpty()) {
            player.connection.sendCommand("unstable " + ask);
            ask = "";
        }
        readWire(objective);
        String dev = bridge.takeDev();
        if (dev.equals("client leave")) {
            leaveNow = true; // the browser check's way back to the menu outside a mission card
        } else if (!dev.isEmpty()) {
            // "unstable dev lock" goes out as "unstable dev <key> lock", the key from the server.
            String sent = dev.startsWith("unstable dev ") ? "unstable dev " + score(level, objective, "#key") + dev.substring("unstable dev".length()) : dev;
            player.connection.sendCommand(sent);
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
            if ((stage == Mission.Stage.BRIEF.ordinal() || stage == Mission.Stage.M2_BRIEF.ordinal()) && lastStage >= 0) {
                // A replay, or on to Mission 02: a briefing plays anew.
                briefingDone = false;
                briefingStarted = false;
                sentShot = 0;
                heldShot = 0;
                passedAt = 0;
                framesInWorld = 1;
                worldAt = Util.getMillis();
                closeCard(minecraft);
            }
            if (stage == Mission.Stage.M2_CITY.ordinal() || stage == Mission.Stage.M2_DONE.ordinal()) {
                passedAt = 0;
                closeCard(minecraft);
            }
            if (stage == Mission.Stage.LOOT.ordinal() && lastStage >= 0) {
                lootAt = Util.getMillis();
            }
            if (stage == Mission.Stage.BOOK.ordinal() && lastStage == Mission.Stage.LOOT.ordinal()) {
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
            if (stage == Mission.Stage.M2_DONE.ordinal() && lastStage == Mission.Stage.M2_CITY.ordinal()) {
                m2DoneAt = Util.getMillis();
                cityClosed = false;
            }
            if (stage == Mission.Stage.M3_PASSED.ordinal() || stage == Mission.Stage.M4_DONE.ordinal()) {
                passedLater = Util.getMillis();
            }
            lastStage = stage;
        }

        // A scene called for: the same player of shots as the briefings, begun anew each time.
        int called = wire.has("scene") ? number(wire, "scene") : -1;
        int count = number(wire, "scenes");
        if (called >= 0 && count != sceneSeen) {
            sceneSeen = count;
            chained = 0;
            scene = Math.min(called, Cinema.SCENES.length - 1);
            briefingDone = false;
            briefingStarted = false;
            sentShot = 0;
            heldShot = 0;
            framesInWorld = Math.min(framesInWorld, 1);
            worldAt = Util.getMillis();
            closeCard(minecraft);
            Cinema.stop();
            if (minecraft.gui.screen() != null) {
                minecraft.gui.setScreen(null);
            }
        } else if (called < 0) {
            scene = -1;
        }
        readSpots();
        if (stage == Mission.Stage.M4_BRIEF.ordinal() || stage == Mission.Stage.M4_PLAY.ordinal()) {
            Throng.ready(); // drawn up while the opening's still under black
        }

        JsonObject hud = new JsonObject();
        // The loading screen stays up until the briefing can start on drawn terrain.
        boolean told = stage == Mission.Stage.BRIEF.ordinal() || stage == Mission.Stage.M2_BRIEF.ordinal();
        boolean opening = stage == Mission.Stage.M3_BRIEF.ordinal() || stage == Mission.Stage.M4_BRIEF.ordinal();
        boolean briefing = told || opening || scene >= 0;
        boolean city = stage >= Mission.Stage.M2_BRIEF.ordinal() && stage <= Mission.Stage.M2_DONE.ordinal();
        Cinema.Script next = scene >= 0 ? Cinema.SCENES[scene] : city ? Cinema.CITY : Cinema.OUTPOST;
        lastBriefed |= !briefing;
        hud.addProperty("mission", stage >= Mission.Stage.M4_BRIEF.ordinal() ? 4 : stage >= Mission.Stage.M3_BRIEF.ordinal() ? 3 : city ? 2 : 1);
        hud.addProperty("ready", !briefing || briefingStarted || briefingDone || lastBriefed);
        if (briefing && !briefingDone && !briefingStarted && next.travels()) {
            hud.addProperty("cine", true); // under black until the first shot's ground is drawn
            hud.addProperty("fade", 1.0F);
            hud.addProperty("wait", told || opening);
            Cinema.peek(opening && scene < 0 ? null : next, next == Cinema.OUTPOST ? looked % next.shots().length : 0);
            if (minecraft.gui.screen() instanceof PauseMenuScreen) {
                // Opened under the black (the window lost the mouse): it would stop the world that's being waited for.
                minecraft.gui.setScreen(null);
            }
        }
        // The briefing.
        if (stage == Mission.Stage.BRIEF.ordinal() && !briefingDone && near8 == 0 && minecraft.options.renderDistance().get() < 8) {
            near8 = minecraft.options.renderDistance().get();
            reach(minecraft, 8);
        }
        if (briefing && !briefingDone) {
            long waited = Util.getMillis() - worldAt;
            boolean begin;
            if (opening && scene < 0) {
                begin = false; // the server hasn't said which yet
            } else if (!next.travels()) {
                begin = true;
            } else {
                // The first shot's ground is meshed (the whole queue is never empty in a browser).
                Vec3 stand = told ? city ? City.START : Mission.START : null;
                boolean drawn = drawn(minecraft, next, 0) && (stand == null || player.position().distanceTo(stand) < 400);
                boolean dense = next != Cinema.OUTPOST;
                if (next == Cinema.OUTPOST) {
                    // Each shot's ground in turn, then the first again: all of it's there before anything's shown.
                    if (looked < next.shots().length) {
                        if (framesInWorld > 20 && drawn(minecraft, next, looked)) {
                            com.mojang.logging.LogUtils.getLogger().info("[Unstable] Shot {} is ready after {} ms", looked, waited);
                            looked++;
                        }
                        drawn = false;
                    }
                }
                begin = framesInWorld > 20 && (dense ? (drawn && waited > 1500) || waited > 14_000 : drawn || waited > 60_000);
            }
            if (!briefingStarted && begin) {
                // Whatever's open under the black (the pause menu, from a window that lost the mouse) can't
                // be seen, so it would hold the scene back for good: the scene takes its place.
                if (minecraft.gui.screen() != null) {
                    com.mojang.logging.LogUtils.getLogger().info("[Unstable] Closed for the scene: {}", minecraft.gui.screen().getClass().getSimpleName());
                    minecraft.gui.setScreen(null);
                }
                startBriefing(minecraft, player, next);
            }
            if (briefingStarted) {
                if (Cinema.done()) {
                    finishBriefing(minecraft);
                } else {
                    if (!told) {
                        // A scene in the middle of things ends where the player stands by then.
                        Cinema.settleTo(player.getEyePosition(), player.getYRot(), player.getXRot());
                    }
                    hud.addProperty("cine", true);
                    hud.addProperty("fade", cut(minecraft, player));
                    double t = Cinema.time();
                    Cinema.Script playing = Cinema.script();
                    for (int i = 0; i < playing.lines().length; i++) {
                        if (t >= playing.times()[i][0] && t < playing.times()[i][1]) {
                            hud.addProperty("speaker", playing.who(i));
                            hud.addProperty("caption", playing.words(i));
                        }
                    }
                    hud.addProperty("skip", "Hold Space \u2022 Skip");
                    hud.addProperty("skipHold", CutsceneScreen.holdProgress());
                }
            }
        } else if (Cinema.active()) {
            finishBriefing(minecraft);
        }
        if (!hud.has("cine") && Util.getMillis() < chained) {
            // Straight on into the next scene, which the server's about to call for: no glimpse of the game between them.
            hud.addProperty("cine", true);
            hud.addProperty("fade", 1.0F);
        }
        lastBriefed |= hud.has("cine") && briefingStarted;
        talk(minecraft, hud);
        if (!hud.has("cine")) {
            objective(minecraft, player, stage, down, guardsDown, missing, hud);
        }
        if (Util.getMillis() < titleUntil && !Cinema.script().title().isEmpty()) {
            hud.addProperty("title", Cinema.script().title());
        }
        long now = Util.getMillis();
        captions(hud, now);
        card(minecraft, level, objective, stage, hud, now);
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
        boolean combat = stage == Mission.Stage.GATE_FIGHT.ordinal() || stage == Mission.Stage.VAULT_FIGHT.ordinal() || lawCount() > 0
                || stage == Mission.Stage.M4_PLAY.ordinal() || stage == Mission.Stage.M3_PLAY.ordinal() && number(wire, "step") >= Prison.HALLS;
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
            case APPROACH, LOOT, BOOK -> "road";
            case GATE_FIGHT -> danger ? "danger" : "gate";
            case GRACE -> "warning";
            case VAULT_FIGHT -> danger ? "danger" : "fight";
            case STASH -> "escape";
            case PASSED -> "delivered";
            case M2_BRIEF, M2_CITY, M2_DONE -> lawCount() > 0 ? danger ? "danger" : "fight" : "road";
            case M3_BRIEF, M4_BRIEF -> "warning";
            case M3_PLAY -> number(wire, "step") >= Prison.HALLS ? danger ? "danger" : "fight" : number(wire, "step") >= Prison.CELL ? "gate" : "warning";
            case M4_PLAY -> number(wire, "step") == Council.CAPTURE ? "escape" : danger ? "danger" : "fight";
            case M3_PASSED, M4_DONE -> "escape";
        };
        JsonObject music = new JsonObject();
        music.addProperty("mode", hud.has("cine") && !hud.has("talk") && (scene < 0 || Cinema.script().travels()) ? "" : mode);
        String cue = cue(stage);
        if (!cue.isEmpty()) {
            // For the player's own tracks, if they've loaded any: where it's got to, and how far off its moment.
            music.addProperty("cue", cue);
            if (Cinema.active() && !cue.equals("fight") && !cue.equals("horde") && !cue.equals("last")) {
                music.addProperty("at", Math.round(moment() * 100) / 100.0);
            } else if (nuke() >= 0) {
                music.addProperty("nuke", Math.round(nukeTime() * 100) / 100.0);
            } else if (wire.has("rod")) {
                rodSince = rodSince == 0 ? now : rodSince;
                music.addProperty("nuke", Math.min(-10, now - rodSince - 1300) / 1000.0);
            }
            if (!wire.has("rod")) {
                rodSince = 0;
            }
        }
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
            hud.addProperty("toast", "Got it all \u00B7 follow the marker to the vault");
        } else if (now - lootAt < 4500) {
            hud.addProperty("toast", "Guards down \u00B7 pick up everything they dropped");
        } else if (now - lawAt < 4200) {
            hud.addProperty("toast", "WANTED \u00B7 fifty soldiers are coming for you");
        } else if (now - lostAt < 3200) {
            hud.addProperty("toast", "The book was lost \u00B7 back to the vault");
        } else if (now - tipAt < 6000) {
            hud.addProperty("toast", "Tip: raise your shield just as a blow lands to Perfect Parry");
        }
        if (stage == Mission.Stage.GRACE.ordinal()) {
            hud.addProperty("grace", Math.max(0, 3 - (int) ((now - graceAt) / 1000)));
        }
        if (wire.has("left") && !hud.has("cine")) {
            int left = number(wire, "left");
            hud.addProperty("timer", String.format(java.util.Locale.ROOT, "%d:%02d", left / 60, left % 60));
        }
        if (wire.has("count") && !hud.has("cine")) {
            hud.addProperty("count", wire.get("count").getAsString());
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
        if (open != null && !(open instanceof CutsceneScreen) && !(open instanceof MissionCardScreen) && !(open instanceof TalkScreen)) {
            // A chest, the inventory or the pause menu is open: nothing of the HUD on top of it.
            for (String part : new String[] {"marker", "prompt", "doc", "toast", "passed", "caption", "speaker", "title", "clock", "timer", "count"}) {
                hud.remove(part);
            }
        }
        if (open instanceof PauseMenuScreen) {
            int which = Mth.clamp(number(hud, "mission"), 1, 4);
            JsonObject pause = new JsonObject();
            pause.addProperty("mission", which);
            pause.addProperty("name", new String[] {"The Prison Book", "The Market Run", "Breaking Wemmbu Out", "The Northern Council"}[which - 1]);
            pause.addProperty("goal", hud.has("objective") ? hud.getAsJsonObject("objective").get("text").getAsString() : "");
            pause.addProperty("level", new String[] {"Easy", "Medium", "Hard"}[Mth.clamp(score(level, objective, "#difficulty"), 0, 2)]);
            pause.addProperty("missions", hasCard());
            hud.add("pause", pause);
        }
        if (incari.client.mods.Mods.covering(minecraft)) {
            hud.addProperty("mods", true); // the page's own HUD makes way for the menu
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
            if (t >= start - (Cinema.script().travels() ? 0.5 : 0.0) && sentShot < shot) {
                sentShot = shot;
                player.connection.sendCommand("unstable briefing shot " + shot);
            }
        }
        if (!Cinema.script().travels()) {
            // Whoever this shot's on isn't here yet: black, and the clock waits, rather than a picture of nobody.
            Cinema.Shot on = Cinema.now();
            boolean gone = on.on() != null && on.base(1.0F) == null || !Cinema.there(on);
            if (gone && lostShot != on) {
                lostShot = on;
                lostSubject = Util.getMillis();
                Cinema.hold();
            }
            if (lostSubject > 0) {
                if (gone && Util.getMillis() - lostSubject < 3000) {
                    return 1.0F;
                }
                lostSubject = 0;
                Cinema.resume();
            }
            return 0.0F;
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
            long held = Util.getMillis() - holdStarted;
            if (held > (Cinema.script() == Cinema.OUTPOST ? 2000 : 4000) || (held > 150 && drawn(minecraft, Cinema.script(), next))) {
                Cinema.resume();
            }
            return 1.0F;
        }
        return (float) Mth.clamp(1.0 - (t - start) / 0.5, 0.0, 1.0);
    }

    /**
     * Whether a shot's ground is drawn: the place it looks at first, and in the city, where there's far
     * more to draw, everything along the way from the camera to where it looks last too.
     */
    /** The fade the game gives new ground, so that ground is only counted as there once it's all there. */
    static long solid(Minecraft minecraft) {
        return scenery() ? 0 : (long) (minecraft.options.chunkSectionFadeInTime().get() * 3300);
    }

    /** Someone who only happens to be there while a scene's filmed: not the player, and not whoever the shot's on. */
    public static boolean passer(net.minecraft.world.entity.Entity one) {
        return one instanceof net.minecraft.world.entity.decoration.Mannequin && !one.getName().getString().equals(Cinema.now().on());
    }

    /** The player's own body in the battle's scenes: it only waits near whoever they're on. */
    public static boolean unseen(net.minecraft.world.entity.Entity one) {
        return one instanceof LocalPlayer && (Cinema.active() && Cinema.script() == Cinema.OUTPOST || scene == Council.STRIKE || scene >= Council.MORE && scene != Council.TALK);
    }

    /** Whether a scene's camera is up where the clouds are. */
    public static boolean above() {
        return Cinema.active() && Minecraft.getInstance().gameRenderer.mainCamera().position().y > 95;
    }

    /** Whether a scene plays over the map's own ground ({@link RealView}). */
    public static boolean scenery() {
        return RealView.shown();
    }

    private static boolean drawn(Minecraft minecraft, Cinema.Script script, int shot) {
        Cinema.Shot view = script.shots()[shot];
        if (view.on() != null) {
            return view.base(1.0F) != null; // someone close up: their ground's whatever is there
        }
        if (script == Cinema.OUTPOST) {
            // From just before the camera to as far as it looks.
            Vec3 far = view.lookFrom().subtract(view.from());
            for (double along : shot == 0 ? new double[] {0.35, 0.7, 1, 1.7} : new double[] {1}) {
                Vec3 at = view.from().add(far.scale(along));
                if (!minecraft.levelRenderer.isSectionCompiledAndVisible(BlockPos.containing(at), solid(minecraft)) || !minecraft.levelRenderer.isSectionCompiledAndVisible(BlockPos.containing(at.x, 62, at.z), solid(minecraft))) {
                    return false;
                }
            }
            return true;
        }
        // What's near the camera: farther off, the far view stands in for the ground (FarView).
        double reach = Mth.clamp(view.from().distanceTo(view.lookFrom()), 44, 70);
        Vec3 way = view.lookFrom().subtract(view.from()).normalize();
        if (!FarView.ready(view.from())) {
            return false;
        }
        if (FarView.whole(view.from())) {
            return script != Cinema.SUMMIT || shot != 3 || Cinema.find("LettuceK") != null;
        }
        // Ground past what the server sends round the player never comes: the far view is all there'll be of it.
        LocalPlayer player = minecraft.player;
        double sent = minecraft.options.getEffectiveRenderDistance() * 16 - 24;
        for (double along = 0.3; along <= 1.0; along += 0.35) {
            for (int side = -1; side <= 1; side++) {
                Vec3 at = view.from().add(way.yRot(side * 0.55F).scale(reach * along));
                if (player != null && Math.max(Math.abs(at.x - player.getX()), Math.abs(at.z - player.getZ())) > sent) {
                    continue;
                }
                boolean there = false;
                for (int down = 0; down < 5 && !there; down++) {
                    there = minecraft.levelRenderer.isSectionCompiledAndVisible(BlockPos.containing(at.x, at.y - down * 16, at.z), solid(minecraft));
                }
                if (!there) {
                    return false;
                }
            }
        }
        return true;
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

    // What the server says in words.

    private static void readWire(Objective objective) {
        Component text = objective.getDisplayName();
        if (text.equals(wireSeen)) {
            return;
        }
        wireSeen = text;
        String json = text.getString();
        if (!json.startsWith("{")) {
            return;
        }
        try {
            wire = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("[Unstable] The mission's state can't be read", e);
            return;
        }
        int newest = lastSaid;
        for (com.google.gson.JsonElement element : wire.getAsJsonArray("say")) {
            JsonObject line = element.getAsJsonObject();
            int number = line.get("n").getAsInt();
            if (number > lastSaid && lastSaid >= 0) {
                saying.add(new String[] {line.get("who").getAsString(), line.get("text").getAsString()});
            }
            newest = Math.max(newest, number);
        }
        while (saying.size() > 4) {
            // Behind the times: what's on the screen stays, the oldest after it goes.
            String[] shown = saying.removeFirst();
            saying.removeFirst();
            saying.addFirst(shown);
        }
        lastSaid = Math.max(0, newest);
    }

    private static JsonObject part(String name) {
        return wire.has(name) ? wire.getAsJsonObject(name) : new JsonObject();
    }

    private static int number(JsonObject from, String name) {
        return from.has(name) ? from.get(name).getAsInt() : 0;
    }

    private static boolean flag(JsonObject from, String name) {
        return from.has(name) && from.get(name).getAsBoolean();
    }

    private static int lawCount() {
        return number(part("city"), "law");
    }

    /** Lines said in play: one at a time, long enough to read, where the briefings show theirs. */
    private static void captions(JsonObject hud, long now) {
        boolean law = lawCount() > 0;
        if (law && !lawWas) {
            lawAt = now;
            // The captain's order cuts in on whatever was being said.
            while (saying.size() > 1) {
                saying.poll();
                sayingSince = 0;
            }
        }
        lawWas = law;
        String[] line = saying.peek();
        if (line == null || hud.has("cine")) {
            return;
        }
        if (sayingSince == 0) {
            sayingSince = now;
        }
        if (now - sayingSince > 1700 + line[1].length() * 45L) {
            saying.poll();
            sayingSince = 0;
            return;
        }
        hud.addProperty("speaker", line[0]);
        hud.addProperty("caption", line[1]);
    }

    /** A trader was spoken to: the scene opens, and draws itself through the page. */
    private static void talk(Minecraft minecraft, JsonObject hud) {
        JsonObject city = part("city");
        int talk = number(city, "talk");
        if (talk > 0 && talk != lastTalk) {
            if (minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new TalkScreen(number(city, "shop"), number(city, "kind") == 1));
                lastTalk = talk;
            }
        }
        if (minecraft.gui.screen() instanceof TalkScreen scene) {
            if (minecraft.player != null && minecraft.player.isDeadOrDying()) {
                scene.onClose();
                return;
            }
            scene.write(hud, number(city, "done"));
        }
    }

    // The missions card.

    static String clock(int ticks) {
        int tenths = ticks / 2;
        return String.format(java.util.Locale.ROOT, "%d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10);
    }

    private static void line(com.google.gson.JsonArray lines, String text, String color) {
        com.google.gson.JsonArray line = new com.google.gson.JsonArray();
        line.add(text);
        line.add(color);
        lines.add(line);
    }

    private static void button(com.google.gson.JsonArray buttons, String action, String label) {
        com.google.gson.JsonArray button = new com.google.gson.JsonArray();
        button.add(action);
        button.add(label);
        buttons.add(button);
    }

    /** The card's one big button: the next mission. */
    private static void big(JsonObject passed, String action, String label, String under, int mission) {
        JsonObject big = new JsonObject();
        big.addProperty("action", action);
        big.addProperty("label", label);
        big.addProperty("under", under);
        big.addProperty("mission", mission);
        passed.add("big", big);
    }

    /** The outlined places, as the server marks them; the same ones may be dug or built on (Spots). */
    private static void readSpots() {
        java.util.List<Object[]> found = new java.util.ArrayList<>();
        java.util.Set<BlockPos> dig = new java.util.HashSet<>(), place = new java.util.HashSet<>();
        if (wire.has("spots")) {
            for (com.google.gson.JsonElement element : wire.getAsJsonArray("spots")) {
                com.google.gson.JsonArray one = element.getAsJsonArray();
                Object[] spot = new Object[8];
                spot[0] = one.get(0).getAsString();
                for (int i = 1; i < 7; i++) {
                    spot[i] = one.get(i).getAsDouble();
                }
                spot[7] = one.get(7).getAsString();
                found.add(spot);
                java.util.Set<BlockPos> into = spot[0].equals("dig") ? dig : place;
                for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing((Double) spot[1], (Double) spot[2], (Double) spot[3]),
                        BlockPos.containing((Double) spot[4] - 0.5, (Double) spot[5] - 0.5, (Double) spot[6] - 0.5))) {
                    into.add(pos.immutable());
                }
            }
        }
        spots = found;
        Spots.set(dig, place);
    }

    /** Which scene is playing, and how far into its shot (seconds), for what's drawn only in scenes (Orbital). */
    /** A scene's on: everyone in it is drawn however far off they are, and nothing of the game's own edges shows. */
    /** Whether a scene's people stand in daylight on land whose own light hasn't come yet. */
    public static boolean daylit() {
        return Cinema.active() && scenery() && FarView.whole(Minecraft.getInstance().gameRenderer.mainCamera().position());
    }

    public static boolean filming() {
        return Cinema.active();
    }

    /** How often each place has been struck by now, a letter each; the scene's three as they go off. */
    static String struck() {
        String times = wire.has("hole") ? wire.get("hole").getAsString() : "";
        double time = sceneTime(Cinema.ORBITAL, 0);
        if (time < 0) {
            return times;
        }
        StringBuilder out = new StringBuilder();
        for (int n = 0; n < Council.DROPS.length; n++) {
            out.append(time > Council.DROPS[n] + 4 ? '1' : '0');
        }
        return out.toString();
    }

    /** How far out the last hole on each place reaches by now. */
    static double[] holes() {
        double[] out = new double[Scars.STRIKES.length];
        double time = sceneTime(Cinema.ORBITAL, 0);
        for (int n = 0; n < out.length; n++) {
            out[n] = time >= 0 && n < Council.DROPS.length ? Math.max(0, time - Council.DROPS[n] - 4) * 20 * Council.WAVE : 200;
        }
        return out;
    }

    /** Until when the screen stays black for a scene that follows this one at once. */
    private static long chained;
    /** The render distance to go back to after the first briefing, which needs all of the outpost at once. */
    private static int near8;
    private static void reach(Minecraft minecraft, int chunks) {
        minecraft.options.renderDistance().set(chunks);
        minecraft.options.broadcastOptions(); // the server sends as far as it's told, not as far as it's drawn
    }

    /** How many of its shots have been looked at while it loads. */
    private static int looked;

    /** The ground kept is round the player while the first briefing's on, who stands in the middle of all its shots; round the camera otherwise. */
    public static Vec3 centre(Vec3 camera) {
        LocalPlayer player = Minecraft.getInstance().player;
        return near8 >= 0 && player != null && lastStage == Mission.Stage.BRIEF.ordinal() && player.position().distanceToSqr(Mission.HALFWAY) < 100 ? player.position() : camera;
    }

    private static Cinema.@Nullable Shot lostShot;
    private static long lostSubject;
    private static int nuke = -1;
    private static long nukeSince;
    private static long rodSince;

    /** Which strike of the battle's is on its way down or going off, or -1. */
    static int nuke() {
        int now = wire.has("nuke") ? number(wire, "nuke") : -1;
        if (now != nuke) {
            nuke = now;
            nukeSince = Util.getMillis();
        }
        return nuke;
    }

    /** Seconds since its rod broke. */
    static double nukeTime() {
        return (Util.getMillis() - nukeSince) / 1000.0;
    }

    /** Seconds from the scene's great moment, less than nothing before it: the first explosion, the first off the wall. */
    private static double moment() {
        Cinema.Script script = Cinema.script();
        double time = Cinema.time(), boom = Council.DROPS[0] + 4;
        return script == Cinema.SUMMIT ? time - 24.6 - boom : script == Cinema.ORBITAL ? time - boom : script == Cinema.PARLEY ? time - 38.4 : time;
    }

    /** Where the last fight's got to, for its music: what each part of it's called on the page. */
    private static String cue(int stage) {
        if (stage < Mission.Stage.M4_BRIEF.ordinal() || stage > Mission.Stage.M4_DONE.ordinal()) {
            return "";
        }
        if (Cinema.active()) {
            Cinema.Script script = Cinema.script();
            if (script == Cinema.SUMMIT || script == Cinema.ORBITAL) {
                return "arrive";
            }
            if (script == Cinema.PARLEY) {
                return "talk";
            }
            if (script == Cinema.SCENES[Council.SURRENDER]) {
                return "yield";
            }
            if (script == Cinema.SCENES[Council.TAKEN]) {
                return "taken";
            }
        }
        if (stage != Mission.Stage.M4_PLAY.ordinal()) {
            return "";
        }
        int step = number(wire, "step");
        return step == Council.HOLD ? "fight" : step == Council.BATTLE ? wire.has("last") ? "last" : "horde" : "";
    }

    static double sceneTime(Cinema.Script script, int shot) {
        if (!Cinema.active() || Cinema.script() != script) {
            return -1;
        }
        double t = Cinema.time() - Cinema.shotStart(shot);
        return t;
    }

    /** Whether the land beyond the render distance is drawn in play too: round the council, where the mountains stand over it all. */
    static boolean vista() {
        LocalPlayer player = Minecraft.getInstance().player;
        return lastStage == Mission.Stage.M4_PLAY.ordinal()
                || lastStage == Mission.Stage.M4_DONE.ordinal() && player != null && player.getX() > Region.COUNCIL.x && player.getX() < Region.COUNCIL.x + Region.COUNCIL.width
                        && player.getZ() > Region.COUNCIL.z && player.getZ() < Region.COUNCIL.z + Region.COUNCIL.depth;
    }

    /** The result card (a mission passed, a replay finished) and the missions card from the pause menu. */
    private static void card(Minecraft minecraft, ClientLevel level, Objective objective, int stage, JsonObject hud, long now) {
        JsonObject run = part("run");
        boolean replaying = flag(run, "replay");
        if (replaying && run.has("start") && !hud.has("cine")) {
            hud.addProperty("clock", clock((int) Math.max(0, level.getGameTime() - run.get("start").getAsLong())));
            int best = number(run, "best");
            hud.addProperty("clockBest", best > 0 ? "Best " + clock(best) : "No best time yet");
        }
        boolean passedOne = stage == Mission.Stage.PASSED.ordinal();
        boolean passedTwo = stage == Mission.Stage.M2_DONE.ordinal() && !cityClosed;
        boolean passedThree = stage == Mission.Stage.M3_PASSED.ordinal();
        boolean passedFour = stage == Mission.Stage.M4_DONE.ordinal();
        if (cardOpen && !(minecraft.gui.screen() instanceof MissionCardScreen)) {
            cardOpen = false;
        }
        if (goOn && !hud.has("cine")) {
            goOn = false;
            boolean over = stage == Mission.Stage.PASSED.ordinal() || stage == Mission.Stage.M2_DONE.ordinal() || stage == Mission.Stage.M3_PASSED.ordinal();
            if (over && !replaying && !flag(run, "back")) {
                cardAction("continue"); // the menu's button said the next mission's name: no card in between
                return;
            }
        }
        if (hud.has("cine") || !passedOne && !passedTwo && !passedThree && !passedFour && !cardOpen) {
            return;
        }
        JsonObject passed = new JsonObject();
        com.google.gson.JsonArray lines = new com.google.gson.JsonArray();
        com.google.gson.JsonArray buttons = new com.google.gson.JsonArray();
        int best = number(run, "best");
        String level2 = new String[] {"Easy", "Medium", "Hard"}[Mth.clamp(score(level, objective, "#difficulty"), 0, 2)];
        boolean next = true;
        boolean finished = flag(wire, "finished");
        if (passedThree || passedFour) {
            next = now - passedLater > 1200;
            if (passedThree) {
                passed.addProperty("title", "MISSION PASSED");
                passed.addProperty("name", "Breaking Wemmbu Out");
                line(lines, "Wemmbu is free. Nobody has ever broken out of there before.", "#7cf0a2");
                line(lines, "Next: Mission 04, The Northern Council", "#ffd479");
                big(passed, "continue", "PLAY NEXT MISSION", "04  The Northern Council", 4);
                if (finished) {
                    button(buttons, "play 3", "Play Mission 03 Again");
                }
            } else {
                passed.addProperty("title", "CHAPTER ONE COMPLETE");
                passed.addProperty("name", "The Northern Council");
                line(lines, "The prison is broken, the Law\u2019s army is gone, and LettuceK is in chains.", "#7cf0a2");
                line(lines, "Good job. Seriously. Your journey is not over: Chapter Two is coming.", "#ffd479");
                button(buttons, "play 4", "Play the Law Fight Again");
                button(buttons, "play 3", "Play the Prison Break Again");
                button(buttons, "play 2", "Capital City");
                button(buttons, "replay", "Mission 01");
            }
            button(buttons, "inventory", "Inventory");
            button(buttons, "menu", "Main Menu");
            if (next && minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new MissionCardScreen(false));
            }
        } else if (cardOpen && !passedOne) {
            int done = Integer.bitCount(number(part("city"), "done"));
            boolean city = stage >= Mission.Stage.M2_BRIEF.ordinal() && stage <= Mission.Stage.M2_DONE.ordinal();
            passed.addProperty("title", "MISSIONS");
            if (replaying) {
                passed.addProperty("name", "Replaying The Prison Book");
                line(lines, "Leave now and your own inventory comes straight back", "#7cf0a2");
                button(buttons, "resume", "Keep Playing");
                button(buttons, "quitreplay", "Quit Replay");
            } else {
                boolean two = stage >= Mission.Stage.M2_DONE.ordinal(), three = finished || stage >= Mission.Stage.M3_PASSED.ordinal();
                passed.addProperty("name", stage == Mission.Stage.M2_DONE.ordinal() ? "Capital City is yours to explore" : "Chapter One");
                line(lines, "01  The Prison Book  \u00B7  passed" + (best > 0 ? "  \u00B7  best on " + level2 + " " + clock(best) : ""), "#ffffff");
                line(lines, "02  The Market Run  \u00B7  " + (two ? "passed" : done + "/" + Deals.SHOPS.length + " trades"), "#ffffff");
                line(lines, "03  Breaking Wemmbu Out  \u00B7  " + (three ? "passed" : two ? "open" : "locked"), "#ffffff");
                line(lines, "04  The Northern Council  \u00B7  " + (finished ? "passed" : three ? "open" : "locked"), "#ffffff");
                if (stage == Mission.Stage.M2_DONE.ordinal()) {
                    big(passed, "continue", "PLAY NEXT MISSION", "03  Breaking Wemmbu Out", 3);
                }
                button(buttons, "resume", "Keep Playing");
                if (city) {
                    button(buttons, "replay", "Replay Mission 01");
                }
                if (finished) {
                    button(buttons, "play 3", "Mission 03");
                    button(buttons, "play 4", "Mission 04");
                }
            }
            button(buttons, "menu", "Main Menu");
        } else if (passedTwo) {
            next = now - m2DoneAt > 5200;
            passed.addProperty("title", "MISSION PASSED");
            passed.addProperty("name", "The Market Run");
            line(lines, "Netherite \u00B7 Sharpness V \u00B7 Totems \u00B7 Strength II \u00B7 Invisibility \u00B7 TNT", "#7cf0a2");
            line(lines, "Next: Mission 03, Breaking Wemmbu Out", "#ffd479");
            big(passed, "continue", "PLAY NEXT MISSION", "03  Breaking Wemmbu Out", 3);
            button(buttons, "city", "Explore the City First");
            button(buttons, "inventory", "Inventory");
            button(buttons, "menu", "Main Menu");
            if (!next) {
                hud.addProperty("speaker", "maz_35");
                hud.addProperty("caption", "NOW you look like trouble. Next stop, the prison. We gotta break Wemmbu out.");
            } else if (minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new MissionCardScreen(false));
            }
        } else {
            boolean replayed = score(level, objective, "rReplay") == 1;
            next = now - passedAt > (replayed ? 1500 : 9000);
            passed.addProperty("replay", replayed);
            passed.addProperty("title", replayed ? "REPLAY FINISHED" : "MISSION PASSED");
            passed.addProperty("name", "The Prison Book");
            int apples = Math.max(0, score(level, objective, "rApples")), charges = Math.max(0, score(level, objective, "rCharges"));
            int pearls = Math.max(0, score(level, objective, "rPearls")), tray = Math.max(0, score(level, objective, "rTray"));
            passed.addProperty("apples", apples);
            passed.addProperty("charges", charges);
            passed.addProperty("pearls", pearls);
            passed.addProperty("tray", tray);
            int time = number(run, "time");
            if (time > 0) {
                int falls = number(run, "falls");
                line(lines, level2 + "  \u00B7  " + clock(time) + "  \u00B7  " + (falls == 0 ? "no deaths" : falls == 1 ? "1 death" : falls + " deaths"), "#ffffff");
                line(lines, flag(run, "record") ? "New best time!" : "Best on " + level2 + ": " + clock(best), flag(run, "record") ? "#ffd479" : "#d3dbe4");
            }
            if (replayed) {
                line(lines, "Your own inventory is back, just as it was", "#7cf0a2");
            } else {
                line(lines, "+" + apples + " Golden Apples  \u00B7  +" + charges + " Wind Charges  \u00B7  +" + pearls + " Ender Pearls", "#7cf0a2");
                if (tray > 0) {
                    line(lines, tray + " more in your supplies tray", "#ffd479");
                }
            }
            if (flag(run, "back")) {
                button(buttons, "continue", "Back to Where You Were");
            } else {
                big(passed, "continue", "PLAY NEXT MISSION", "02  The Market Run", 2);
            }
            button(buttons, "replay", replayed ? "Try Again" : "Replay Mission 01");
            button(buttons, "inventory", "Inventory");
            button(buttons, "menu", "Main Menu");
            if (next && minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new MissionCardScreen(false));
            }
            if (!next && !replayed) {
                double t = (now - passedAt) / 1000.0;
                if (t > 2.5 && t < 6.0) {
                    hud.addProperty("speaker", "maz_35");
                    hud.addProperty("caption", "Hold on to those guards\u2019 gear. I know a city where people pay well for it.");
                } else if (t >= 6.0) {
                    hud.addProperty("speaker", "maz_35");
                    hud.addProperty("caption", "Capital City. You\u2019ll need better armor before we go near that prison.");
                }
            }
        }
        passed.addProperty("next", next);
        passed.add("lines", lines);
        passed.add("buttons", buttons);
        hud.add("passed", passed);
    }

    private static void closeCard(Minecraft minecraft) {
        cardOpen = false;
        if (minecraft.gui.screen() instanceof MissionCardScreen) {
            minecraft.gui.setScreen(null);
        }
    }

    /** Whether a mission's world is open. */
    public static boolean inMission() {
        return shown;
    }

    /** Whether the pause menu offers the missions card: once Mission 01 is passed, or during a replay. */
    public static boolean hasCard() {
        return shown && (flag(part("run"), "replay") || lastStage >= Mission.Stage.PASSED.ordinal());
    }

    /** The pause menu's Missions button. */
    public static void openCard() {
        cardOpen = true;
        Minecraft.getInstance().gui.setScreen(new MissionCardScreen(true));
    }

    /** A button of the page's card. */
    public static void cardAction(String action) {
        switch (action) {
            case "leave" -> requestLeave();
            case "city" -> {
                cityClosed = true;
                closeCard(Minecraft.getInstance());
            }
            case "replay", "quitreplay", "continue", "play 2", "play 3", "play 4" -> {
                closeCard(Minecraft.getInstance());
                passedAt = Util.getMillis();
                ask = action;
            }
            case "resume" -> closeCard(Minecraft.getInstance());
            default -> {}
        }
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

    private static void startBriefing(Minecraft minecraft, LocalPlayer player, Cinema.Script script) {
        briefingStarted = true;
        saying.clear(); // whatever was being said, this is what's happening now
        sayingSince = 0;
        if (!Cinema.active()) {
            hudWasHidden = minecraft.gui.hud.isHidden(); // one scene cut into another keeps what was before both
        }
        if (!minecraft.gui.hud.isHidden()) {
            minecraft.gui.hud.toggle();
        }
        // The settle ends where play begins, wherever the unseen player stands meanwhile.
        if (script == Cinema.CITY || script == Cinema.OUTPOST) {
            Vec3 begins = script == Cinema.CITY ? City.START : Mission.START;
            Cinema.settleTo(begins.add(0, player.getEyeHeight(), 0), 180.0F, 0.0F);
        }
        Cinema.start(script, player.position());
        if (scene >= 0) {
            player.connection.sendCommand("unstable briefing shot 0");
        }
        minecraft.gui.setScreen(new CutsceneScreen());
    }

    /** The briefing's end, skipped or not: camera, HUD and controls back exactly once; the server hears of it. */
    private static void finishBriefing(Minecraft minecraft) {
        if (briefingDone) {
            return;
        }
        briefingDone = true;
        chained = Cinema.script() == Cinema.SUMMIT ? Util.getMillis() + 4000 : 0;
        if (near8 > 0) {
            reach(minecraft, near8);
            near8 = 0;
        }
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
        chained = 0;
        looked = 0;
        if (near8 > 0) {
            reach(minecraft, near8);
            near8 = 0;
        }
        sentShot = 0;
        heldShot = 0;
        passedAt = 0;
        framesInWorld = 0;
        lastStage = -1;
        titleUntil = 0;
        wireSeen = null;
        wire = new JsonObject();
        saying.clear();
        sayingSince = 0;
        lastSaid = -1;
        lastTalk = -1;
        lastBriefed = false;
        sceneSeen = -1;
        scene = -1;
        cityClosed = true;
        spots = java.util.List.of();
        Spots.set(java.util.Set.of(), java.util.Set.of());
        cardOpen = false;
        ask = "";
        lawWas = false;
        Cinema.talkOver();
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
            case LOOT -> {
                int left = number(wire, "loot");
                text = "Pick up the guards\u2019 gear \u00B7 " + left + " left";
                icon = "stash";
                color = "gold";
                target = nearestItem(minecraft, player);
                name = "Dropped gear";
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
            case M2_CITY, M2_DONE -> {
                JsonObject city = part("city");
                int done = number(city, "done"), law = lawCount();
                int shop = Deals.SHOPS.length;
                for (int one : Deals.ORDER) {
                    if (shop == Deals.SHOPS.length && (done & 1 << one) == 0) {
                        shop = one;
                    }
                }
                if (law > 0) {
                    text = "The Law is after you \u00B7 " + law + " soldiers";
                    icon = "swords";
                    color = "red";
                } else if (shop < Deals.SHOPS.length) {
                    Deals.Shop next = Deals.SHOPS[shop];
                    text = next.goal();
                    icon = shop == Deals.SMITH ? "swords" : "diamond";
                    color = "gold";
                    double near = at.distanceTo(next.at());
                    boolean onStreet = at.z < CityMap.CITY + 1045 && Math.abs(at.x - next.door().x) > 6;
                    target = near < 9 ? next.at().add(0, 2.4, 0) : onStreet ? new Vec3(next.door().x, 43, CityMap.CITY + 1040.5) : next.door();
                    name = near < 14 ? next.name() : next.shop();
                } else {
                    text = "Explore Capital City";
                    icon = "diamond";
                    color = "green";
                }
                for (Deals.Shop any : Deals.SHOPS) {
                    if (law == 0 && at.distanceTo(any.at()) < 5.0) {
                        prompt = key(minecraft.options.keyUse) + " \u2022 Talk to " + any.name();
                    }
                }
            }
            case M3_PLAY, M4_PLAY -> {
                JsonObject goal = part("goal");
                text = goal.has("text") ? goal.get("text").getAsString() : "";
                icon = goal.has("icon") ? goal.get("icon").getAsString() : "diamond";
                color = goal.has("color") ? goal.get("color").getAsString() : "gold";
                if (goal.has("x")) {
                    target = new Vec3(goal.get("x").getAsDouble(), goal.get("y").getAsDouble(), goal.get("z").getAsDouble());
                    name = goal.get("name").getAsString();
                }
                if (goal.has("prompt")) {
                    prompt = goal.get("prompt").getAsString();
                }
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
        if (text.isEmpty()) {
            return;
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

    /** The nearest thing lying on the ground. */
    private static @Nullable Vec3 nearestItem(Minecraft minecraft, LocalPlayer player) {
        ClientLevel level = minecraft.level;
        if (level == null) {
            return null;
        }
        Vec3 best = null;
        double bestDistance = Double.MAX_VALUE;
        for (net.minecraft.world.entity.Entity entity : level.entitiesForRendering()) {
            if (entity instanceof net.minecraft.world.entity.item.ItemEntity && entity.distanceTo(player) < bestDistance) {
                bestDistance = entity.distanceTo(player);
                best = entity.position().add(0, 0.6, 0);
            }
        }
        return best;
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
                    && mannequin.getProfile().name().orElse("").startsWith("law_")) {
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
