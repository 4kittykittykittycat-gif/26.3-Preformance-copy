"""Capital City's market street: turns six of the city's own houses into the shops of Mission 02.

Coordinates are the city's own (x 0..1010, y 0..309, z 0..1123); the street runs along z 1029."""
import re


class Edit:
    def __init__(self, blocks, palette):
        self.blocks, self.palette, self.ids = blocks, palette, {}
        for i, state in enumerate(palette):
            self.ids.setdefault(self.text(state), i)

    @staticmethod
    def text(state):
        props = state.get("Properties", {})
        name = state["Name"].replace("minecraft:", "")
        return name + ("[" + ",".join(f"{k}={props[k]}" for k in sorted(props)) + "]" if props else "")

    def id(self, state):
        name, _, props = state.partition("[")
        pairs = sorted(p.split("=") for p in props.rstrip("]").split(",") if p)
        key = name + ("[" + ",".join("=".join(p) for p in pairs) + "]" if pairs else "")
        if key not in self.ids:
            entry = {"Name": "minecraft:" + name}
            if pairs:
                entry["Properties"] = dict(pairs)
            self.ids[key] = len(self.palette)
            self.palette.append(entry)
        return self.ids[key]

    def set(self, x, y, z, state):
        self.blocks[y, z, x] = self.id(state)

    def fill(self, x0, y0, z0, x1, y1, z1, state):
        self.blocks[y0:y1 + 1, z0:z1 + 1, x0:x1 + 1] = self.id(state)

    def swap(self, x0, y0, z0, x1, y1, z1, pattern, state):
        """Replaces blocks whose name matches, inside a box."""
        hit = {i for i, s in enumerate(self.palette) if re.fullmatch(pattern, s["Name"][10:])}
        new = self.id(state)
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                for x in range(x0, x1 + 1):
                    if int(self.blocks[y, z, x]) in hit:
                        self.blocks[y, z, x] = new

    def awning(self, x0, x1, y, z0, z1, a, b):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                self.set(x, y, z, (a if (x - x0) % 2 == 0 else b) + "_slab[type=" + ("top" if z == z1 else "bottom") + "]")


BARREL_UP = "barrel[facing=up,open=false]"
LAMP = "lantern[hanging=true]"


def grocer(e):
    """The Golden Orchard (x 602-618, z 1050-1062): golden apples, food, fruit crates. Floor stands at 41."""
    e.fill(605, 41, 1053, 615, 43, 1059, "air")
    e.fill(608, 41, 1060, 612, 43, 1060, "air")
    e.fill(609, 41, 1051, 611, 43, 1051, "air")  # an open front instead of the door
    e.fill(605, 40, 1053, 615, 40, 1059, "birch_planks")
    e.fill(609, 40, 1051, 611, 40, 1060, "stripped_birch_wood")
    # The counter, gold in its middle, and the shelves behind it.
    for x in range(606, 615):
        e.set(x, 41, 1056, "gold_block" if x in (609, 610, 611) else BARREL_UP)
    for x in range(608, 613):
        e.set(x, 41, 1060, "hay_block[axis=y]")
        e.set(x, 42, 1060, "barrel[facing=north,open=true]")
        e.set(x, 43, 1060, "barrel[facing=north,open=true]")
    for z in (1053, 1054):
        e.set(605, 41, z, "melon" if z == 1053 else "pumpkin")
        e.set(615, 41, z, "pumpkin" if z == 1053 else "melon")
    for z in (1057, 1058):
        e.set(605, 41, z, "composter[level=7]")
        e.set(615, 41, z, "composter[level=7]")
    for x in (607, 613):
        e.set(x, 44, 1054, LAMP)
        e.set(x, 45, 1054, "oak_planks")
        e.set(x, 44, 1058, LAMP)
        e.set(x, 45, 1058, "oak_planks")
    # Fruit crates on the path outside, under a red and white awning.
    e.fill(602, 41, 1049, 607, 42, 1050, "air")
    e.fill(613, 41, 1049, 618, 42, 1050, "air")
    e.fill(603, 40, 1049, 617, 40, 1050, "stripped_birch_wood")
    for x in (605, 606, 614, 615):
        e.set(x, 41, 1050, BARREL_UP)
    e.set(604, 41, 1050, "melon")
    e.set(616, 41, 1050, "pumpkin")
    e.awning(605, 615, 44, 1049, 1050, "red_sandstone", "smooth_quartz")
    for x in (604, 616):
        e.fill(x, 41, 1049, x, 43, 1049, "oak_fence")
        e.set(x, 44, 1049, "oak_planks")


