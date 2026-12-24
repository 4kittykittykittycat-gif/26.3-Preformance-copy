# Capital City (Mission 02)

The map is `Merchant-Plains.litematic`: the city was built by **cosmic_gamerYT**, with plains added round it. These
scripts pack it into `app-web/src/main/web/unstable/mission/city.zip`, which the server's worker streams a tile at a time
(`client/.../mission/CityMap.java`).

| Script | What it does |
| --- | --- |
| `lit.py <file> save` | Decodes the litematic into numpy files in `/tmp` |
| `repair.py` | Builds what the schematic is missing: the south wall and its gate, half a park, the station's towers |
| `shops.py` | Turns nine houses on the market street into Mission 02's shops |
| `pack.py /tmp opaque.txt <out.zip>` | Fills what nobody can see with stone, finds where people can walk, writes the tiles |

`opaque.txt` lists the full, opaque blocks (from the game's models). Needs numpy.
