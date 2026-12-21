# Mission map and book-phase reference

| File | What it is |
| --- | --- |
| `Prison-Record.schem` | The outpost (Sponge v2, 500 x 72 x 500, offset -250 -14 -250): the map Mission 01 and 02 play on |
| `convert.py` | The schematic to `blocks.gz`, `palette.json` and `banners.json` (needs `nbtlib` and `numpy`) |
| `encode.py` | `blocks.gz` and `palette.json` to `client/.../mission/MissionMapData.java` |
| `banners.json` | The 20 white wall banners with the yellow flower; the mission gives each its pattern once loaded |
| `mission.mjs`, `test.mjs` | The book phase at 20 Hz (pickup, 3 s grace, five bandits, the 5 s missing-book rule, the drop-off): the reference `Mission.java` follows |
| `score.mjs` | Last Crossing's mixer: the reference for the page's score (`unstable.ts`) |

Rebuild the map: `python3 convert.py && python3 encode.py`, then remove `blocks.gz` and `palette.json`.
Check the reference: `node test.mjs`.

Local positions: world y = local y + 64; paths and floors are at world 65. The vault chest is
(0, 66, -9), slot 13; the marked barrel is (-52, 66, -47); the gate is x -8..8 at z 66..78.