def armory(e):
    """Rib & Plate, in the little castle (x 648-666, z 1047-1062). Floor stands at 42."""
    e.fill(652, 42, 1053, 664, 44, 1061, "air")
    e.fill(649, 42, 1058, 650, 44, 1061, "air")
    e.fill(649, 42, 1058, 649, 42, 1061, "polished_deepslate")
    e.fill(656, 42, 1049, 658, 44, 1053, "air")  # the gate, open
    e.fill(652, 41, 1053, 664, 41, 1061, "polished_andesite")
    e.fill(656, 41, 1050, 658, 41, 1057, "red_wool")
    e.fill(657, 41, 1050, 657, 41, 1057, "red_concrete")
    for x in range(654, 661):
        e.set(x, 42, 1058, "netherite_block" if x in (656, 657, 658) else "polished_blackstone")
    # Behind the counter: the smithing benches and the metal wall.
    for x, block in zip(range(653, 663), ["iron_block", "smithing_table", "anvil[facing=east]", "iron_block", "smithing_table",
                                         "smithing_table", "iron_block", "anvil[facing=east]", "smithing_table", "iron_block"]):
        e.set(x, 42, 1061, block)
    for x in range(653, 663):
        e.set(x, 43, 1061, "iron_bars[east=true,west=true,north=false,south=false,waterlogged=false]" if x % 3 else "chiseled_deepslate")
    for x in (654, 660):
        e.set(x, 44, 1055, "air")
    for x in (653, 663):
        for z in (1055, 1059):
            e.set(x, 42, z, "polished_deepslate_slab[type=bottom]")
    for x in (654, 661):
        e.set(x, 45, 1056, "soul_lantern[hanging=true]")
    # The gate's posts and red hangings.
    for x in (655, 659):
        e.set(x, 45, 1049, "red_wool")
        e.set(x, 44, 1049, "red_wool")
    e.fill(655, 41, 1048, 659, 41, 1049, "polished_andesite")
    e.fill(656, 41, 1047, 658, 41, 1048, "cobblestone_slab[type=bottom]")


def pearls(e):
    """Pearl & Void, in the glass house (x 672-692, z 1050-1064). Floor stands at 41 (carpets went)."""
    e.swap(672, 41, 1050, 692, 44, 1064, "gray_carpet|furnace|bookshelf|chest|candle|wall_torch|spruce_trapdoor", "air")
    e.fill(680, 41, 1050, 682, 43, 1050, "air")
    for z in range(1051, 1064):
        for x in range(672, 692):
            if e.palette[int(e.blocks[40, z, x])]["Name"].endswith(("polished_diorite", "stone", "planks", "quartz_block", "smooth_quartz")) \
                    and e.palette[int(e.blocks[41, z, x])]["Name"].endswith("air"):
                e.set(x, 40, z, "purpur_block" if (x + z) % 2 else "end_stone_bricks")
    for x in range(678, 685):
        e.set(x, 41, 1057, "crying_obsidian" if x in (680, 681, 682) else "purpur_pillar[axis=y]")
    for x in (675, 684):
        e.fill(x, 41, 1062, x, 43, 1062, "obsidian")
        e.set(x, 41, 1061 if x == 675 else 1062, "obsidian")
    for x in range(676, 684):
        e.set(x, 41, 1063, "amethyst_block" if x % 2 else "purpur_block")
        e.set(x, 42, 1063, "amethyst_cluster[facing=up]" if x % 2 else "end_rod[facing=up]")
    for x, z in ((675, 1055), (685, 1053), (690, 1058), (674, 1059)):
        e.set(x, 41, z, "obsidian")
        e.set(x, 42, z, "end_rod[facing=up]")
    for x in range(686, 692):
        e.set(x, 41, 1060, "chorus_flower[age=5]" if x % 2 else "end_stone")
    # Obsidian portal posts at the door.
    for x in (679, 683):
        e.fill(x, 41, 1049, x, 43, 1049, "obsidian")
        e.set(x, 44, 1049, "end_rod[facing=up]")
    e.fill(679, 45, 1049, 683, 45, 1049, "purpur_slab[type=bottom]")


