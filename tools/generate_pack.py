#!/usr/bin/env python3
"""Build-time generator for Violet Archive loot tables and structure NBT.

The running plugin does not paste these buildings. Static templates in the jar
are placed by the datapack structure set.
"""

from __future__ import annotations

import gzip
import json
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / "src/main/resources/pack/data/violetarchive"
LOOT = PACK / "loot_table/archive"
STRUCTURE = PACK / "structure"
DATA_VERSION = 5023


class Byte(int):
    pass


class Short(int):
    pass


class Float(float):
    pass


class Double(float):
    pass


class Lst:
    def __init__(self, kind: str, values):
        self.kind = kind
        self.values = list(values)


def _write_string(out: bytearray, text: str) -> None:
    raw = text.encode("utf-8")
    if len(raw) > 65535:
        raise ValueError("string too long")
    out += struct.pack(">H", len(raw))
    out += raw


def _write_payload(out: bytearray, value) -> None:
    if isinstance(value, dict):
        for key in value:
            _write_named(out, key, value[key])
        out.append(0)
        return
    if isinstance(value, Byte):
        out.append(int(value) & 0xFF)
        return
    if isinstance(value, Short):
        out += struct.pack(">h", int(value))
        return
    if isinstance(value, Float):
        out += struct.pack(">f", float(value))
        return
    if isinstance(value, Double):
        out += struct.pack(">d", float(value))
        return
    if isinstance(value, bool):
        raise TypeError("use Byte for NBT booleans")
    if isinstance(value, int) and not isinstance(value, bool):
        out += struct.pack(">i", int(value))
        return
    if isinstance(value, str):
        _write_string(out, value)
        return
    if isinstance(value, Lst):
        # An empty list has no element type. Vanilla writes TAG_End.
        if not value.values:
            out.append(0)
            out += struct.pack(">i", 0)
            return
        kind = _TYPE_ID[value.kind]
        out.append(kind)
        out += struct.pack(">i", len(value.values))
        for item in value.values:
            _write_payload(out, _coerce(value.kind, item))
        return
    raise TypeError(f"unsupported nbt value {type(value)}")


_TYPE_ID = {
    "byte": 1,
    "short": 2,
    "int": 3,
    "long": 4,
    "float": 5,
    "double": 6,
    "string": 8,
    "list": 9,
    "compound": 10,
}


def _coerce(kind: str, item):
    if kind == "int":
        return int(item)
    if kind == "double":
        return Double(item)
    if kind == "float":
        return Float(item)
    if kind == "string":
        return str(item)
    if kind == "byte":
        return Byte(item)
    if kind == "compound":
        return item
    raise TypeError(kind)


def _tag_type(value) -> int:
    if isinstance(value, dict):
        return 10
    if isinstance(value, Byte):
        return 1
    if isinstance(value, Short):
        return 2
    if isinstance(value, Float):
        return 5
    if isinstance(value, Double):
        return 6
    if isinstance(value, str):
        return 8
    if isinstance(value, Lst):
        return 9
    if isinstance(value, int) and not isinstance(value, bool):
        return 3
    raise TypeError(type(value))


def _write_named(out: bytearray, name: str, value) -> None:
    out.append(_tag_type(value))
    _write_string(out, name)
    _write_payload(out, value)


def write_nbt(path: Path, root: dict) -> None:
    payload = bytearray()
    _write_named(payload, "", root)
    path.parent.mkdir(parents=True, exist_ok=True)
    with gzip.GzipFile(filename="", mode="wb", fileobj=open(path, "wb"), mtime=0) as handle:
        handle.write(payload)


def read_nbt(path: Path):
    data = gzip.decompress(path.read_bytes())
    offset = 0

    def take(n):
        nonlocal offset
        chunk = data[offset:offset + n]
        if len(chunk) != n:
            raise EOFError(path)
        offset += n
        return chunk

    def read_string():
        length = struct.unpack(">H", take(2))[0]
        return take(length).decode("utf-8")

    def read_value(kind):
        if kind == 0:
            return None
        if kind == 1:
            return struct.unpack(">b", take(1))[0]
        if kind == 2:
            return struct.unpack(">h", take(2))[0]
        if kind == 3:
            return struct.unpack(">i", take(4))[0]
        if kind == 4:
            return struct.unpack(">q", take(8))[0]
        if kind == 5:
            return struct.unpack(">f", take(4))[0]
        if kind == 6:
            return struct.unpack(">d", take(8))[0]
        if kind == 7:
            length = struct.unpack(">i", take(4))[0]
            return take(length)
        if kind == 8:
            return read_string()
        if kind == 9:
            elem = take(1)[0]
            length = struct.unpack(">i", take(4))[0]
            return [read_value(elem) for _ in range(length)]
        if kind == 10:
            compound = {}
            while True:
                tag = take(1)[0]
                if tag == 0:
                    break
                name = read_string()
                compound[name] = read_value(tag)
            return compound
        if kind == 11:
            length = struct.unpack(">i", take(4))[0]
            return list(struct.unpack(">" + "i" * length, take(4 * length)))
        if kind == 12:
            length = struct.unpack(">i", take(4))[0]
            return list(struct.unpack(">" + "q" * length, take(8 * length)))
        raise ValueError(f"bad tag {kind}")

    root_type = take(1)[0]
    if root_type != 10:
        raise ValueError("root is not a compound")
    if read_string() != "":
        raise ValueError("root name is not empty")
    value = read_value(10)
    if offset != len(data):
        raise ValueError("trailing nbt bytes")
    return value


# --- loot tables -----------------------------------------------------------

def item(name, weight=1, modifiers=None, condition=None):
    entry = {"type": "minecraft:item", "name": name}
    if weight != 1:
        entry["weight"] = weight
    if modifiers:
        entry["modifier"] = modifiers[0] if len(modifiers) == 1 else modifiers
    if condition:
        entry["condition"] = condition
    return entry


def uniform(low, high):
    return {"type": "minecraft:uniform", "min": low, "max": high}


def set_count(low, high=None):
    count = low if high is None else uniform(low, high)
    return {"type": "minecraft:set_count", "count": count}


def set_damage(low=0.25, high=0.8):
    return {"type": "minecraft:set_damage", "damage": uniform(low, high)}


def enchant(name, level):
    return {"type": "minecraft:set_enchantments", "enchantments": {f"minecraft:{name}": level}}


def enchant_levels(low, high):
    """Vanilla random enchantment, same syntax as end_city_treasure in 26.3."""
    return {
        "type": "minecraft:enchant_with_levels",
        "levels": uniform(low, high),
        "options": "#minecraft:on_random_loot",
    }


def rolls(value):
    if isinstance(value, int):
        return value
    return uniform(value[0], value[1])


def pool(roll, entries, condition=None):
    body = {"entries": entries, "rolls": rolls(roll)}
    if condition:
        body["condition"] = condition
    return body


def table(pools):
    return {"type": "minecraft:chest", "pools": pools}


def themed(material, enchants, levels, damaged=False):
    entries = []
    for name in enchants:
        allowed = levels
        if name in {"silk_touch", "infinity", "aqua_affinity", "flame", "mending", "binding_curse", "vanishing_curse"}:
            allowed = (1,)
        if name == "punch":
            allowed = tuple(level for level in levels if level <= 2)
        if name == "frost_walker":
            allowed = tuple(level for level in levels if level <= 2)
        for level in allowed:
            modifiers = [enchant(name, level)]
            if damaged:
                modifiers.insert(0, set_damage())
            entries.append(item(material, modifiers=modifiers))
    return entries


def books(enchants, levels):
    return themed("minecraft:book", enchants, levels, damaged=False)


SWORD = ["sharpness", "smite", "bane_of_arthropods", "looting", "sweeping_edge"]
BOW = ["power", "punch", "flame", "infinity"]
ARMOR = ["protection", "blast_protection", "projectile_protection", "fire_protection", "thorns"]
TOOL = ["efficiency", "silk_touch", "fortune", "unbreaking"]
DEPTH = ["respiration", "aqua_affinity", "depth_strider", "frost_walker"]

ARMOR_PIECES = [
    "minecraft:iron_helmet",
    "minecraft:iron_chestplate",
    "minecraft:iron_leggings",
    "minecraft:iron_boots",
    "minecraft:diamond_helmet",
    "minecraft:diamond_chestplate",
    "minecraft:diamond_leggings",
    "minecraft:diamond_boots",
]
TOOLS = [
    "minecraft:iron_pickaxe",
    "minecraft:iron_axe",
    "minecraft:iron_shovel",
    "minecraft:iron_hoe",
]


def write_loot() -> None:
    LOOT.mkdir(parents=True, exist_ok=True)
    tables = {
        "swords": table([
            pool(1, themed("minecraft:diamond_sword", SWORD, (1, 2, 3), damaged=True)),
            pool((2, 5), books(SWORD, (1, 2, 3))),
        ]),
        "bows": table([
            pool(1, themed("minecraft:bow", BOW, (1, 2, 3), damaged=False)),
            pool((2, 5), books(BOW, (1, 2, 3))),
        ]),
        "armor": table([
            pool((2, 3), [entry for piece in ARMOR_PIECES for entry in themed(piece, ARMOR, (1, 2, 3), damaged=True)]),
            pool((1, 3), books(ARMOR, (1, 2, 3))),
        ]),
        "tools": table([
            pool(1, [entry for piece in TOOLS for entry in themed(piece, TOOL, (1, 2, 3), damaged=True)]),
            pool((2, 5), books(TOOL, (1, 2, 3))),
        ]),
        "depths": table([
            pool(1, themed("minecraft:iron_boots", DEPTH, (1, 2), damaged=True)
                 + themed("minecraft:diamond_boots", DEPTH, (1, 2), damaged=True)),
            pool((2, 5), books(DEPTH, (1, 2))),
        ]),
        "mending": table([
            pool((3, 6), [
                item("minecraft:lapis_lazuli", modifiers=[set_count(2, 8)]),
                item("minecraft:experience_bottle", modifiers=[set_count(1, 4)]),
                item("minecraft:book", modifiers=[set_count(1, 3)]),
            ]),
            pool(1, [item("minecraft:book", modifiers=[enchant("mending", 1)])],
                 condition={"type": "minecraft:random_chance", "chance": 0.15}),
        ]),
        "curses": table([
            pool(1, [item("minecraft:golden_helmet", modifiers=[enchant("binding_curse", 1)])]),
            pool(1, [item("minecraft:iron_chestplate", modifiers=[set_damage(), enchant("vanishing_curse", 1)])]),
            pool((1, 4), [
                item("minecraft:book"),
                item("minecraft:string", modifiers=[set_count(2, 6)]),
            ]),
        ]),
        "supplies": table([
            pool((3, 6), [
                item("minecraft:paper", modifiers=[set_count(2, 8)]),
                item("minecraft:book", modifiers=[set_count(1, 3)]),
                item("minecraft:leather", modifiers=[set_count(2, 6)]),
                item("minecraft:string", modifiers=[set_count(2, 6)]),
                item("minecraft:black_dye", modifiers=[set_count(1, 4)]),
                item("minecraft:name_tag"),
            ]),
        ]),
        "vault": table([
            pool(1, [item("minecraft:amethyst_shard", modifiers=[set_count(4, 8)])]),
            pool(1, [item("minecraft:ender_pearl", modifiers=[set_count(2, 4)])]),
            pool(1, [item("minecraft:shulker_shell", modifiers=[set_count(2, 4)])]),
            pool(1, [item("minecraft:diamond", modifiers=[set_count(1, 2)])]),
            pool(1, [item("minecraft:experience_bottle", modifiers=[set_count(3, 6)])]),
            pool(1, [item("minecraft:book", modifiers=[enchant_levels(25, 35)])]),
            pool((1, 2), [item("minecraft:book", modifiers=[set_count(1, 3)])]),
        ]),
        "tower": table([
            pool(1, [item("minecraft:amethyst_shard", modifiers=[set_count(3, 6)])]),
            pool(1, [item("minecraft:ender_pearl", modifiers=[set_count(1, 3)])]),
            pool(1, [item("minecraft:shulker_shell", modifiers=[set_count(1, 2)])]),
            pool(1, [
                item("minecraft:chorus_fruit", weight=3, modifiers=[set_count(2, 6)]),
                item("minecraft:gold_ingot", weight=2, modifiers=[set_count(2, 5)]),
                item("minecraft:crying_obsidian", weight=2, modifiers=[set_count(1, 4)]),
            ]),
            pool(1, [item("minecraft:diamond")],
                 condition={"type": "minecraft:random_chance", "chance": 0.5}),
            pool(1, [item("minecraft:book", modifiers=[enchant_levels(15, 25)])]),
            pool(1, [item("minecraft:book", modifiers=[set_count(1, 4)])]),
        ]),
    }
    for name, body in tables.items():
        text = json.dumps(body, indent=2) + "\n"
        blob = text.lower()
        if "netherite" in blob or "vindicta" in blob or "watchers" in blob:
            raise SystemExit(f"loot {name} contains a forbidden item")
        (LOOT / f"{name}.json").write_text(text, encoding="utf-8")


