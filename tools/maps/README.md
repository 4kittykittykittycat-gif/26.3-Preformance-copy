# The Law's prison and the northern council (Missions 03 and 04)

Both maps were built by **abfielder**. These scripts put land round them and pack them into
`app-web/src/main/web/unstable/mission/prison.zip` and `council.zip`, which the server's worker streams a tile at a time
(`client/.../mission/Region.java`).

| Script | What it does |
| --- | --- |
| `land.py` | Grows the land outward from each map's edges (500 blocks and more round the prison), takes the snow off the council, opens the vent and the stairs, sets the doors that TNT opens |
| `pack.py` | Fills what nobody can see with stone and writes the tiles |
| `real/` | The scenes' true land: every block face a scene's camera can see, with its own texture and light, merged into quads (`all.sh`; drawn by `RealView.java` wherever the game's own chunks aren't there yet) |
| `far.py` | The far view: every column's height and colour, coarser with distance, drawn where no chunks are loaded (`FarView.java`) |

The schematics are read with `tools/city/lit.py`. Needs numpy.