def alley(e):
    """Under the stilt house (x 724-737, z 1050-1061): the crackhead's corner. Ground stands at 41."""
    e.fill(724, 41, 1050, 731, 43, 1053, "air")
    e.fill(725, 41, 1054, 736, 43, 1060, "air")
    for x, z in ((731, 1054), (736, 1054), (725, 1056), (725, 1060), (736, 1060)):
        e.fill(x, 41, z, x, 46, z, "spruce_log[axis=y]")
    for z in range(1050, 1061):
        for x in range(724, 737):
            k = (x * 7 + z * 13) % 11
            e.set(x, 40, z, "coarse_dirt" if k < 5 else "gravel" if k < 7 else "podzol" if k < 9 else "mud")
    e.set(730, 41, 1058, "campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]")
    e.set(733, 41, 1059, "gray_carpet")
    e.set(734, 41, 1059, "gray_carpet")
    e.set(735, 41, 1059, "white_wool")
    e.set(727, 41, 1060, "barrel[facing=up,open=true]")
    e.set(728, 41, 1060, "barrel[facing=west,open=true]")
    e.set(727, 42, 1060, "barrel[facing=north,open=true]")
    e.set(726, 41, 1059, "cauldron")
    e.set(735, 41, 1056, "composter[level=3]")
    e.set(734, 41, 1061, "brown_mushroom_block")
    e.set(735, 42, 1060, "cobweb")
    e.set(726, 43, 1060, "cobweb")
    e.set(732, 43, 1060, "cobweb")
    e.set(729, 41, 1061, "dead_bush")
    e.set(733, 41, 1055, "flower_pot")
    for x in range(728, 735):
        e.set(x, 42, 1061, "brown_wool" if x % 3 else "gray_wool")
        e.set(x, 43, 1061, "gray_wool" if x % 2 else "brown_wool")


def smith(e):
    """Hammer & Ash, the forge (x 745-763, z 1051-1059). Floor stands at 41."""
    e.fill(753, 41, 1051, 755, 43, 1051, "air")
    e.fill(752, 41, 1052, 756, 43, 1054, "air")
    e.fill(746, 41, 1055, 762, 43, 1058, "air")
    e.fill(752, 40, 1051, 756, 40, 1054, "polished_andesite")
    e.fill(746, 40, 1055, 762, 40, 1058, "smooth_stone")
    for x in range(750, 759):
        e.set(x, 41, 1056, "anvil[facing=west]" if x in (752, 756) else "blackstone" if x != 754 else "smithing_table")
    # The forge at the back: hot furnaces under a brick hood, lava behind glass.
    for x in range(746, 763):
        block = "blast_furnace[facing=north,lit=true]" if x % 4 == 2 else "furnace[facing=north,lit=true]" if x % 4 == 0 else "bricks"
        e.set(x, 41, 1058, block)
        e.set(x, 42, 1058, "bricks" if x % 4 else "magma_block")
        e.set(x, 43, 1058, "brick_slab[type=bottom]")
    for x in (747, 761):
        e.set(x, 41, 1055, "lava_cauldron")
        e.set(x, 41, 1056, "grindstone[face=floor,facing=north]")
    e.set(748, 41, 1057, "coal_block")
    e.set(760, 41, 1057, "coal_block")
    for x in (750, 758):
        e.set(x, 44, 1055, LAMP)
        e.set(x, 45, 1055, "spruce_planks")
    e.fill(751, 41, 1050, 751, 43, 1050, "spruce_fence")
    e.fill(757, 41, 1050, 757, 43, 1050, "spruce_fence")
    e.set(750, 41, 1050, "anvil[facing=north]")
    e.set(758, 41, 1050, "coal_block")
    e.fill(753, 40, 1046, 755, 40, 1050, "polished_andesite")


