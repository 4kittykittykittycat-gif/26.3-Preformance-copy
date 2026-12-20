# Mission 01, The Prison Book

Start your journey (main menu) → loading screen (Before Dawn) → an 18-second briefing (maz_35,
subtitled, Space / Enter / Escape / click skips) → reach the Law vault → break the lock with the axe →
take the red book (the door slams, Vault Ambush starts in the same tick) → five bandits → the east gate
rattles open → stash the book in the barrel under the oak → MISSION PASSED → back to the menu.

## Where things are

| Part | File |
| --- | --- |
| Map art and route | `build.cjs` (writes `blocks.gz`, `palette.json`), checked by `check.cjs` |
| State contract | `mission.mjs`, tested by `test.mjs` |
| Map in the game | `encode.py` → `client/.../mission/MissionMapData.java`; `MissionGenerator` (world generator `minecraft:unstable_mission`) |
| Mission logic (server thread) | `Mission.java`: stages, checkpoint, saving (`unstable-mission.json` in the world folder), the `/unstable` command |
| Doors | `Doors.java`: 350 ms shutters, one layer a tick, chain sounds, and they wait for anyone standing in them |
| Bandits | `Bandits.java`: native mannequin NPCs. Two press, two flank, one guards the exit. A shield is raised before the first swing, and no more than two swings happen at a time |
| Kit and crest | `MissionKit.java` |
| Briefing camera, HUD state | `Cinema.java`, `CutsceneScreen.java`, `MissionClient.java` |
| Loading screen, HUD, music | `app-web/src/main/ts/unstable.ts` (`installMission`), `app-web/src/main/web/unstable/mission/` |

The rebuild steps: `node build.cjs && node check.cjs && node test.mjs`, then `python3 encode.py`.

## Checkpoints

A death never sends you back to the start. You respawn at the current stage's checkpoint with a fresh kit:

| Stage | Checkpoint |
| --- | --- |
| Reach the vault | The start |
| Break the lock | In front of the lock |
| Take the book | Inside the vault, facing the book |
| Fight | Inside the vault before the pickup. The book goes back on the lectern and the bandits reset |
| Escape to the oak | Just past the east gate, with the book in slot 9 |

## VexBot

No authorised, compatible VexBot install exists for this client. The client is a browser build with no
mod loader, no external server and no multiplayer. So the native fallback from the handoff is used:
five locally controlled humanoid NPCs (`minecraft:mannequin`), each with a unique tag
(`unstable_bandit_0..4`). The mission scopes them to its own instance and ignores stale ones from
earlier attempts. No VexBot code, binary or command is included.

## Developer controls

These controls are not shown in any menu, and typing them into chat does nothing. They respond only after
the page's developer hook has queued one in this session:

- `/unstable dev restart`: resets to the briefing
- `/unstable dev lock`: jumps to the vault lock
- `/unstable dev book`: opens the vault and jumps to the lectern
- `/unstable dev kill <0-4>`: defeats one bandit
- `/unstable dev tree`: ends the fight and jumps to the oak
- `/unstable dev die`: kills the player, to test the checkpoints

The page queues them with `window.__unstable.dev("unstable dev book")`, which the browser check uses.

## Known gaps

- The Law visuals are provisional (see `REFERENCES.md`).
- The bandits use simple steering, not pathfinding. If one is stuck for 5 seconds it returns to its
  anchor.
- The world border is 500 blocks wide, and the route guard warns a player 38 blocks off the route,
  then returns them at 55 blocks.
