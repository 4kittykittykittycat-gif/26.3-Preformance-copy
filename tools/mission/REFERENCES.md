# The LAW: reference check for Mission 01, The Prison Book

Status: **provisional**. No episode footage could be opened from the build workspace, so every visual
detail below still has to be checked against the episodes. No timestamps are recorded, because none
were verified. Nothing here was invented to fill that gap.

## Sources

| Source | What it was used for | Checked? |
| --- | --- | --- |
| [Unstable SMP — The LAW](https://www.youtube.com/watch?v=f_aRA-KcTQs) (episode named in the handoff) | Outpost exterior, ordinary soldier shield, hanging banner | **No.** The page could not be fetched here. Timestamps still need to be recorded. |
| [Fan battle map, "UnstableSMP Law Fight"](https://www.planetminecraft.com/project/unstablesmp-law-fight/) | Broad stone approach, monumental entrance, green and white shields (per the handoff) | No, not fetchable here. The Modrinth listing of the same pack says the map is CarpetPvpMaps' work: <https://modrinth.com/mod/unstablesmp-law-fight> |
| [Community banner "the LAW"](https://needcoolershoes.com/banners/14789/~the-law) | Secondary evidence for the crest | No, not fetchable here |
| [Commander banner variant](https://www.armortrims.com/gallery/banners/510a450c-22e4-4913-b4f0-c742631caa49) | Secondary evidence for a rank variant | No, not fetchable here |
| Parrot, "Unstable SMP: The First King" (transcript on cockatoo.com) | Story context: the Law is LettuceK's faction, presented as protecting the server and punishing criminals | Read as text only |

## What the mission uses now

- **Infantry crest (shields, the five bandits).** A green base with a white flower charge and a green
  border. This is the handoff's provisional crest, built once in `MissionKit.crest()` and used for
  every shield. The orientation, dye shades and layer order still need to be matched to footage.
- **Banners in the vault and hanging standards.** These use the same crest (`Mission.setUpWorld`, the
  banner `setblock` commands) and green and white wool cloth on chains in `build.cjs`.
- **The outpost.** The twin-spire stone fort is an original playable layout from the handoff, not a
  copy of any episode build. The art pass added the following to it: buttresses and arrow slits on
  the outer wall, masonry recesses with warm lamps in the vault, cart rails, a guard desk by the south
  gate, and cool dawn lamps along the east route. The route, door positions and line of sight to the
  lock are unchanged, and `check.cjs` and `test.mjs` still pass.

## Still to check against footage

1. A clear exterior of a smaller LAW post: its silhouette, materials and roof line compared with
   headquarters.
2. A front-facing ordinary soldier's shield: its base colour, the charge and which layers are
   above it.
3. A hanging banner, and whether outposts use the same banner as headquarters.
4. Rank variants (commander and others), so bandits stay "ordinary infantry".

When those are confirmed, change `MissionKit.crest()` (shields) and the banner patterns in
`Mission.java`. Both read from the same pattern list, so a single edit updates every shield and banner.