# --- structures ------------------------------------------------------------

def block(name, props=None, nbt=None):
    return name, props or {}, nbt


def stairs(facing):
    return block("minecraft:purpur_stairs", {
        "facing": facing, "half": "bottom", "shape": "straight", "waterlogged": "false",
    })


def slab():
    return block("minecraft:purpur_slab", {"type": "bottom", "waterlogged": "false"})


def pillar(axis="y"):
    return block("minecraft:purpur_pillar", {"axis": axis})


# Marker the plugin reads to know which chest of a template must be sealed
# (1 = library vault, 2 = tower). Block entities keep Bukkit data under
# "PublicBukkitValues", entities under "BukkitValues".
SEAL_SLOTS = {"vault": 1, "tower": 2}


def chest(facing, loot):
    nbt = {
        "LootTable": f"violetarchive:archive/{loot}",
        "id": "minecraft:chest",
        "components": {},
    }
    if loot in SEAL_SLOTS:
        nbt["PublicBukkitValues"] = {"violetarchive:seal_slot": Byte(SEAL_SLOTS[loot])}
    return block("minecraft:chest", {
        "facing": facing, "type": "single", "waterlogged": "false",
    }, nbt)


def lantern(hanging):
    return block("minecraft:lantern", {
        "hanging": "true" if hanging else "false", "waterlogged": "false",
    })


def candle():
    return block("minecraft:candle", {"candles": "1", "lit": "false", "waterlogged": "false"})


def leaves():
    return block("minecraft:cherry_leaves", {
        "distance": "1", "persistent": "true", "waterlogged": "false",
    })


def log(kind, axis="y"):
    return block(f"minecraft:{kind}", {"axis": axis})


def pane():
    return block("minecraft:purple_stained_glass_pane", {
        "east": "false", "north": "false", "south": "false", "waterlogged": "false", "west": "false",
    })


def written_book(title, pages):
    return {
        "id": "minecraft:written_book",
        "count": 1,
        "components": {
            "minecraft:written_book_content": {
                "title": title,
                "author": "Archive",
                "generation": 0,
                "resolved": Byte(1),
                "pages": Lst("string", pages),
            }
        },
    }


def lectern(facing, title, pages):
    return block("minecraft:lectern", {
        "facing": facing, "has_book": "true", "powered": "false",
    }, {
        "id": "minecraft:lectern",
        "Page": 0,
        "Book": written_book(title, pages),
    })


def shelf(facing, occupied):
    props = {"facing": facing}
    items = []
    for slot in range(6):
        filled = slot in occupied
        props[f"slot_{slot}_occupied"] = "true" if filled else "false"
        if filled:
            items.append({
                "Slot": Byte(slot),
                "id": "minecraft:book",
                "count": 1,
            })
    nbt = {
        "id": "minecraft:chiseled_bookshelf",
        "Items": Lst("compound", items),
        "last_interacted_slot": 0 if items else -1,
    }
    return block("minecraft:chiseled_bookshelf", props, nbt)


def shulker_entity(x, y, z, yaw, slot):
    """Guard shulker. Health is set by the plugin when it arms the guard."""
    return {
        "blockPos": Lst("int", [x, y, z]),
        "pos": Lst("double", [x + 0.5, float(y), z + 0.5]),
        "nbt": {
            "id": "minecraft:shulker",
            "PersistenceRequired": Byte(1),
            "Health": Float(30.0),
            "BukkitValues": {"violetarchive:guard_slot": Byte(slot)},
            "Color": Byte(10),
            "AttachFace": Byte(0),
            "Peek": Byte(0),
            "Air": Short(300),
            "OnGround": Byte(1),
            "FallDistance": Float(0),
            "Fire": Short(0),
            "Invulnerable": Byte(0),
            "PortalCooldown": 0,
            "AbsorptionAmount": Float(0),
            "DeathTime": Short(0),
            "HurtTime": Short(0),
            "FallFlying": Byte(0),
            "CanPickUpLoot": Byte(0),
            "LeftHanded": Byte(0),
            "Pos": Lst("double", [x + 0.5, float(y), z + 0.5]),
            "Motion": Lst("double", [0.0, 0.0, 0.0]),
            "Rotation": Lst("float", [yaw, 0.0]),
        },
    }


class Grid:
    def __init__(self, size_x, size_y, size_z):
        self.size = (size_x, size_y, size_z)
        self.blocks = {}
        self.entities = []

    def inside(self, x, y, z):
        sx, sy, sz = self.size
        return 0 <= x < sx and 0 <= y < sy and 0 <= z < sz

    def put(self, x, y, z, value):
        if not self.inside(x, y, z):
            raise ValueError(f"out of bounds {(x, y, z)} size {self.size}")
        self.blocks[(x, y, z)] = value

    def fill(self, x0, x1, y0, y1, z0, z1, value):
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    self.put(x, y, z, value)

    def air(self, x, y, z):
        self.put(x, y, z, block("minecraft:air"))

    def get(self, x, y, z):
        return self.blocks.get((x, y, z))

    def to_nbt(self):
        palette = []
        index = {}
        blocks = []
        for (x, y, z) in sorted(self.blocks):
            name, props, nbt = self.blocks[(x, y, z)]
            key = (name, tuple(sorted(props.items())))
            if key not in index:
                entry = {"id": name}
                if props:
                    entry["properties"] = dict(sorted(props.items()))
                index[key] = len(palette)
                palette.append(entry)
            body = {
                "pos": Lst("int", [x, y, z]),
                "state": index[key],
            }
            if nbt is not None:
                body["nbt"] = nbt
            blocks.append(body)
        sx, sy, sz = self.size
        return {
            "DataVersion": DATA_VERSION,
            "size": Lst("int", [sx, sy, sz]),
            "palette": Lst("compound", palette),
            "blocks": Lst("compound", blocks),
            "entities": Lst("compound", self.entities),
        }




# Bound template mobs (DESIGN 2.1, "Spawn contract"). The enemy module dresses
# any mob carrying violetarchive:enemy; the template only says what it is.
BOUND_MOBS = {
    "custodian": ("minecraft:zombie", 20.0),
    "scribe": ("minecraft:evoker", 24.0),
}


def bound_entity(enemy, x, y, z, yaw):
    """Undressed Bound template mob: no equipment, persistent, AI on."""
    kind, health = BOUND_MOBS[enemy]
    nbt = {
        "id": kind,
        "PersistenceRequired": Byte(1),
        "NoAI": Byte(0),
        "Health": Float(health),
        "BukkitValues": {"violetarchive:enemy": enemy},
        "Air": Short(300),
        "OnGround": Byte(1),
        "FallDistance": Float(0),
        "Fire": Short(0),
        "Invulnerable": Byte(0),
        "PortalCooldown": 0,
        "AbsorptionAmount": Float(0),
        "DeathTime": Short(0),
        "HurtTime": Short(0),
        "FallFlying": Byte(0),
        "CanPickUpLoot": Byte(0),
        "LeftHanded": Byte(0),
        "Pos": Lst("double", [x + 0.5, float(y), z + 0.5]),
        "Motion": Lst("double", [0.0, 0.0, 0.0]),
        "Rotation": Lst("float", [yaw, 0.0]),
    }
    if kind == "minecraft:zombie":
        nbt["IsBaby"] = Byte(0)
        nbt["CanBreakDoors"] = Byte(0)
    return {
        "blockPos": Lst("int", [x, y, z]),
        "pos": Lst("double", [x + 0.5, float(y), z + 0.5]),
        "nbt": nbt,
    }


# Template yaw: 0 = +z (south), 90 = -x (west), 180 = -z (north), 270 = +x (east).
YAW_SOUTH, YAW_WEST, YAW_NORTH, YAW_EAST = 0.0, 90.0, 180.0, 270.0

# Palette (both buildings share it: one order of archivists built them).
#   walls 60 %   end stone bricks, quarried from the island they stand on;
#                raw end stone where the brick face has worn away
#   frame 30 %   purpur pillars and blocks (pilasters, buttresses, jambs),
#                deepslate tiles for roofs and floors, polished blackstone
#                bricks for plinths and the tower crown (the dark masses)
#   accent 10 %  amethyst (the order's magic and its seals), purple glass,
#                crying obsidian, end rods, lanterns, chains
# No moss, cobblestone or overworld stone bricks: nothing grows or rains in
# the End. Wear here is broken brick faces, the Watcher's scars, seeping
# amethyst and chorus that has rooted in the ruined wing.
END_BRICK = block("minecraft:end_stone_bricks")
END_STONE = block("minecraft:end_stone")
CALCITE = block("minecraft:calcite")
PURPUR = block("minecraft:purpur_block")
GLASS = block("minecraft:purple_stained_glass")
TINTED = block("minecraft:tinted_glass")
BOOKSHELF = block("minecraft:bookshelf")
COBWEB = block("minecraft:cobweb")
CRYING = block("minecraft:crying_obsidian")
OBSIDIAN = block("minecraft:obsidian")
AMETHYST = block("minecraft:amethyst_block")
FROGLIGHT = block("minecraft:pearlescent_froglight", {"axis": "y"})
AIR = block("minecraft:air")
DEEP_TILES = block("minecraft:deepslate_tiles")
CRACKED_TILES = block("minecraft:cracked_deepslate_tiles")
POL_DEEP = block("minecraft:polished_deepslate")
BLACK_BRICK = block("minecraft:polished_blackstone_bricks")

# Liftable whitelist of the Watcher (config.yml watcher.liftable).
LIFTABLE = {
    "minecraft:end_stone", "minecraft:end_stone_bricks", "minecraft:purpur_block",
    "minecraft:purpur_pillar", "minecraft:stone_bricks", "minecraft:cracked_stone_bricks",
    "minecraft:mossy_stone_bricks", "minecraft:cobblestone", "minecraft:calcite",
    "minecraft:amethyst_block",
}


def stairs_of(name, facing, half="bottom", shape="straight"):
    return block(name, {"facing": facing, "half": half, "shape": shape, "waterlogged": "false"})


def slab_of(name, kind="bottom"):
    return block(name, {"type": kind, "waterlogged": "false"})


def slab_top():
    return slab_of("minecraft:purpur_slab", "top")


def end_rod(facing="up"):
    return block("minecraft:end_rod", {"facing": facing})


def bud(name, facing="up"):
    return block(f"minecraft:{name}", {"facing": facing, "waterlogged": "false"})


def lit_candle():
    return block("minecraft:candle", {"candles": "3", "lit": "true", "waterlogged": "false"})


def soul_lantern(hanging):
    return block("minecraft:soul_lantern", {
        "hanging": "true" if hanging else "false", "waterlogged": "false",
    })


def chain():
    # 1.21.9 renamed chain to iron_chain; the templates carry a 26.x DataVersion.
    return block("minecraft:iron_chain", {"axis": "y", "waterlogged": "false"})


def wall_post(name):
    """Wall block; connections are filled in by connect()."""
    return block(name, {"east": "none", "north": "none", "south": "none", "west": "none",
                        "up": "true", "waterlogged": "false"})


def chorus_plant():
    return block("minecraft:chorus_plant", {d: "false" for d in ("down", "east", "north", "south", "up", "west")})


def chorus_flower():
    # age 5: fully grown, never spreads on its own.
    return block("minecraft:chorus_flower", {"age": "5"})


TILE_STAIRS = "minecraft:deepslate_tile_stairs"
BRICK_STAIRS = "minecraft:deepslate_brick_stairs"
BLACK_STAIRS = "minecraft:polished_blackstone_brick_stairs"
END_STAIRS = "minecraft:end_stone_brick_stairs"
PURPUR_STAIRS = "minecraft:purpur_stairs"


def _hash(x, y, z, seed):
    h = (x * 73856093) ^ (y * 19349663) ^ (z * 83492791) ^ (seed * 2654435761)
    h = (h ^ (h >> 13)) * 1274126177
    return ((h ^ (h >> 16)) & 0xFFFF) / 65536.0


