# Mission 01, The Prison Book

Start your journey (main menu, with Difficulty: Easy, Medium or Hard) → loading screen (Before Dawn) →
an 18-second briefing (maz_35, subtitled; hold Space, Enter, Escape or a mouse button for 750 ms to
skip) → two Law soldiers at the open front arch (Defeat the guards 0/2) → Take the red book (the
vault seals, Vault Ambush starts) → five bandits (Defeat the bandits 0/5) → both exits open → stash
the book in the barrel under the oak → MISSION PASSED → back to the menu. Stages: BRIEF, APPROACH,
GATE_FIGHT, BOOK, VAULT_FIGHT, TREE, STASH, PASSED.

## Where things are

| Part | File |
| --- | --- |
| Map art and route | `build.cjs` (writes `blocks.gz`, `palette.json`), checked by `check.cjs` |
| State contract | `mission.mjs`, tested by `test.mjs` |
| Map in the game | `encode.py` → `client/.../mission/MissionMapData.java`; `MissionGenerator` (world generator `minecraft:unstable_mission`) |
| Mission logic (server thread) | `Mission.java`: stages, checkpoint, saving (`unstable-mission.json` in the world folder), the `/unstable` command |
| Doors | `Doors.java`: 350 ms shutters, one layer a tick, chain sounds, and they wait for anyone standing in them |
| Bandits | `Bandits.java` and `GridPath.java`: native mannequin NPCs that fight by player rules. Covered in the next section |
| Kit and crest | `MissionKit.java` |
| Briefing camera, HUD state | `Cinema.java`, `CutsceneScreen.java`, `MissionClient.java` |
| Loading screen, HUD, music | `app-web/src/main/ts/unstable.ts` (`installMission`), `app-web/src/main/web/unstable/mission/` |

The rebuild steps: `node build.cjs && node check.cjs && node test.mjs`, then `python3 encode.py`.

## Checkpoints and items

A death never sends you back to the start, and no checkpoint hands out new supplies: each one puts
back exactly the inventory saved with it (every slot and the selected one).

| Where you die | Back to | Inventory |
| --- | --- | --- |
| Before or during the gate fight | Down the street, both soldiers back at their posts | As the mission began |
| After the gate, before the book | The front court | As both soldiers fell |
| In the vault | Facing the book, soldiers still down, bandits reset | As the book was touched |
| On the escape | Just past the east gate, the book kept | As it was |

The kit is given once per fresh mission. The red book is a quest item kept outside the inventory
(the small book slot under the objective), so picking it up never moves, replaces or drops anything.
Mission bots drop nothing. A mission played again after it was passed starts fresh; its completion is
recorded once.

## The bandits

The bandits are written for this client from Minecraft's own combat numbers, not taken from any
other bot:

- **Movement** matches a player's: walking speed, the sprint bonus, sprint-jumps, and slowing to a fifth
  behind a shield. They path over the live blocks with A*, which handles steps, drops, diagonals that
  never clip a corner and shut gates. When they can't move, they jump, sidestep and then re-path. They
  dig out with the pickaxe if that fails. Only after 8 seconds stuck and out of the player's sight do
  they return to their anchor.
- **Sword timing:** they swing only on a full charge (12.5 ticks for a diamond sword). Sprint hits add
  knockback, then they w-tap to restart the sprint. Some hits are jump crits landed on the way down.
  Sharpness, knockback, crit sounds and particles all apply. Reach is 3 blocks, and they need line of
  sight and to be facing the player, turning at a human rate.
- **Shields:** a bandit raises its shield when you are charged and facing it, and drops it the moment
  you swing, then counter-hits. An axe on a raised shield disables it for 5 seconds. Against your shield
  they circle to its open side.
- **Supplies:** each bandit has 4 golden apples, 8 steak and an unenchanted diamond pickaxe. At 5
  hearts or less it backs off and eats a golden apple, which takes 32 ticks and applies the apple's
  real absorption and regeneration. When a little hurt and nobody is close, it eats steak. Mannequins
  have no hunger bar, so steak heals 4 health when finished.
- **Digging out:** if a bandit has been stuck for 2 seconds or has no path at all, it switches to the
  pickaxe. It mines the block in its way toward you at a player's breaking speed, with the crack
  animation. It never mines the mission doors, the lectern, barrel, chests or banners, or anything
  unbreakable.
- **Group:** two press, two flank behind your shoulder and one guards the exit. Only two are engaged at
  a time and the turn rotates, while the rest circle and block. At most two swings land in any second
  (Story.md).

Every 2 seconds the game logs a `[Unstable] Bandits` line with each bandit's position, path, stuck
counter, swings, hits, crits and blocks, plus the player's health.

## VexBot

The user supplied VexBot 3.3.37, which is a Fabric mod marked All-Rights-Reserved. The client has no
Fabric loader and the repository is public. So no VexBot code, binary or asset is included, and none
was decompiled into this project. The bandits above are this client's own implementation.

## Developer controls

These controls are not shown in any menu. Each command must carry a key that the server makes fresh on every start and passes only to the game client (scoreboard holder `#key`), so typing `/unstable dev ...` into chat does nothing. The page's developer hook adds the key:

- `dev restart`: resets to the briefing
- `dev gate`: skips the briefing and goes to the street before the arch
- `dev killguard <0-1>`: defeats one gate soldier
- `dev bench`: the difficulty benchmark (below)
- `dev book`: defeats both soldiers and jumps to the lectern
- `dev kill <0-4>`: defeats one bandit
- `dev tree`: ends the fight and jumps to the oak
- `dev die`: kills the player, to test the checkpoints

The page queues them, without the key, with `window.__unstable.dev("unstable dev book")`, which the browser check uses.

## Known gaps

- The Law visuals are provisional (see `REFERENCES.md`).
- The bandits use simple steering, not pathfinding. If one is stuck for 5 seconds it returns to its
  anchor.
- The world border is 500 blocks wide, and the route guard warns a player 38 blocks off the route,
  then returns them at 55 blocks.