def potions(e):
    """The Bubbling Cauldron (x 770-787, z 1048-1061). Floor stands at 42."""
    e.fill(778, 42, 1048, 780, 44, 1048, "air")
    e.fill(777, 42, 1049, 781, 44, 1053, "air")
    e.fill(771, 42, 1054, 786, 44, 1060, "air")
    e.fill(771, 41, 1054, 786, 41, 1060, "polished_blackstone_bricks")
    e.fill(777, 41, 1049, 781, 41, 1053, "polished_blackstone_bricks")
    e.fill(778, 41, 1049, 780, 41, 1056, "purple_wool")
    for x in range(774, 784):
        e.set(x, 42, 1057, "crimson_planks" if x % 3 else "polished_blackstone")
    # Glass columns of colour, the brewing wall, cauldrons and nether wart.
    liquids = ["magenta", "red", "light_blue", "purple", "lime", "orange"]
    for i, x in enumerate((772, 774, 776, 782, 784, 786)):
        if x in (772, 786):
            continue
        e.fill(x, 42, 1060, x, 44, 1060, liquids[i] + "_stained_glass")
    for x in (773, 775, 777, 778, 779, 780, 781, 783, 785):
        e.set(x, 42, 1060, "crimson_planks")
        e.set(x, 43, 1060, "brewing_stand[has_bottle_0=true,has_bottle_1=true,has_bottle_2=" + ("true" if x % 2 else "false") + "]")
    for z in (1055, 1057, 1059):
        e.set(771, 42, z, "water_cauldron[level=3]")
        e.set(786, 42, z, "water_cauldron[level=3]")
    for z in (1054, 1056, 1058):
        e.set(771, 42, z, "magenta_stained_glass")
        e.set(771, 43, z, "soul_lantern[hanging=false]")
        e.set(786, 42, z, "light_blue_stained_glass")
        e.set(786, 43, z, "soul_lantern[hanging=false]")
    for x in (775, 783):
        e.set(x, 45, 1056, "soul_lantern[hanging=true]")
        e.set(x, 46, 1056, "crimson_planks")
    e.awning(776, 782, 45, 1046, 1047, "crimson", "purpur")
    for x in (776, 782):
        e.fill(x, 41, 1046, x, 44, 1046, "crimson_fence")
    e.fill(777, 41, 1047, 781, 41, 1047, "stone_bricks")
    e.fill(778, 41, 1046, 780, 41, 1046, "stone_brick_stairs[facing=south,half=bottom,shape=straight]")


def lights(e):
    """Unseen light in the rooms, so the traders' faces read."""
    air = {e.id("air"), e.id("cave_air")}
    for y, spots in ((43, ((607, 1057), (613, 1057), (610, 1054), (754, 1055), (749, 1055), (759, 1055), (681, 1055), (675, 1060), (687, 1058))),
                     (44, ((657, 1059), (657, 1055), (653, 1057), (662, 1057), (657, 1051), (779, 1058), (774, 1058), (784, 1058), (779, 1054), (779, 1050))),
                     (43, ((729, 1055), (733, 1058), (631, 1048), (635, 1048), (697, 1048), (701, 1048), (819, 1048), (823, 1048)))):
        for x, z in spots:
            if int(e.blocks[y, z, x]) in air:
                e.set(x, y, z, "light[level=14,waterlogged=false]")



