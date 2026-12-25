"""Builds unstable/mission/skins.png: everyone's skins, 64 x 32 each, 16 across, then the three guests' 64 x 64 (Wemmbu twice: the prisoner, and as himself).

build.py <kept.pkl> <textures folder> <wemmbu.png> <flame.png> <lettuce.png> <wemmbu-himself.png> <out.png> <credits.md> [<guest.png> ...]"""
import pickle, sys
from PIL import Image
kept, folder, wemmbu, flame, lettuce, himself, out, credits = sys.argv[1:9]
guests = sys.argv[9:]  # ParrotX2, TheobaldTheBird, PrinceZam, SpokeIsHere, Eggchan, Lomedy, Mapicc, Jaden_Man, minutetech, TheG0DofWar
rows = pickle.load(open(kept, "rb"))
LEAVE = {int(x) for x in """3 6 9 10 12 13 17 18 19 26 27 30 31 33 34 35 36 38 39 42 44 45 51 54 60 62 69 70 72 73 74 79 90 94 97 99 103 113 115 117 118
128 129 131 134 135 136 139 140 142 145 146 153 154 155 161 162 163 164 169 170 171 173 174 176 181 182 186 187 188 190 196 197 202 204 205 206 209 210 218 221 228
231 235 236 254 257 258 267 268 270 271 272 273 274 279 282 283 290 291 292 293 295 299 300 301 302 304 305 306 307 308 309 314 316 317 318 319 320 325 326 333 334 335
341 342 343 344 347 350 352 353 354 356 357 358 360 294 236 229 284""".split()}
# The traders, in the order of Deals.SHOPS: Mabel, Kairo, Vesper, Pete, Brona, Nyx, Sol, Silk, Boomer.
FIRST = [126, 220, 247, 249, 98, 243, 241, 68, 339]
order = FIRST + [i for i in range(len(rows)) if i not in LEAVE and i not in FIRST]
count = len(order)
across, down = 16, (count + 15) // 16
sheet = Image.new("RGBA", (1024, down * 32 + 64), (0, 0, 0, 0))
lines = ["# Skins", "", "The people of Mission 02 to 04 wear skins made by players and shared under Creative Commons licences,",
         "from the collection at <https://github.com/shivajiva101/skin_db>. Each is used as it is, but for an extra set",
         "with the clothes' colours changed for the largest crowds.", "", "| Skin | By | Licence |", "| --- | --- | --- |"]
for k, i in enumerate(order):
    _, name, title, author, licence = rows[i]
    sheet.paste(Image.open(f"{folder}/{name}").convert("RGBA"), (k % 16 * 64, k // 16 * 32))
    lines.append(f"| {title} | {author} | {licence} |".replace("\n", " "))
for k, path in enumerate((wemmbu, flame, lettuce, himself, *guests)):
    sheet.paste(Image.open(path).convert("RGBA"), (k * 64, down * 32))
sheet.save(out)
open(credits, "w").write("\n".join(lines) + "\n")
print(count, "skins", sheet.size)