def vnoise(x, y, z, scale, seed):
    """Clustered value noise in [0, 1): patches of about `scale` blocks."""
    fx, fy, fz = x / scale, y / scale, z / scale
    x0, y0, z0 = int(fx // 1), int(fy // 1), int(fz // 1)
    tx, ty, tz = fx - x0, fy - y0, fz - z0
    tx, ty, tz = (t * t * (3 - 2 * t) for t in (tx, ty, tz))
    total = 0.0
    for dx in (0, 1):
        for dy in (0, 1):
            for dz in (0, 1):
                w = (tx if dx else 1 - tx) * (ty if dy else 1 - ty) * (tz if dz else 1 - tz)
                total += w * _hash(x0 + dx, y0 + dy, z0 + dz, seed)
    return total


def worn(x, y, z, base_y, wear=0.0, seed=7):
    """End stone brick, worn back to raw end stone in patches: most at the
    foot of a wall (base_y) and where `wear` says the wall took damage."""
    weight = max(0.0, 1.0 - (y - base_y) / 4.0) * 0.5 + wear
    return END_STONE if vnoise(x, y, z, 2.5, seed) < weight * 0.55 else END_BRICK


# --- pitched roofs (heightfield, techniques.md 4.5) --------------------------

_CW = {"north": "east", "east": "south", "south": "west", "west": "north"}
_SIDE_Q = {"north": {(-1, -1), (1, -1)}, "south": {(-1, 1), (1, 1)},
           "west": {(-1, -1), (-1, 1)}, "east": {(1, -1), (1, 1)}}


def _stair_kind(raised):
    n = len(raised)
    if n == 0:
        return "slab"
    if n == 4:
        return "full"
    if n == 2:
        for facing, quads in _SIDE_Q.items():
            if raised == quads:
                return facing, "straight"
        return "full"
    for facing, quads in _SIDE_Q.items():
        cw = _SIDE_Q[_CW[facing]]
        if n == 1 and raised == quads & cw:
            return facing, "outer_right"
        if n == 3 and raised == quads | cw:
            return facing, "inner_right"
    raise AssertionError(raised)


def roof_cell(dist, x, z):
    """(layer, kind) of a 1:1 roof over column (x, z)."""
    h = int(dist(x + 0.5, z + 0.5) // 1)
    raised = {(sx, sz) for sx in (-1, 1) for sz in (-1, 1)
              if dist(x + 0.5 + 0.25 * sx, z + 0.5 + 0.25 * sz) > h + 0.5}
    return h, _stair_kind(raised)


def pitched_roof(grid, cells, dist, y_eave, stairs_pick, ridge, full, under=None):
    """Lays a 1:1 roof; returns {(x, z): roof y}. `under(x, z, y_roof)` may
    fill the column below the roof surface."""
    tops = {}
    for x, z in cells:
        h, kind = roof_cell(dist, x, z)
        y = y_eave + h
        if kind == "slab":
            grid.put(x, y, z, ridge)
        elif kind == "full":
            grid.put(x, y, z, full)
        else:
            facing, shape = kind
            grid.put(x, y, z, stairs_of(stairs_pick(x, y, z), facing, "bottom", shape))
        tops[(x, z)] = y
        if under:
            under(x, z, y)
    return tops


# --- connections ---------------------------------------------------------------

_NOT_FULL = ("_stairs", "_slab", "_pane", "_wall", "lantern", "end_rod", "chain", "candle", "_bud",
             "cluster", "cobweb", "chorus", "lectern", "chest", "anvil", "air", "glass_pane", "bookshelf_")
_DIRS = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}


def _full(entry):
    if entry is None:
        return False
    name = entry[0]
    return not any(part in name for part in _NOT_FULL)


def connect(grid):
    """Writes pane, wall and chorus connections from the neighbours, so the
    template is right even where placement does no shape updates."""
    for (x, y, z), (name, props, nbt) in list(grid.blocks.items()):
        if name.endswith("_pane"):
            new = dict(props)
            for d, (dx, dz) in _DIRS.items():
                n = grid.get(x + dx, y, z + dz)
                new[d] = "true" if n and (n[0].endswith("_pane") or _full(n)) else "false"
            grid.blocks[(x, y, z)] = (name, new, nbt)
        elif name.endswith("_wall"):
            new = dict(props)
            link = {}
            for d, (dx, dz) in _DIRS.items():
                n = grid.get(x + dx, y, z + dz)
                link[d] = bool(n and (n[0].endswith("_wall") or _full(n)))
                new[d] = "low" if link[d] else "none"
            straight = (link["north"] and link["south"] and not link["east"] and not link["west"]) or \
                       (link["east"] and link["west"] and not link["north"] and not link["south"])
            new["up"] = "false" if straight else "true"
            grid.blocks[(x, y, z)] = (name, new, nbt)
        elif name == "minecraft:chorus_plant":
            new = dict(props)
            for d, (dx, dy, dz) in {"north": (0, 0, -1), "south": (0, 0, 1), "west": (-1, 0, 0),
                                    "east": (1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}.items():
                n = grid.get(x + dx, y + dy, z + dz)
                ok = n and n[0] in ("minecraft:chorus_plant", "minecraft:chorus_flower")
                if d == "down" and n and n[0] == "minecraft:end_stone":
                    ok = True
                new[d] = "true" if ok else "false"
            grid.blocks[(x, y, z)] = (name, new, nbt)


def chorus(grid, cells, flowers):
    for pos in cells:
        grid.put(*pos, chorus_plant())
    for pos in flowers:
        grid.put(*pos, chorus_flower())


# Lectern books: in-world hints, not a manual. Short pages (a written book
# page holds about 14 short lines).
BOOK_LEDGER = ("The Ledger", [
    "The library lent its books to the crews of the end ships. Each crew signed the ledger and brought the volume home.",
    "When the ink ran out, the binders went to the violet groves. They came back with shards that still rang when struck.",
    "Two singing shards, a plain book, and something for the road: a golden carrot for the hungry, a pearl for the restless.",
    "Mind the Scribe on the gallery. It calls pages to its side, and they fall when the Scribe is silenced.",
])
BOOK_VAULT = ("The Vault", [
    "After the roof fell we sealed the vault with amethyst. No pick moves it. No blast cracks it. No hopper drinks from it.",
    "A seal yields only to its own key. The key sings near its lock, softly, and higher the closer it is carried.",
    "We gave the key to the watcher. Even if it falls past the edge of the world, it finds its way back to its seal.",
    "The Custodians at the door hold their shields to the front. Go round them, or wait for the axe to bite the floor.",
    "Inside lies the blade that answers a blow. Raise it as the blow lands, not before.",
])
BOOK_WATCHER = ("The Watcher", [
    "The watcher in the yard was told to keep the vault, and it has. It does not fly. It throws the stones of the yard.",
    "A stone that rises and shakes is about to be thrown. Strike it while it hangs in the air and it falls apart.",
    "When the ground starts to hum under you, leave the red ring. After the slam the shell gapes, open and slow.",
    "That is the moment.",
])


# --- library ---------------------------------------------------------------
#
# Story: the order's lending library on an outer island. Its west wing fell
# long ago; the vault behind it was walled up into a sealed keep and the
# Purpur Watcher was set in the yard, where it has thrown the yard's own
# stones at every visitor since.
#
# Template axes: +x = east (entrance side), +z = south. Ground floor blocks at
# y = 2 (y = 0..1 foundation), walking level y = 3.
#
#   x 43..44    gate arch and approach platform, "The Watcher" lectern
#   x 20..42    courtyard arena, 23 x 23 (z 5..27), centre (31, 16)
#   x 19        hall east gable: door z 15..17, rose window, king post
#   x 7..18     reading hall (z 9..23) under a steep slate roof (ridge y 21),
#               lean-to aisles over the alcoves z 5..7 / 25..27, gallery x 7..10 at y 6
#   x 1..6      vault keep (z 13..19), walls to y 23, hip roof to y 27; door (6, 16)
#   x 0..5      ruined west wing around the keep (broken walls, chorus, cobwebs)

LIB_SIZE = (45, 30, 33)
LIB_FLOOR = 2
ARENA_X = (20, 42)
ARENA_Z = (5, 27)
ARENA_CENTRE = (31, 16)
WATCHER_POS = (31, 4, 16)
DAIS = [(x, z) for x in range(30, 33) for z in range(15, 18)]
COVER_PILLARS = [(x0, z0) for x0 in (26, 35) for z0 in (11, 20)]  # each 2x2, y 3..6
PILLAR_TOP = 6
VAULT_CHEST = (2, 3, 16)
LIB_CUSTODIANS = [(8, 3, 15), (8, 3, 17)]
LIB_SCRIBE = (8, 7, 16)
GALLERY_FLOOR = DEEP_TILES
ALCOVE_X = (8, 11, 14, 17)
NORTH_TABLES = ("swords", "bows", "armor", "tools")
SOUTH_TABLES = ("depths", "mending", "curses", "supplies")
LIB_LECTERNS = {
    (12, 3, 12): ("east", BOOK_LEDGER),
    (12, 3, 20): ("east", BOOK_VAULT),
    (44, 3, 12): ("south", BOOK_WATCHER),
}
HALL_X = (6, 19)
HALL_Z = (8, 24)
HALL_TOP = 11            # last wall course; the ceiling is y 12
ROOF_EAVE = 12
KEEP_X = (1, 6)
KEEP_Z = (13, 19)
KEEP_TOP = 23
KEEP_EAVE = 24
SCARS = ((-3, 1), (2, -4), (4, 2), (-1, 4), (-5, -2), (5, -5), (-4, 5), (3, -1), (-2, -3))


def pillar_cells():
    cells = set()
    for x0, z0 in COVER_PILLARS:
        for x in (x0, x0 + 1):
            for z in (z0, z0 + 1):
                for y in range(LIB_FLOOR + 1, PILLAR_TOP + 1):
                    cells.add((x, y, z))
    return cells


def arena_floor(x, z):
    cx, cz = ARENA_CENTRE
    dx, dz = x - cx, z - cz
    cheb = max(abs(dx), abs(dz))
    if x in (22, 28, 34, 40) and z in (7, 13, 19, 25):
        return FROGLIGHT
    # Scars of thrown stones round the dais: torn-out bricks show raw end
    # stone, and amethyst where the Watcher's shards struck.
    if (dx, dz) in SCARS:
        return AMETHYST
    if 2 <= cheb <= 7 and (dx * 5 + dz * 3) % 7 == 0:
        return END_STONE
    if cheb == 11:
        return POL_DEEP
    if cheb == 3:
        return PURPUR
    if cheb > 3 and (dx == 0 or dz == 0):
        return PURPUR
    return END_BRICK


def low_wall_height(d, i):
    """Broken courtyard wall: whole (3) next to a post, torn down to 0..1
    mid-span where the Watcher took its stones; `d` = distance to the post."""
    base = 3 - d // 2
    return max(0, min(3, base - (1 if (i * 7) % 5 == 0 else 0)))


def hall_floor(x, z):
    if z in (14, 18):
        return CALCITE
    if 15 <= z <= 17:
        return POL_DEEP
    # Feet wore the tiles near the door and along the aisle.
    if _hash(x, 2, z, 5) < 0.06 + 0.03 * max(0, x - 12):
        return CRACKED_TILES
    return DEEP_TILES


def roof_stairs(x, y, z):
    return BRICK_STAIRS if vnoise(x, y, z, 3, 21) < 0.3 else TILE_STAIRS


def build_library() -> Grid:
    grid = Grid(*LIB_SIZE)
    f = LIB_FLOOR

    foundation_cells = set()

    def foundation(x0, x1, z0, z1):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                foundation_cells.add((x, z))
                for y in range(0, f):
                    grid.put(x, y, z, END_BRICK)

    foundation(19, 43, 4, 28)       # courtyard
    foundation(44, 44, 11, 21)      # approach
    foundation(6, 19, 5, 27)        # hall and alcoves
    foundation(1, 6, 13, 19)        # vault keep
    # Ruined wing: foundation with a few sunken cells.
    for x in range(0, 6):
        for z in list(range(1, 13)) + list(range(20, 32)):
            grid.put(x, 0, z, END_BRICK)
            if (x * 5 + z * 7) % 13 != 0:
                grid.put(x, 1, z, END_BRICK)
    # Plinth: the exposed foundation edge is dark, heavy blackstone.
    for x, z in foundation_cells:
        if any((x + dx, z + dz) not in foundation_cells for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))):
            grid.put(x, 1, z, BLACK_BRICK)

    # --- courtyard arena -------------------------------------------------
    ax0, ax1 = ARENA_X
    az0, az1 = ARENA_Z
    for x in range(ax0, ax1 + 1):
        for z in range(az0, az1 + 1):
            grid.put(x, f, z, arena_floor(x, z))
            for y in range(f + 1, LIB_SIZE[1]):
                grid.air(x, y, z)
    # Dais: one block up, the seat in the centre.
    for x, z in DAIS:
        grid.put(x, f + 1, z, PURPUR)
    grid.put(31, f + 1, 16, pillar("y"))
    grid.put(30, f + 2, 15, end_rod())
    grid.put(32, f + 2, 17, end_rod())
    grid.put(32, f + 2, 15, bud("amethyst_cluster"))
    grid.put(30, f + 2, 17, bud("medium_amethyst_bud"))
    # Cover pillars: plain liftable blocks, the Watcher can throw them.
    for (x, y, z) in sorted(pillar_cells()):
        grid.put(x, y, z, PURPUR if y in (f + 1, PILLAR_TOP) else END_BRICK)

    # Low broken walls (north z=4, south z=28, east x=43 with the gate):
    # the Watcher has been tearing stones out of them for a long time.
    posts = []
    long_posts = (19, 31, 43)
    for i, x in enumerate(range(19, 44)):
        for z, phase in ((4, 0), (28, 5)):
            grid.put(x, f, z, BLACK_BRICK)
            if x in long_posts:
                posts.append((x, z))
                continue
            h = low_wall_height(min(abs(x - p) for p in long_posts), i + phase)
            for y in range(f + 1, f + 1 + h):
                grid.put(x, y, z, worn(x, y, z, f + 1, 0.35 if y == f + h else 0.0))
            if h and (x + z) % 3 == 0:
                grid.put(x, f + 1 + h, z, slab_of("minecraft:end_stone_brick_slab"))
    for i, z in enumerate(range(5, 28)):
        grid.put(43, f, z, BLACK_BRICK)
        if 14 <= z <= 18:
            for y in range(f + 1, f + 9):
                grid.air(43, y, z)
            continue
        if z in (13, 19):
            continue
        h = low_wall_height(min(abs(z - p) for p in (4, 13, 19, 28)), i + 3)
        for y in range(f + 1, f + 1 + h):
            grid.put(43, y, z, worn(43, y, z, f + 1, 0.35 if y == f + h else 0.0))
        if h and z % 3 == 0:
            grid.put(43, f + 1 + h, z, slab_of("minecraft:end_stone_brick_slab"))
    for x, z in posts:
        for y in range(f + 1, f + 5):
            grid.put(x, y, z, pillar("y"))
        grid.put(x, f + 5, z, lantern(False))
    # Gate: two tall jambs and a pointed arch, a lantern hung in the opening.
    for z in (13, 19):
        for y in range(f + 1, f + 7):
            grid.put(43, y, z, pillar("y"))
        grid.put(43, f + 7, z, POL_DEEP)
    for z, facing in ((14, "north"), (18, "south")):
        grid.put(43, f + 6, z, stairs_of(BLACK_STAIRS, facing, "top"))
        grid.put(43, f + 7, z, BLACK_BRICK)
    for z in (15, 16, 17):
        grid.put(43, f + 7, z, BLACK_BRICK)
    grid.put(43, f + 8, 13, stairs_of(TILE_STAIRS, "south"))
    grid.put(43, f + 8, 14, stairs_of(TILE_STAIRS, "south"))
    grid.put(43, f + 8, 15, stairs_of(TILE_STAIRS, "south"))
    grid.put(43, f + 8, 16, PURPUR)
    grid.put(43, f + 8, 17, stairs_of(TILE_STAIRS, "north"))
    grid.put(43, f + 8, 18, stairs_of(TILE_STAIRS, "north"))
    grid.put(43, f + 8, 19, stairs_of(TILE_STAIRS, "north"))
    grid.put(43, f + 9, 16, end_rod())
    grid.put(43, f + 6, 16, chain())
    grid.put(43, f + 5, 16, lantern(True))

    # Approach platform with the Watcher's book.
    for z in range(11, 22):
        grid.put(44, f, z, PURPUR if z in (11, 21) else END_BRICK)
        for y in range(f + 1, f + 6):
            grid.air(44, y, z)
    grid.put(44, f + 1, 20, lantern(False))
    # Steps up the plinth through the gate: the ground meets the template at
    # y 0 (top at 1), the yard floor is the top of y 2. Two half steps.
    for z in range(14, 19):
        grid.put(44, f - 1, z, stairs_of(BLACK_STAIRS, "west"))
        grid.air(44, f, z)
        grid.put(43, f, z, stairs_of(BLACK_STAIRS, "west"))

    # --- reading hall ----------------------------------------------------
    # Shell: walls x 6 / 19, z 8 / 24, y 3..11, interior air x 7..18 z 9..23.
    hx0, hx1 = HALL_X
    hz0, hz1 = HALL_Z
    for x in range(hx0, hx1 + 1):
        for z in range(hz0, hz1 + 1):
            wall = x in (hx0, hx1) or z in (hz0, hz1)
            if x in (hx0, hx1) and z in (hz0, hz1):
                grid.put(x, f, z, BLACK_BRICK)
                for y in range(f + 1, HALL_TOP + 1):
                    grid.put(x, y, z, pillar("y"))
                continue
            if wall:
                grid.put(x, f, z, BLACK_BRICK)
                for y in range(f + 1, HALL_TOP + 1):
                    grid.put(x, y, z, worn(x, y, z, f + 1, 0.2 if x == hx0 else 0.0))
            else:
                grid.put(x, f, z, hall_floor(x, z))
                for y in range(f + 1, HALL_TOP + 1):
                    grid.air(x, y, z)
            grid.put(x, ROOF_EAVE, z, PURPUR)        # flat ceiling inside

    # Steep slate roof, ridge along x, gable ends east (courtyard) and west.
    keep = {(x, z) for x in range(KEEP_X[0], KEEP_X[1] + 1) for z in range(KEEP_Z[0], KEEP_Z[1] + 1)}
    roof_cells = [(x, z) for x in range(hx0 - 1, hx1 + 1) for z in range(hz0 - 1, hz1 + 2)
                  if (x, z) not in keep]
    gable = lambda px, pz: min(pz - (hz0 - 1), hz1 + 2 - pz)

    def attic(x, z, y_roof):
        # Solid attic (no dark voids): end stone brick, the gable walls
        # x 6 and x 18 show it. The east roof edge (x 19) overhangs it by one.
        if hx0 <= x <= hx1 - 1 and hz0 <= z <= hz1:
            for y in range(ROOF_EAVE + 1, y_roof):
                grid.put(x, y, z, worn(x, y, z, ROOF_EAVE, 0.15 if x == hx0 else 0.0, seed=9))
        elif x == hx1:
            for y in range(ROOF_EAVE + 1, y_roof):
                grid.air(x, y, z)

    tops = pitched_roof(grid, roof_cells, gable, ROOF_EAVE, roof_stairs,
                        slab_of("minecraft:purpur_slab"), PURPUR, attic)
    # Eave trim under the long eaves, king post on the east gable.
    for x in range(hx0, hx1 + 1):
        for z, facing in ((hz0 - 1, "south"), (hz1 + 1, "north")):
            grid.put(x, ROOF_EAVE - 1, z, stairs_of(TILE_STAIRS, facing, "top"))
    for y in range(ROOF_EAVE + 1, tops[(hx1, 16)]):
        grid.put(hx1, y, 16, pillar("y"))
    grid.put(hx1, tops[(hx1, 16)], 16, PURPUR)
    grid.put(hx1, tops[(hx1, 16)] + 1, 16, end_rod())
    # Fleche on the ridge: the hall's lantern for the ships.
    fx = 13
    ridge_y = tops[(fx, 16)]
    for x in (fx - 1, fx, fx + 1):
        grid.put(x, ridge_y, 16, PURPUR)
    for y in range(ridge_y + 1, ridge_y + 4):
        grid.put(fx, y, 16, pillar("y"))
    grid.put(fx, ridge_y + 4, 16, end_rod())
    grid.put(fx - 1, ridge_y + 1, 16, stairs_of(TILE_STAIRS, "east"))
    grid.put(fx + 1, ridge_y + 1, 16, stairs_of(TILE_STAIRS, "west"))

    # East gable (x 19, the courtyard front): purpur pilasters stay in the
    # wall plane, the bays between them are set back to x 18 above the door
    # head; the central bay (door, rose window) stays forward.
    for z in (11, 14, 18, 21):
        for y in range(f + 1, HALL_TOP + 1):
            grid.put(hx1, y, z, pillar("y"))
    for z in (9, 10, 12, 13, 19, 20, 22, 23):
        for y in range(f + 4, HALL_TOP + 1):
            grid.air(hx1, y, z)
            grid.put(hx1 - 1, y, z, worn(hx1 - 1, y, z, f + 1))
        grid.put(hx1, f + 4, z, stairs_of(END_STAIRS, "west"))      # sill / water table
    for z in (9, 10, 22, 23):           # tall windows in the outer bays
        for y in range(f + 5, f + 9):
            grid.put(hx1 - 1, y, z, pane())
    # Door to the courtyard (x=19, z 15..17) under a pointed head.
    for z in range(15, 18):
        for y in range(f + 1, f + 4):
            grid.air(hx1, y, z)
    grid.air(hx1, f + 4, 16)
    grid.put(hx1, f + 4, 15, stairs_of(PURPUR_STAIRS, "north", "top"))
    grid.put(hx1, f + 4, 17, stairs_of(PURPUR_STAIRS, "south", "top"))
    grid.put(hx1, f + 5, 16, AMETHYST)   # keystone
    # Rose window over the door.
    for y, z in ((f + 7, 16), (f + 8, 15), (f + 8, 16), (f + 8, 17), (f + 9, 16)):
        grid.put(hx1, y, z, GLASS)
    for y, z, facing, half in ((f + 7, 15, "north", "top"), (f + 7, 17, "south", "top"),
                               (f + 9, 15, "north", "bottom"), (f + 9, 17, "south", "bottom")):
        grid.put(hx1, y, z, stairs_of(PURPUR_STAIRS, facing, half))

    # Clerestory on the long walls: paired windows between purpur brackets
    # that carry the eave; the lean-to aisle roofs cover the wall below.
    for z, out in ((hz0, hz0 - 1), (hz1, hz1 + 1)):
        for x in (7, 10, 13, 16, 19):
            for y in (9, 10, 11):
                grid.put(x, y, out, pillar("y"))
        for x0 in (8, 11, 14, 17):
            for x in (x0, x0 + 1):
                for y in (9, 10):
                    grid.put(x, y, z, pane())

    # Bookshelf bands on the long walls (behind the lean-to roofs).
    for x in range(11, 19):
        for z in (hz0, hz1):
            for y in range(6, 9):
                grid.put(x, y, z, BOOKSHELF)
    for z in range(9, 24):
        for y in range(7, 11):
            grid.put(hx0, y, z, BOOKSHELF)

    # Alcoves: 4 north (z 6..7), 4 south (z 25..26), one themed chest each.
    alcove_books = ({0, 1, 3}, {2, 4}, {0, 5}, {1, 2, 3, 4})
    for side, tables in (("north", NORTH_TABLES), ("south", SOUTH_TABLES)):
        back, inner, opening = (5, (6, 7), 8) if side == "north" else (27, (25, 26), 24)
        facing = "south" if side == "north" else "north"
        for x in range(7, 20):
            grid.put(x, 5, back, END_BRICK)
            for z in inner:
                grid.put(x, 5, z, END_BRICK)
            for y in range(f, 5):
                grid.put(x, y, back, worn(x, y, back, f + 1) if y > f else BLACK_BRICK)
        for x in (7, 10, 13, 16, 19):
            for z in inner:
                grid.put(x, f, z, BLACK_BRICK if x == 19 else END_BRICK)
                for y in range(f + 1, 5):
                    grid.put(x, y, z, pillar("y") if x == 19 else END_BRICK)
        for i, (ax, loot) in enumerate(zip(ALCOVE_X, tables)):
            for x in (ax, ax + 1):
                for z in inner:
                    grid.put(x, f, z, CRYING if loot == "curses" else POL_DEEP)
                    grid.air(x, f + 1, z)
                    grid.air(x, f + 2, z)
                grid.air(x, f + 1, opening)
                grid.air(x, f + 2, opening)
            chest_z = inner[0] if side == "north" else inner[1]
            front_z = inner[1] if side == "north" else inner[0]
            grid.put(ax, f + 1, chest_z, chest(facing, loot))
            grid.air(ax, f + 2, chest_z)
            grid.put(ax + 1, f + 1, chest_z, shelf(facing, alcove_books[i]))
            if loot == "curses":
                grid.put(ax + 1, f + 2, front_z, COBWEB)
                grid.put(ax + 1, f + 2, chest_z, COBWEB)
            else:
                grid.put(ax + 1, f + 2, front_z, lantern(True))
        # Chiseled bookshelves on the piers facing into the hall.
        for x in (10, 13, 16):
            for y, books in ((f + 1, {0, 2, 4}), (f + 2, {1, 3})):
                grid.put(x, y, opening, shelf(facing, books))
        # Lean-to roof over the alcoves, rising to the clerestory sill.
        step = -1 if side == "north" else 1
        for x in range(7, 20):
            for k in range(4):              # k 0 = eave (outside the back wall)
                z = back + step * (1 - k)
                y = 5 + k
                if k == 0 and x == 19:
                    continue
                grid.put(x, y, z, stairs_of(roof_stairs(x, y, z), facing))
                for below in range(6, y):
                    grid.put(x, below, z, END_BRICK)
            if x < 19:
                grid.put(x, 4, back + step, stairs_of(TILE_STAIRS, facing, "top"))

    # Free-standing shelf rows and the two hall lecterns.
    for z in (11, 21):
        for x in range(14, 17):
            for y in range(f + 1, f + 4):
                grid.put(x, y, z, BOOKSHELF)
        grid.put(17, f + 1, z, shelf("east", {0, 1, 2}))
        grid.put(17, f + 2, z, shelf("east", {3, 5}))
        grid.put(17, f + 3, z, lit_candle())
    for (x, y, z), (facing, (title, pages)) in LIB_LECTERNS.items():
        grid.put(x, y, z, lectern(facing, title, pages))

    # Gallery at the back (x 7..10, floor y 6) with a stair in the SW corner.
    for x in range(7, 11):
        for z in range(9, 24):
            grid.put(x, 6, z, GALLERY_FLOOR if x < 10 else slab_top())
    for z in range(9, 24):
        grid.put(10, 7, z, slab())
    for z, y in ((23, 3), (22, 4), (21, 5), (20, 6)):
        grid.put(7, y, z, stairs("north"))
        for below in range(f + 1, y):
            grid.put(7, below, z, END_BRICK)
    for z in (21, 22, 23):
        grid.air(7, 6, z)
    grid.put(7, 7, 9, end_rod())
    grid.put(7, 7, 13, end_rod())
    # Under the gallery stair: a shelf with one book left (close-up secret).
    grid.put(9, f + 1, 23, shelf("north", {4}))

    # Hall lights: froglights set into the aisle, end rods on the shelf rows,
    # lanterns on chains under the ceiling and under the gallery.
    for pos in ((13, f, 16), (16, f, 14), (16, f, 18)):
        grid.put(*pos, FROGLIGHT)
    grid.put(15, f + 4, 11, end_rod())
    grid.put(15, f + 4, 21, end_rod())
    for x, z in ((12, 12), (12, 20), (16, 16), (16, 9), (16, 23), (8, 12), (8, 20), (13, 16)):
        grid.put(x, 11, z, chain())
        grid.put(x, 10, z, lantern(True))
    for pos in ((9, 5, 10), (9, 5, 22), (9, 5, 13), (9, 5, 19)):
        grid.put(*pos, lantern(True))

    # --- vault keep ------------------------------------------------------
    # The vault was walled up into a keep when the west wing fell: solid
    # above the vault room, amethyst seeping from its cornice.
    kx0, kx1 = KEEP_X
    kz0, kz1 = KEEP_Z
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            edge = x in (kx0, kx1) or z in (kz0, kz1)
            grid.put(x, f, z, (OBSIDIAN if (x + z) % 2 else PURPUR) if not edge else BLACK_BRICK)
            for y in range(f + 1, KEEP_TOP + 1):
                if x == kx1 and y <= HALL_TOP:
                    if not (y >= 7 and y <= 10 and 9 <= z <= 23):
                        grid.put(x, y, z, worn(x, y, z, f + 1, 0.2))
                    continue
                if edge or y >= 7:
                    grid.put(x, y, z, worn(x, y, z, f + 1, 0.25 if x == kx0 else 0.1, seed=3))
                else:
                    grid.air(x, y, z)
            grid.put(x, 6, z, POL_DEEP if not edge else grid.get(x, 6, z))
    for y in range(f + 1, f + 3):
        grid.air(kx1, y, 16)
    for z in (15, 17):
        for y in range(f + 1, f + 4):
            grid.put(kx1, y, z, pillar("y"))
    grid.put(kx1, f + 3, 16, CRYING)
    grid.put(*VAULT_CHEST, chest("east", "vault"))
    grid.air(VAULT_CHEST[0], VAULT_CHEST[1] + 1, VAULT_CHEST[2])
    grid.put(4, 5, 16, soul_lantern(True))
    grid.put(2, f + 1, 14, bud("amethyst_cluster"))
    grid.put(2, f + 1, 18, bud("large_amethyst_bud"))
    grid.put(5, f + 1, 14, AMETHYST)
    grid.put(5, f + 2, 14, bud("small_amethyst_bud"))
    # Clasping buttresses on the west corners, stepped back near the top.
    for zc, zo in ((kz0, kz0 - 1), (kz1, kz1 + 1)):
        for cell in ((0, zc), (0, zo), (1, zo)):
            grid.put(cell[0], f, cell[1], BLACK_BRICK)
            for y in range(f + 1, 15):
                grid.put(cell[0], y, cell[1], worn(cell[0], y, cell[1], f + 1, 0.3, seed=4))
        grid.put(0, 15, zo, stairs_of(END_STAIRS, "east"))
        grid.put(1, 15, zo, stairs_of(END_STAIRS, "south" if zo < zc else "north"))
        grid.put(0, 15, zc, stairs_of(END_STAIRS, "east"))
    # The seal mark on the west face, and dark slits above it.
    for y, z in ((10, 16), (12, 16), (11, 15), (11, 17)):
        grid.put(kx0, y, z, AMETHYST)
    grid.put(kx0, 11, 16, CRYING)
    for y in range(15, 19):
        grid.put(kx0, y, 16, TINTED)
        for x in (3, 4):
            grid.put(x, y, kz0, TINTED)
            grid.put(x, y, kz1, TINTED)
    grid.put(0, 14, 16, stairs_of(END_STAIRS, "east"))
    for x in (3, 4):
        grid.put(x, 14, kz0 - 1, stairs_of(END_STAIRS, "south"))
        grid.put(x, 14, kz1 + 1, stairs_of(END_STAIRS, "north"))
    # Cornice of corbels, amethyst at the corners, hip roof and finial.
    for z in range(kz0, kz1 + 1):
        grid.put(kx0 - 1, KEEP_TOP, z, stairs_of(BLACK_STAIRS, "east", "top"))
        grid.put(kx1 + 1, KEEP_TOP, z, stairs_of(BLACK_STAIRS, "west", "top"))
    for x in range(kx0, kx1 + 1):
        grid.put(x, KEEP_TOP, kz0 - 1, stairs_of(BLACK_STAIRS, "south", "top"))
        grid.put(x, KEEP_TOP, kz1 + 1, stairs_of(BLACK_STAIRS, "north", "top"))
    for x in (kx0 - 1, kx1 + 1):
        for z in (kz0 - 1, kz1 + 1):
            grid.put(x, KEEP_TOP, z, AMETHYST)
    hip = lambda px, pz: min(px - (kx0 - 1), kx1 + 2 - px, pz - (kz0 - 1), kz1 + 2 - pz)
    keep_roof = [(x, z) for x in range(kx0 - 1, kx1 + 2) for z in range(kz0 - 1, kz1 + 2)]

    def keep_fill(x, z, y_roof):
        if kx0 <= x <= kx1 and kz0 <= z <= kz1:
            for y in range(KEEP_EAVE, y_roof):
                grid.put(x, y, z, END_BRICK)

    ktops = pitched_roof(grid, keep_roof, hip, KEEP_EAVE, roof_stairs,
                         slab_of("minecraft:deepslate_tile_slab"), DEEP_TILES, keep_fill)
    peak = max(ktops.values())
    for (x, z), y in ktops.items():
        if y == peak and z == 16:
            grid.put(x, y, z, PURPUR)
            grid.put(x, y + 1, z, end_rod())
    for x in (kx0 - 1, kx1 + 1):
        for z in (kz0 - 1, kz1 + 1):
            grid.put(x, KEEP_TOP - 1, z, bud("amethyst_cluster", "down"))

    # --- ruined west wing --------------------------------------------------
    def ruin(x, y, z):
        v = _hash(x, y, z, 17)
        if v < 0.3:
            return END_STONE
        if v < 0.38:
            return PURPUR
        return END_BRICK

    for x in range(0, 6):
        for z in list(range(1, 13)) + list(range(20, 32)):
            if (x * 5 + z * 7) % 13 == 0:
                continue
            if (x, z) in ((0, kz0 - 1), (1, kz0 - 1), (0, kz1 + 1), (1, kz1 + 1)):
                continue
            grid.put(x, f, z, ruin(x, 0, z))
            for y in range(f + 1, 9):
                grid.air(x, y, z)
    # Broken outer walls: tallest by the keep, falling away from it.
    for z in list(range(1, 12)) + list(range(21, 32)):
        h = max(0, min(6, 7 - abs(z - 16) // 2) - (z * 7) % 3)
        for y in range(f + 1, f + 1 + h):
            grid.put(0, y, z, worn(0, y, z, f + 1, 0.4 if y == f + h else 0.15, seed=6))
        if h and z % 2:
            grid.put(0, f + 1 + h, z, stairs_of(END_STAIRS, "east"))
    for x in range(0, 6):
        for z, phase in ((1, 1), (31, 4)):
            h = (x * 2 + phase) % 4
            for y in range(f + 1, f + 1 + h):
                grid.put(x, y, z, worn(x, y, z, f + 1, 0.4 if y == f + h else 0.15, seed=6))
            if h:
                grid.put(x, f + 1 + h, z, slab_of("minecraft:end_stone_brick_slab"))
    # The hall's west wall gave way into the north ruin.
    for z in (10, 11):
        for y in range(f + 1, f + 3):
            grid.air(hx0, y, z)
        grid.put(hx0, f + 3, z, END_STONE)
    grid.put(5, f + 1, 10, slab_of("minecraft:end_stone_brick_slab"))
    grid.put(4, f + 1, 11, stairs_of(END_STAIRS, "west"))
    # Cobwebs, a curse corner, the fallen pillar, the binder's anvil.
    for pos in ((1, 3, 2), (2, 4, 2), (1, 4, 3), (4, 3, 11), (5, 5, 12), (1, 3, 21), (4, 4, 30),
                (5, 3, 22), (1, 5, 28), (7, 10, 9), (17, 10, 23), (7, 10, 23)):
        grid.put(*pos, COBWEB)
    grid.put(2, f, 3, CRYING)
    grid.put(3, f, 3, CRYING)
    grid.put(2, f + 1, 6, pillar("x"))
    grid.put(3, f + 1, 6, pillar("x"))
    grid.put(4, f + 1, 6, pillar("x"))
    grid.put(1, f + 1, 8, pillar("y"))
    grid.put(1, f + 2, 8, pillar("y"))
    grid.put(1, f + 3, 8, stairs_of(PURPUR_STAIRS, "east", "top"))
    grid.put(4, f + 1, 3, block("minecraft:anvil", {"facing": "north"}))
    grid.put(3, f + 1, 9, BOOKSHELF)
    grid.put(4, f + 1, 9, BOOKSHELF)
    grid.put(3, f + 2, 9, candle())
    grid.put(2, f + 1, 10, lantern(False))
    grid.put(4, f, 24, AMETHYST)
    grid.put(4, f + 1, 24, bud("amethyst_cluster"))
    grid.put(3, f + 1, 23, bud("small_amethyst_bud"))
    grid.put(2, f + 1, 29, lantern(False))
    # Chorus has rooted where the floor broke open to the island's end stone.
    for pos in ((2, f, 26), (3, f, 26), (1, f, 5), (2, f, 5)):
        grid.put(*pos, END_STONE)
    chorus(grid, [(2, 3, 26), (2, 4, 26), (2, 5, 26), (3, 5, 26), (3, 6, 26), (3, 7, 26),
                  (2, 4, 27), (2, 5, 27), (1, 5, 26), (1, 6, 26)],
           [(3, 8, 26), (2, 6, 27), (1, 7, 26), (2, 6, 26)])
    chorus(grid, [(1, 3, 5), (1, 4, 5), (2, 4, 5)], [(1, 5, 5), (2, 5, 5)])

    connect(grid)

    # --- entities --------------------------------------------------------
    grid.entities.append(shulker_entity(*WATCHER_POS, YAW_EAST, 1))
    for pos in LIB_CUSTODIANS:
        grid.entities.append(bound_entity("custodian", *pos, YAW_EAST))
    grid.entities.append(bound_entity("scribe", *LIB_SCRIBE, YAW_EAST))
    return grid


# --- tower -----------------------------------------------------------------
#
# Story: a reading tower and lookout of the same order, its library floor
# halfway up and the archive chest on the roof under a canopy, watched by the
# Sentry. The crown is corbelled out over the shaft so the guards on the roof
# could see the foot of the walls; the seal on the roof chest weeps.
#
# 13 x 31 x 13. Plinth y 0..1, walls x/z 1 and 11 (y 2..19), interior 2..10,
# core 5..7 (solid), walkway ring 4..8 around it, outer band (2..3 / 9..10)
# carries the spiral stair. Floor planes at y 2, 8, 14 and the roof at 20.
# Ring 0 (x or z = 0 / 12) carries the exterior: battered base, clasping
# corner buttresses, string courses, window sills/lintels, the corbelled
# crown with its parapet and four pinnacles.

TOWER_SIZE = (13, 31, 13)
TOWER_SPIRE = (3, 30, 9)       # end rod on the needle over the chest canopy
TOWER_PLANES = (2, 8, 14, 20)
SENTRY_POS = (6, 21, 6)
TOWER_CHEST = (3, 21, 9)
TOWER_FLOOR_CHEST = (2, 9, 2)
TOWER_FLOOR_TABLE = "mending"
TOWER_MOBS = (
    ("custodian", (3, 3, 3), YAW_SOUTH),   # floor 1, alone
    ("custodian", (7, 15, 9), YAW_WEST),   # floor 3, in front of the Scribe
    ("scribe", (9, 15, 9), YAW_WEST),      # floor 3
)
MERLONS = ((9, 7), (10, 7), (6, 9), (7, 9), (2, 5), (2, 6), (4, 3), (5, 3))
TOWER_WINDOWS = ((4, 5), (10, 11), (16, 17))      # y pairs per floor


def tower_flights():
    """Stair steps and landings: {(x, y, z): ('stair', facing) | ('landing', None)}."""
    cells = {}

    def side(xs, zs, y, facing):
        for x in xs:
            for z in zs:
                cells[(x, y, z)] = ("stair", facing)

    def landing(xs, zs, y):
        for x in xs:
            for z in zs:
                cells[(x, y, z)] = ("landing", None)

    for base in (2, 14):  # flights 1 and 3: north band eastwards, then east band south
        for i, x in enumerate(range(4, 9)):
            side((x,), (2, 3), base + 1 + i, "east")
        landing((9, 10), (2, 3), base + 5)
        side((9, 10), (4,), base + 6, "south")
    # Flight 2: south band westwards, then west band north.
    for i, x in enumerate(range(8, 3, -1)):
        side((x,), (9, 10), 9 + i, "west")
    landing((2, 3), (9, 10), 13)
    side((2, 3), (8,), 14, "north")
    return cells


def tower_holes():
    holes = set()
    # Over every step whose next step is higher, so a climbing player's head
    # (which trails into the step being left) never meets the ceiling.
    for plane in (8, 20):
        for x in range(6, 11):
            for z in (2, 3):
                holes.add((x, plane, z))
    for x in range(2, 7):
        for z in (9, 10):
            holes.add((x, 14, z))
    return holes


def tower_floor(x, z):
    if (x + z) % 4 == 0:
        return CALCITE
    return POL_DEEP if (x * 3 + z) % 5 == 0 else DEEP_TILES


def tower_wall(x, y, z):
    # The north face takes the wear (raw end stone low down and on the
    # corners); the west face under the roof chest weeps crying obsidian.
    if x == 1 and z == 9 and y in (19, 18, 16, 13):
        return CRYING
    wear = 0.35 if z == 1 else 0.0
    if x in (1, 11) and z in (2, 10) or z in (1, 11) and x in (2, 10):
        wear += 0.2
    return worn(x, y, z, 2, wear, seed=13)


def _ring0(x, z):
    return x in (0, 12) or z in (0, 12)


def _buttress(x, z):
    return (x in (0, 1, 11, 12) and z in (0, 1, 11, 12)) and _ring0(x, z)


def _inward(x, z):
    """Facing toward the tower from a ring-0 face cell."""
    if z == 0:
        return "south"
    if z == 12:
        return "north"
    return "east" if x == 0 else "west"


def build_tower() -> Grid:
    grid = Grid(*TOWER_SIZE)
    for y in (0, 1):
        grid.fill(0, 12, y, y, 0, 12, END_BRICK)
    for x in range(0, 13):
        for z in range(0, 13):
            if _ring0(x, z):
                grid.put(x, 1, z, BLACK_BRICK)
    holes = tower_holes()
    for y in range(2, 20):
        for x in range(1, 12):
            for z in range(1, 12):
                edge = x in (1, 11) or z in (1, 11)
                if edge:
                    if x in (1, 11) and z in (1, 11):
                        grid.put(x, y, z, pillar("y"))
                    elif y == 2:
                        grid.put(x, y, z, BLACK_BRICK)
                    else:
                        grid.put(x, y, z, tower_wall(x, y, z))
                elif 5 <= x <= 7 and 5 <= z <= 7:
                    grid.put(x, y, z, pillar("y") if (x, z) != (6, 6) else PURPUR)
                elif y in TOWER_PLANES:
                    if (x, y, z) in holes:
                        grid.air(x, y, z)
                    else:
                        grid.put(x, y, z, tower_floor(x, z) if y == 2 else DEEP_TILES)
                else:
                    grid.air(x, y, z)
    # Roof deck over walls and interior.
    for x in range(1, 12):
        for z in range(1, 12):
            if 5 <= x <= 7 and 5 <= z <= 7:
                grid.put(x, 20, z, PURPUR)
            elif (x, 20, z) in holes:
                grid.air(x, 20, z)
            else:
                grid.put(x, 20, z, END_BRICK)
    # Light in the planes: froglights at the walkway corners light the floor
    # above and the ceiling below.
    for plane in TOWER_PLANES:
        for x, z in ((4, 4), (8, 4), (4, 8), (8, 8), (6, 9), (3, 6), (9, 6), (6, 3)):
            if (x, plane, z) not in holes:
                grid.put(x, plane, z, FROGLIGHT)

    flights = tower_flights()
    for (x, y, z), (kind, facing) in sorted(flights.items()):
        grid.put(x, y, z, stairs(facing) if kind == "stair" else PURPUR)
        if kind == "stair":
            plane_below = max(p for p in TOWER_PLANES if p < y)
            for below in range(plane_below + 1, y):
                grid.put(x, below, z, END_BRICK)

    # --- exterior, ring 0 ---------------------------------------------------
    for x in range(0, 13):
        for z in range(0, 13):
            if not _ring0(x, z):
                continue
            if _buttress(x, z):
                # Clasping corner buttresses, purpur: the full L up to the
                # second string course, then only the corner to the crown.
                corner = x in (0, 12) and z in (0, 12)
                for y in range(2, 19 if corner else 14):
                    grid.put(x, y, z, pillar("y"))
                if not corner:
                    grid.put(x, 14, z, stairs_of(PURPUR_STAIRS, _inward(x, z)))
                continue
            # Battered foot of polished blackstone.
            grid.put(x, 2, z, stairs_of(BLACK_STAIRS, _inward(x, z)))
            # String courses at the floor lines.
            for y in (8, 14):
                grid.put(x, y, z, slab_of("minecraft:deepslate_tile_slab", "top"))
            # Crown: corbels, then a rim level with the roof deck.
            grid.put(x, 19, z, stairs_of(BLACK_STAIRS, _inward(x, z), "top"))
    for x in range(0, 13):
        for z in range(0, 13):
            if _ring0(x, z):
                grid.put(x, 19, z, grid.get(x, 19, z) if not _buttress(x, z) else BLACK_BRICK)
                grid.put(x, 20, z, BLACK_BRICK)
                corner = x in (0, 12) and z in (0, 12)
                if corner:
                    grid.put(x, 21, z, pillar("y"))
                    grid.put(x, 22, z, pillar("y"))
                    grid.put(x, 23, z, lantern(False))
                else:
                    grid.put(x, 21, z, wall_post("minecraft:end_stone_brick_wall"))
            elif x in (1, 11) or z in (1, 11):
                grid.air(x, 21, z)
    # Windows: two tall, purple glass, a stair sill and a corbel lintel.
    for lo, hi in TOWER_WINDOWS:
        faces = [((6, 1), (6, 0)), ((1, 6), (0, 6)), ((11, 6), (12, 6))]
        if lo > 5:
            faces.append(((6, 11), (6, 12)))
        for (wx, wz), (ox, oz) in faces:
            for y in (lo, hi):
                grid.put(wx, y, wz, GLASS)
            grid.put(ox, lo - 1, oz, stairs_of(END_STAIRS, _inward(ox, oz)))
            grid.put(ox, hi + 1, oz, stairs_of(TILE_STAIRS, _inward(ox, oz), "top"))
    # Door (south, x=6) with an outside step, a porch of purpur jambs,
    # lanterns hung from a slate lintel and a small gable over it.
    for y in range(3, 6):
        grid.air(6, y, 11)
    # Two half steps from the ground (template y 0) to the floor (top of y 2):
    # a purpur step set into the foundation course, then a blackstone
    # threshold; a single step at y 2 would be a 1.5 block climb.
    grid.put(6, 2, 11, stairs_of(BLACK_STAIRS, "north"))
    grid.put(6, 1, 12, stairs("north"))
    for x in (5, 7):
        for y in range(2, 5):
            grid.put(x, y, 12, pillar("y"))
        grid.put(x, 5, 12, lantern(True))
    grid.air(6, 2, 12)
    grid.air(6, 3, 12)
    grid.air(6, 4, 12)
    grid.air(6, 5, 12)
    for x in (5, 6, 7):
        grid.put(x, 6, 12, stairs_of(TILE_STAIRS, "north", "top"))
    grid.put(5, 7, 12, stairs_of(TILE_STAIRS, "east"))
    grid.put(7, 7, 12, stairs_of(TILE_STAIRS, "west"))
    grid.put(6, 7, 12, DEEP_TILES)
    # Amethyst crusting the north-east foot of the tower.
    for x, z in ((9, 0), (10, 0), (12, 9)):
        grid.put(x, 2, z, AMETHYST)
    grid.put(9, 3, 0, bud("medium_amethyst_bud"))
    grid.put(10, 3, 0, bud("small_amethyst_bud"))
    grid.put(12, 3, 9, bud("amethyst_cluster"))

    # Wall lights for the stairs and the rooms (end rods on the outer walls, head height + 1).
    for plane in (2, 8, 14):
        y = plane + 3
        for pos, facing in (((2, y, 6), "east"), ((10, y, 6), "west"), ((6, y, 10), "north"),
                            ((2, y, 10), "east"), ((10, y, 10), "west"), ((10, y, 2), "south"),
                            ((2, y, 2), "south")):
            if pos not in flights and grid.get(*pos) == AIR:
                grid.put(*pos, end_rod(facing))

    # Floor 2: the library floor. Chiseled shelves on the core, bookcases
    # against the west and east walls, one themed chest.
    for y, books in ((9, {0, 1, 2, 4}), (10, {1, 3, 5})):
        grid.put(6, y, 5, shelf("north", books))
        grid.put(7, y, 6, shelf("east", books))
        grid.put(6, y, 7, shelf("south", books))
        grid.put(5, y, 6, shelf("west", books))
    for y in (9, 10, 11):
        for z in (5, 7):
            grid.put(2, y, z, BOOKSHELF)
        for z in (5, 7, 8):
            grid.put(10, y, z, BOOKSHELF)
    grid.put(*TOWER_FLOOR_CHEST, chest("south", TOWER_FLOOR_TABLE))
    grid.air(TOWER_FLOOR_CHEST[0], TOWER_FLOOR_CHEST[1] + 1, TOWER_FLOOR_CHEST[2])
    grid.put(3, 9, 2, BOOKSHELF)
    grid.put(3, 10, 2, lit_candle())
    grid.put(2, 9, 3, BOOKSHELF)
    grid.put(2, 9, 4, block("minecraft:lectern", {"facing": "east", "has_book": "false", "powered": "false"}))

    # Roof: merlons, the canopy over the chest and its spire.
    for x in range(2, 11):
        for z in range(2, 11):
            if (x, 21, z) not in flights:
                grid.air(x, 21, z)
    for x, z in MERLONS:
        grid.put(x, 21, z, END_BRICK)
    cx, cy, cz = TOWER_CHEST
    for px in (cx - 1, cx + 1):
        for pz in (cz - 1, cz + 1):
            for y in range(21, 24):
                grid.put(px, y, pz, pillar("y"))
    for x in range(cx - 1, cx + 2):
        for z in range(cz - 1, cz + 2):
            for y in range(21, 24):
                if grid.get(x, y, z) is None or grid.get(x, y, z) == AIR:
                    grid.air(x, y, z)
    canopy = [(x, z) for x in range(cx - 1, cx + 2) for z in range(cz - 1, cz + 2) if (x, z) != (cx, cz)]
    pitched_roof(grid, canopy, lambda px, pz: min(px - (cx - 1), cx + 2 - px, pz - (cz - 1), cz + 2 - pz),
                 24, lambda x, y, z: TILE_STAIRS, slab_of("minecraft:deepslate_tile_slab"), DEEP_TILES)
    grid.put(cx, 23, cz, lantern(True))
    grid.put(cx, 24, cz, PURPUR)
    for y in range(25, TOWER_SPIRE[1] - 1):
        grid.put(cx, y, cz, pillar("y"))
    grid.put(cx, TOWER_SPIRE[1] - 1, cz, AMETHYST)
    grid.put(*TOWER_SPIRE, end_rod())
    grid.put(*TOWER_CHEST, chest("east", "tower"))
    grid.air(cx, 22, cz)

    # Open sky over the roof (clears terrain, lets the roof light spread).
    for x in range(0, 13):
        for z in range(0, 13):
            for y in range(21, TOWER_SIZE[1]):
                if grid.get(x, y, z) is None:
                    grid.air(x, y, z)

    connect(grid)
    grid.entities.append(shulker_entity(*SENTRY_POS, YAW_SOUTH, 2))
    for enemy, pos, yaw in TOWER_MOBS:
        grid.entities.append(bound_entity(enemy, *pos, yaw))
    return grid


# --- checks ----------------------------------------------------------------

LIGHT = {
    "minecraft:lantern": 15,
    "minecraft:end_rod": 14,
    "minecraft:pearlescent_froglight": 15,
    "minecraft:amethyst_cluster": 5,
    "minecraft:large_amethyst_bud": 4,
    "minecraft:soul_lantern": 10,
    "minecraft:crying_obsidian": 10,
}
# Blocks light passes through in this conservative model; everything else
# (and every cell outside the template) is opaque.
CLEAR = {
    "minecraft:air", "minecraft:lantern", "minecraft:end_rod", "minecraft:cobweb", "minecraft:candle",
    "minecraft:amethyst_cluster", "minecraft:large_amethyst_bud", "minecraft:medium_amethyst_bud",
    "minecraft:small_amethyst_bud", "minecraft:soul_lantern", "minecraft:iron_chain",
}


def block_light(blocks, size):
    """Block light per cell from the template's own emitters (End: no sky light)."""
    level = {}
    queue = []
    for pos, (state, _) in blocks.items():
        value = LIGHT.get(state["id"], 0)
        if state["id"] == "minecraft:candle" and state.get("properties", {}).get("lit") == "true":
            value = 3 * int(state["properties"]["candles"])
        if value:
            level[pos] = value
            queue.append(pos)
    queue.sort(key=lambda p: -level[p])
    head = 0
    while head < len(queue):
        pos = queue[head]
        head += 1
        nxt = level[pos] - 1
        if nxt <= 0:
            continue
        x, y, z = pos
        for d in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            n = (x + d[0], y + d[1], z + d[2])
            entry = blocks.get(n)
            if entry is None or entry[0]["id"] not in CLEAR:
                continue
            if level.get(n, 0) < nxt:
                level[n] = nxt
                queue.append(n)
    return level


# Blocks that make no sense on an End island (overworld masonry, moss,
# nether growth, ocean blocks). The order built from end stone, purpur,
# deepslate, blackstone and amethyst.
OUT_OF_PLACE = {
    "minecraft:stone_bricks", "minecraft:cracked_stone_bricks", "minecraft:mossy_stone_bricks",
    "minecraft:cobblestone", "minecraft:mossy_cobblestone", "minecraft:moss_block", "minecraft:moss_carpet",
    "minecraft:cherry_log", "minecraft:stripped_cherry_log", "minecraft:cherry_leaves",
    "minecraft:warped_wart_block", "minecraft:nether_wart_block", "minecraft:prismarine",
    "minecraft:prismarine_bricks", "minecraft:dark_prismarine", "minecraft:sculk", "minecraft:vine",
}


def palette_ids(root):
    return [entry["id"] for entry in root["palette"]]


def block_index(root):
    found = {}
    for body in root["blocks"]:
        pos = tuple(body["pos"])
        state = root["palette"][body["state"]]
        found[pos] = (state, body.get("nbt"))
    return found


def bid(blocks, pos):
    entry = blocks.get(pos)
    return None if entry is None else entry[0]["id"]


def check_chests(blocks, label):
    tables = {}
    for pos, (state, nbt) in blocks.items():
        if state["id"] != "minecraft:chest":
            continue
        if bid(blocks, (pos[0], pos[1] + 1, pos[2])) != "minecraft:air":
            raise SystemExit(f"{label} chest {pos} is covered")
        if state["properties"]["type"] != "single":
            raise SystemExit(f"{label} chest {pos} is not single")
        tables.setdefault(nbt["LootTable"].split("/")[-1], []).append(pos)
    return tables


def check_entities(root, label):
    guards, bound = [], {}
    for entity in root["entities"]:
        nbt = entity["nbt"]
        values = nbt.get("BukkitValues", {})
        if nbt["PersistenceRequired"] != 1:
            raise SystemExit(f"{label} entity not persistent")
        if nbt["id"] == "minecraft:shulker":
            guards.append((tuple(entity["blockPos"]), values["violetarchive:guard_slot"]))
            continue
        enemy = values.get("violetarchive:enemy")
        if enemy not in BOUND_MOBS or BOUND_MOBS[enemy][0] != nbt["id"]:
            raise SystemExit(f"{label} entity {nbt['id']} {values}")
        if nbt.get("NoAI") != 0 or "ArmorItems" in nbt or "HandItems" in nbt or "equipment" in nbt:
            raise SystemExit(f"{label} {enemy} must be undressed with AI on")
        bound.setdefault(enemy, []).append(tuple(entity["blockPos"]))
    return guards, bound


def check_lecterns(blocks, label, count):
    found = {}
    for pos, (state, nbt) in blocks.items():
        if state["id"] != "minecraft:lectern" or state["properties"]["has_book"] != "true":
            continue
        content = nbt["Book"]["components"]["minecraft:written_book_content"]
        pages = content["pages"]
        if not 2 <= len(pages) <= 5 or any(len(page) > 200 for page in pages):
            raise SystemExit(f"{label} lectern {pos} pages")
        found[content["title"]] = pos
    if len(found) != count:
        raise SystemExit(f"{label} lecterns {found}")
    return found


def walk_reach(blocks, start):
    """Cells a player reaches on foot: steps up only onto stairs, with the
    head clear in the column being left; drops of up to three blocks."""
    seen = {start}
    queue = [start]
    head = 0
    while head < len(queue):
        x, y, z = queue[head]
        head += 1
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            for dy in (1, 0, -1, -2, -3):
                nxt = (x + dx, y + dy, z + dz)
                if dy == 1:
                    ground = bid(blocks, (nxt[0], y, nxt[2])) or ""
                    if not ground.endswith("_stairs") or bid(blocks, (x, y + 2, z)) != "minecraft:air":
                        continue
                if nxt not in seen and standable(blocks, nxt):
                    seen.add(nxt)
                    queue.append(nxt)
    return seen


def standable(blocks, pos):
    """Air at pos and pos+1 over a non-air block."""
    x, y, z = pos
    return (bid(blocks, (x, y, z)) == "minecraft:air" and bid(blocks, (x, y + 1, z)) == "minecraft:air"
            and bid(blocks, (x, y - 1, z)) not in (None, "minecraft:air"))


def assert_library(path: Path) -> None:
    root = read_nbt(path)
    if root["DataVersion"] != DATA_VERSION:
        raise SystemExit("library data version")
    if root["size"] != list(LIB_SIZE) or max(LIB_SIZE[0], LIB_SIZE[2]) > 48:
        raise SystemExit(f"library size {root['size']}")
    ids = set(palette_ids(root))
    if any("netherrack" in name or "netherite" in name for name in ids) or ids & OUT_OF_PLACE:
        raise SystemExit(f"library uses a forbidden block {ids & OUT_OF_PLACE}")
    for required in (
        "minecraft:end_stone_bricks", "minecraft:purpur_block", "minecraft:purpur_stairs", "minecraft:cobweb",
        "minecraft:chorus_plant", "minecraft:chorus_flower", "minecraft:end_stone",
        "minecraft:bookshelf", "minecraft:chiseled_bookshelf", "minecraft:anvil",
        "minecraft:purple_stained_glass", "minecraft:purple_stained_glass_pane",
        "minecraft:lantern", "minecraft:end_rod", "minecraft:candle", "minecraft:crying_obsidian",
        "minecraft:amethyst_block", "minecraft:deepslate_tile_stairs", "minecraft:chest",
    ):
        if required not in ids:
            raise SystemExit(f"library missing {required}")
    blocks = block_index(root)
    tables = check_chests(blocks, "library")
    expected = set(NORTH_TABLES + SOUTH_TABLES + ("vault",))
    if set(tables) != expected or any(len(v) != 1 for v in tables.values()):
        raise SystemExit(f"library chests {tables}")
    if tables["vault"] != [VAULT_CHEST]:
        raise SystemExit("vault chest moved")
    marked = [pos for pos, (state, nbt) in blocks.items() if nbt and "PublicBukkitValues" in nbt]
    if marked != [VAULT_CHEST] or blocks[VAULT_CHEST][1]["PublicBukkitValues"]["violetarchive:seal_slot"] != 1:
        raise SystemExit(f"seal markers {marked}")
    if set(check_lecterns(blocks, "library", 3)) != {"The Ledger", "The Vault", "The Watcher"}:
        raise SystemExit("library lectern titles")

    guards, bound = check_entities(root, "library")
    if guards != [(WATCHER_POS, 1)]:
        raise SystemExit(f"library guards {guards}")
    if sorted(bound.get("custodian", [])) != sorted(LIB_CUSTODIANS) or bound.get("scribe") != [LIB_SCRIBE]:
        raise SystemExit(f"library bound {bound}")
    for pos in LIB_CUSTODIANS:
        if not standable(blocks, pos):
            raise SystemExit(f"custodian {pos} has no room")
    if not standable(blocks, LIB_SCRIBE) or bid(blocks, (LIB_SCRIBE[0], 6, LIB_SCRIBE[2])) != GALLERY_FLOOR[0]:
        raise SystemExit("scribe is not on the gallery")

    # Arena: one floor level, nothing in the way but the dais and the pillars.
    wx, wy, wz = WATCHER_POS
    if bid(blocks, (wx, wy - 1, wz)) != "minecraft:purpur_pillar" or wy - 1 != LIB_FLOOR + 1:
        raise SystemExit("watcher dais")
    pillars = pillar_cells()
    dais = {(x, LIB_FLOOR + 1, z) for x, z in DAIS} | {(x, LIB_FLOOR + 2, z) for x, z in DAIS}
    light = block_light(blocks, LIB_SIZE)
    dark = []
    for x in range(ARENA_X[0], ARENA_X[1] + 1):
        for z in range(ARENA_Z[0], ARENA_Z[1] + 1):
            if bid(blocks, (x, LIB_FLOOR, z)) in (None, "minecraft:air"):
                raise SystemExit(f"arena floor hole {(x, z)}")
            for y in range(LIB_FLOOR + 1, LIB_SIZE[1]):
                pos = (x, y, z)
                if pos in pillars or pos in dais:
                    continue
                if bid(blocks, pos) != "minecraft:air":
                    raise SystemExit(f"arena obstruction {pos} {bid(blocks, pos)}")
            top = (x, LIB_FLOOR + 1, z)
            if top not in pillars and (x, z) not in DAIS and light.get(top, 0) < 8:
                dark.append((top, light.get(top, 0)))
    if dark:
        raise SystemExit(f"dark arena floor {dark[:8]}")
    if (ARENA_X[1] - ARENA_X[0] + 1, ARENA_Z[1] - ARENA_Z[0] + 1) != (23, 23):
        raise SystemExit("arena size")
    for pos in pillars:
        if bid(blocks, pos) not in LIFTABLE:
            raise SystemExit(f"pillar {pos} not liftable")
    if len(pillars) != 4 * 2 * 2 * 4:
        raise SystemExit("pillar count")
    # The Watcher can reach the inner top block of every pillar (lift radius 6, Liftables).
    for x0, z0 in COVER_PILLARS:
        reach = [(x, PILLAR_TOP, z) for x in (x0, x0 + 1) for z in (z0, z0 + 1)
                 if 4 <= (x - wx) ** 2 + (PILLAR_TOP - wy) ** 2 + (z - wz) ** 2 <= 36]
        if not reach:
            raise SystemExit(f"pillar {x0},{z0} out of lift reach")
    scars = sum(1 for x in range(26, 37) for z in range(11, 22)
                if bid(blocks, (x, LIB_FLOOR, z)) in ("minecraft:end_stone", "minecraft:amethyst_block"))
    if scars < 8:
        raise SystemExit("too few scars near the dais")
    # Path: gate -> arena -> hall door -> vault door are open at walking height.
    for pos in ((43, 3, 16), (44, 3, 16), (19, 3, 16), (19, 4, 16), (6, 3, 16), (6, 4, 16)):
        if bid(blocks, pos) != "minecraft:air":
            raise SystemExit(f"path blocked at {pos}")
    # Gate steps: from the ground (top of y 0) up to the yard floor in half steps.
    for z in range(14, 19):
        if bid(blocks, (44, 1, z)) != BLACK_STAIRS or bid(blocks, (43, 2, z)) != BLACK_STAIRS \
                or bid(blocks, (44, 2, z)) != "minecraft:air":
            raise SystemExit(f"gate steps at z {z}")
    # Gallery stair: every step has two blocks of headroom.
    for z, y in ((23, 3), (22, 4), (21, 5), (20, 6)):
        if bid(blocks, (7, y, z)) != "minecraft:purpur_stairs":
            raise SystemExit("gallery stair")
        for up in (1, 2):
            if bid(blocks, (7, y + up, z)) != "minecraft:air":
                raise SystemExit(f"gallery stair headroom {(7, y + up, z)}")
    if (9, 7, 16) not in walk_reach(blocks, (12, 3, 16)):
        raise SystemExit("gallery not reachable on foot")
    hall_dark = [(x, z) for x in range(7, 19) for z in range(9, 24)
                 if standable(blocks, (x, 3, z)) and light.get((x, 3, z), 0) < 8]
    if hall_dark:
        raise SystemExit(f"dark hall floor {hall_dark[:8]}")
    print("library", len(blocks), "blocks", len(ids), "palette")


def assert_tower(path: Path) -> None:
    root = read_nbt(path)
    if root["DataVersion"] != DATA_VERSION:
        raise SystemExit("tower data version")
    if root["size"] != list(TOWER_SIZE):
        raise SystemExit(f"tower size {root['size']}")
    ids = set(palette_ids(root))
    if any("netherrack" in name for name in ids) or ids & OUT_OF_PLACE:
        raise SystemExit(f"tower uses a forbidden block {ids & OUT_OF_PLACE}")
    blocks = block_index(root)
    tables = check_chests(blocks, "tower")
    # Door steps: ground (top of y 0) -> foundation step -> threshold -> floor.
    if bid(blocks, (6, 1, 12)) != "minecraft:purpur_stairs" or bid(blocks, (6, 2, 11)) != BLACK_STAIRS \
            or any(bid(blocks, (6, y, 12)) != "minecraft:air" for y in (2, 3, 4)):
        raise SystemExit("tower door steps")
    if tables != {"tower": [TOWER_CHEST], TOWER_FLOOR_TABLE: [TOWER_FLOOR_CHEST]}:
        raise SystemExit(f"tower chests {tables}")
    marked = [pos for pos, (state, nbt) in blocks.items() if nbt and "PublicBukkitValues" in nbt]
    if marked != [TOWER_CHEST] or blocks[TOWER_CHEST][1]["PublicBukkitValues"]["violetarchive:seal_slot"] != 2:
        raise SystemExit("tower chest marker")
    guards, bound = check_entities(root, "tower")
    if guards != [(SENTRY_POS, 2)]:
        raise SystemExit(f"tower sentry {guards}")
    want = {}
    for enemy, pos, _ in TOWER_MOBS:
        want.setdefault(enemy, []).append(pos)
    if {k: sorted(v) for k, v in bound.items()} != {k: sorted(v) for k, v in want.items()}:
        raise SystemExit(f"tower bound {bound}")
    for _, pos, _ in TOWER_MOBS:
        if not standable(blocks, pos):
            raise SystemExit(f"tower mob {pos} has no room")
    if not standable(blocks, (SENTRY_POS[0], SENTRY_POS[1], SENTRY_POS[2])):
        raise SystemExit("sentry has no room")
    if bid(blocks, (6, 0, 6)) != "minecraft:end_stone_bricks" or bid(blocks, (0, 0, 0)) != "minecraft:end_stone_bricks":
        raise SystemExit("tower plinth")
    cx, cy, cz = TOWER_CHEST
    if bid(blocks, (cx, 24, cz)) != "minecraft:purpur_block" or bid(blocks, TOWER_SPIRE) != "minecraft:end_rod":
        raise SystemExit("tower canopy / spire")
    merlons = [pos for pos in ((x, 21, z) for x, z in MERLONS) if bid(blocks, pos) == "minecraft:end_stone_bricks"]
    if len(merlons) != len(MERLONS) or any(bid(blocks, (x, 22, z)) != "minecraft:air" for x, _, z in merlons):
        raise SystemExit("tower merlons must be waist high")
    # Every stair step and landing has two blocks of headroom, and climbs by at most one.
    flights = tower_flights()
    for (x, y, z), (kind, facing) in flights.items():
        want_id = "minecraft:purpur_stairs" if kind == "stair" else "minecraft:purpur_block"
        if bid(blocks, (x, y, z)) != want_id:
            raise SystemExit(f"tower flight {(x, y, z)}")
        if kind == "stair" and blocks[(x, y, z)][0]["properties"]["facing"] != facing:
            raise SystemExit(f"tower stair facing {(x, y, z)}")
        for up in (1, 2):
            if bid(blocks, (x, y + up, z)) != "minecraft:air":
                raise SystemExit(f"tower headroom {(x, y + up, z)} {bid(blocks, (x, y + up, z))}")
    reached = walk_reach(blocks, (3, 3, 6))
    for plane in TOWER_PLANES[1:]:
        if not any(pos[1] == plane + 1 for pos in reached):
            raise SystemExit(f"tower floor {plane} not reachable on foot")
    for _, pos, _ in TOWER_MOBS:
        if pos not in reached:
            raise SystemExit(f"tower mob {pos} not reachable")
    if (TOWER_CHEST[0] + 1, TOWER_CHEST[1], TOWER_CHEST[2]) not in reached:
        raise SystemExit("tower chest not reachable")
    light = block_light(blocks, TOWER_SIZE)
    dark = []
    for plane in TOWER_PLANES:
        for x in range(2, 11):
            for z in range(2, 11):
                pos = (x, plane + 1, z)
                if standable(blocks, pos) and light.get(pos, 0) < 8:
                    dark.append((pos, light.get(pos, 0)))
    if dark:
        raise SystemExit(f"dark tower floor {dark[:8]}")
    print("tower", len(blocks), "blocks")


# --- maps for docs/parts/buildings.md ----------------------------------------

MAP_START = "<!-- maps:start (generated by tools/generate_pack.py) -->"
MAP_END = "<!-- maps:end -->"
MAP_LEGEND = (
    "`#` wall/solid  `.` floor  `+` froglight in the floor  `O` liftable cover pillar  "
    "`D` dais  `W` Purpur Watcher  `Y` Archive Sentry  `K` Custodian  `S` Scribe  "
    "`c` loot chest  `V` sealed chest  `L` lectern  `B` bookshelf  `/` stair  "
    "`*` light  `%` cobweb  `t` chorus  `-` slab  `_` hole/drop  blank = untouched terrain"
)


def map_symbol(grid, x, y, z, marks):
    if (x, z) in marks:
        return marks[(x, z)]
    walk = grid.get(x, y + 1, z)
    ground = grid.get(x, y, z)
    name = walk[0] if walk else None
    if name == "minecraft:chest":
        return "V" if walk[2].get("PublicBukkitValues") else "c"
    if name == "minecraft:lectern":
        return "L"
    if name in ("minecraft:bookshelf", "minecraft:chiseled_bookshelf"):
        return "B"
    if name and name.endswith("_stairs"):
        return "/"
    if name in ("minecraft:lantern", "minecraft:end_rod", "minecraft:candle"):
        return "*"
    if name == "minecraft:cobweb":
        return "%"
    if name and "chorus" in name:
        return "t"
    if name and name.endswith("_slab"):
        return "-"
    if name and name != "minecraft:air":
        if grid.name == "library" and ARENA_X[0] <= x <= ARENA_X[1] and ARENA_Z[0] <= z <= ARENA_Z[1]:
            return "D" if (x, z) in DAIS else "O"
        return "#"
    gname = ground[0] if ground else None
    if gname and gname.endswith("_stairs"):
        return "/"
    if walk is None and ground is None:
        return " "
    if gname in (None, "minecraft:air"):
        return "_"
    if gname == "minecraft:pearlescent_froglight":
        return "+"
    return "."


def render_map(grid, y, title, xs=None, zs=None):
    marks = {}
    for entity in grid.entities:
        ex, ey, ez = entity["blockPos"].values
        if ey not in (y + 1, y + 2):
            continue
        nbt = entity["nbt"]
        if nbt["id"] == "minecraft:shulker":
            marks[(ex, ez)] = "W" if nbt["BukkitValues"]["violetarchive:guard_slot"] == 1 else "Y"
        else:
            marks[(ex, ez)] = "K" if nbt["BukkitValues"]["violetarchive:enemy"] == "custodian" else "S"
    sx, _, sz = grid.size
    xs = xs or range(sx)
    zs = zs or range(sz)
    header = "    " + "".join(str(x // 10) if x % 10 == 0 else " " for x in xs)
    header2 = "    " + "".join(str(x % 10) for x in xs)
    lines = [f"{title} (floor blocks at y={y}, walking level y={y + 1}; x to the right, z down)", "",
             "```", header, header2]
    for z in zs:
        row = "".join(map_symbol(grid, x, y, z, marks) for x in xs)
        lines.append(f"{z:>3} {row.rstrip()}")
    lines.append("```")
    return "\n".join(lines)


def write_maps(library: Grid, tower: Grid) -> None:
    doc = ROOT / "docs/parts/buildings.md"
    if not doc.exists():
        return
    text = doc.read_text(encoding="utf-8")
    if MAP_START not in text or MAP_END not in text:
        raise SystemExit("buildings.md has no map markers")
    library.name = "library"
    tower.name = "tower"
    parts = [MAP_LEGEND, ""]
    parts.append(render_map(library, 2, "### Library, ground floor"))
    parts.append("")
    parts.append(render_map(library, 6, "### Library hall, gallery level", range(0, 20)))
    inside = range(1, TOWER_SIZE[0] - 1)    # floors: walls and rooms; the roof map shows the crown too
    for plane, title in ((2, "floor 1"), (8, "floor 2"), (14, "floor 3"), (20, "roof")):
        parts.append("")
        area = (None, None) if plane == 20 else (inside, inside)
        parts.append(render_map(tower, plane, f"### Tower, {title}", *area))
    body = "\n".join(parts)
    head, rest = text.split(MAP_START, 1)
    _, tail = rest.split(MAP_END, 1)
    doc.write_text(head + MAP_START + "\n\n" + body + "\n\n" + MAP_END + tail, encoding="utf-8")


def main() -> None:
    write_loot()
    library = STRUCTURE / "library.nbt"
    tower = STRUCTURE / "tower.nbt"
    library_grid = build_library()
    tower_grid = build_tower()
    write_nbt(library, library_grid.to_nbt())
    write_nbt(tower, tower_grid.to_nbt())
    assert_library(library)
    assert_tower(tower)
    write_maps(library_grid, tower_grid)
    print("wrote", library)
    print("wrote", tower)


if __name__ == "__main__":
    main()