def stall(e, x, floor, post, beam, a, b, back):
    """An open-fronted shop nine across on the strip between two houses (x to x + 8, z 1043-1050)."""
    e.fill(x - 1, 41, 1042, x + 9, 48, 1050, "air")
    e.fill(x, 40, 1042, x + 8, 40, 1050, floor)
    e.fill(x, 41, 1050, x + 8, 44, 1050, back)
    e.fill(x, 41, 1047, x, 44, 1049, back)
    e.fill(x + 8, 41, 1047, x + 8, 44, 1049, back)
    for px in (x, x + 8):
        e.fill(px, 41, 1043, px, 44, 1043, post)
        e.set(px, 41, 1046, post)
    e.fill(x, 45, 1043, x + 8, 45, 1050, beam)
    e.fill(x + 1, 45, 1044, x + 7, 45, 1049, "smooth_stone_slab[type=top]")
    e.awning(x - 1, x + 9, 45, 1041, 1042, a, b)
    for lx in (x + 2, x + 6):
        e.set(lx, 44, 1045, LAMP)
        e.set(lx, 44, 1048, LAMP)


def totems(e):
    """Second Chances (x 629-637): a little chapel to not dying."""
    stall(e, 629, "smooth_sandstone", "stripped_birch_log[axis=y]", "cut_sandstone", "yellow_wool", "white_wool", "chiseled_sandstone")
    e.fill(631, 41, 1046, 635, 41, 1046, "cut_sandstone_slab[type=top]")
    e.set(630, 41, 1046, "gold_block"); e.set(636, 41, 1046, "gold_block")
    e.fill(632, 41, 1049, 634, 41, 1049, "smooth_quartz")
    e.fill(633, 42, 1050, 633, 43, 1050, "gold_block")
    for x in (630, 636):
        e.set(x, 41, 1049, "smooth_quartz")
        e.set(x, 42, 1049, "candle[candles=3,lit=true]")
        e.set(x, 42, 1046, "candle[candles=2,lit=true]")


def webs(e):
    """The Web (x 695-703): cobwebs by the crate."""
    stall(e, 695, "dark_oak_planks", "stripped_dark_oak_log[axis=y]", "dark_oak_planks", "black_wool", "light_gray_wool", "deepslate_bricks")
    e.fill(697, 41, 1046, 701, 41, 1046, "dark_oak_slab[type=top]")
    e.set(696, 41, 1046, BARREL_UP); e.set(702, 41, 1046, BARREL_UP)
    for x, y, z in ((696, 44, 1049), (702, 44, 1049), (696, 43, 1049), (702, 44, 1044), (697, 44, 1049), (696, 44, 1044), (701, 44, 1049)):
        e.set(x, y, z, "cobweb")
    for x in (697, 699, 701):
        e.set(x, 41, 1049, "barrel[facing=north,open=true]")
        e.set(x, 42, 1049, "cobweb" if x != 699 else "skeleton_skull[rotation=8]")


def boom(e):
    """Boom & Sons (x 817-825): TNT, sold by the crate."""
    stall(e, 817, "polished_blackstone_bricks", "red_nether_brick_wall", "red_nether_bricks", "red_wool", "white_wool", "bricks")
    e.fill(819, 41, 1046, 823, 41, 1046, "polished_blackstone_slab[type=top]")
    e.set(818, 41, 1046, "iron_block"); e.set(824, 41, 1046, "iron_block")
    for x in (818, 819, 823, 824):
        e.set(x, 41, 1049, "red_concrete"); e.set(x, 42, 1049, "red_concrete" if x in (818, 824) else BARREL_UP)
    e.set(818, 41, 1048, BARREL_UP); e.set(824, 41, 1048, "red_concrete")
    e.fill(820, 41, 1049, 822, 41, 1049, "barrel[facing=north,open=false]")


def build(blocks, palette):
    e = Edit(blocks, palette)
    for shop in (grocer, armory, pearls, alley, smith, potions, totems, webs, boom, lights):
        shop(e)
    return e
