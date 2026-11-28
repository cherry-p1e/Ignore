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

STONE = block("minecraft:stone_bricks")
CRACKED = block("minecraft:cracked_stone_bricks")
MOSSY = block("minecraft:mossy_stone_bricks")
END_BRICK = block("minecraft:end_stone_bricks")
CALCITE = block("minecraft:calcite")
PURPUR = block("minecraft:purpur_block")
GLASS = block("minecraft:purple_stained_glass")
BOOKSHELF = block("minecraft:bookshelf")
COBWEB = block("minecraft:cobweb")
CRYING = block("minecraft:crying_obsidian")
AMETHYST = block("minecraft:amethyst_block")
FROGLIGHT = block("minecraft:pearlescent_froglight", {"axis": "y"})
AIR = block("minecraft:air")
COBBLE = block("minecraft:cobblestone")

# Liftable whitelist of the Watcher (config.yml watcher.liftable).
LIFTABLE = {
    "minecraft:end_stone", "minecraft:end_stone_bricks", "minecraft:purpur_block",
    "minecraft:purpur_pillar", "minecraft:stone_bricks", "minecraft:cracked_stone_bricks",
    "minecraft:mossy_stone_bricks", "minecraft:cobblestone", "minecraft:calcite",
    "minecraft:amethyst_block",
}


def stairs_of(name, facing, half="bottom"):
    return block(name, {"facing": facing, "half": half, "shape": "straight", "waterlogged": "false"})


def end_rod(facing="up"):
    return block("minecraft:end_rod", {"facing": facing})


def bud(name, facing="up"):
    return block(f"minecraft:{name}", {"facing": facing, "waterlogged": "false"})


def lit_candle():
    return block("minecraft:candle", {"candles": "3", "lit": "true", "waterlogged": "false"})


def floor_mix(x, z):
    if (x * 3 + z) % 7 == 0:
        return CALCITE
    if (x + z) % 5 == 0:
        return MOSSY
    if (x * 2 + z) % 4 == 0:
        return CRACKED
    return STONE


def ruin_mix(x, y, z):
    value = (x * 7 + y * 5 + z * 3) % 6
    return (CRACKED, MOSSY, STONE, CRACKED, COBBLE, MOSSY)[value]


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
# Template axes: +x = east (entrance side), +z = south. Ground floor blocks at
# y = 2 (y = 0..1 foundation), walking level y = 3.
#
#   x 44        approach platform, gate, "The Watcher" lectern
#   x 20..42    courtyard arena, 23 x 23 (z 5..27), centre (31, 16)
#   x 19        hall east wall, door z 15..17
#   x 7..18     reading hall (z 9..23), alcoves z 6..7 / 25..26, gallery x 7..10 at y 6
#   x 2..5      vault (z 14..18), door in the hall's west wall at (6, 16)
#   x 0..5      ruined west wing around the vault (cobwebs, cherry tree)

LIB_SIZE = (45, 16, 33)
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
ALCOVE_X = (8, 11, 14, 17)
NORTH_TABLES = ("swords", "bows", "armor", "tools")
SOUTH_TABLES = ("depths", "mending", "curses", "supplies")
LIB_LECTERNS = {
    (12, 3, 12): ("east", BOOK_LEDGER),
    (12, 3, 20): ("east", BOOK_VAULT),
    (44, 3, 12): ("south", BOOK_WATCHER),
}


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
    # Scars of thrown stones around the dais.
    if (dx, dz) in ((-3, 1), (2, -4), (4, 2), (-1, 4), (-5, -2), (5, -5), (-4, 5)):
        return AMETHYST
    if 2 <= cheb <= 7 and (dx * 5 + dz * 3) % 7 == 0:
        return CRACKED
    if cheb == 11 or cheb == 3:
        return PURPUR
    if cheb > 3 and (dx == 0 or dz == 0):
        return PURPUR
    return END_BRICK


def low_wall_height(i):
    return (0, 2, 1, 3, 2, 1, 2, 3, 1, 0, 2, 2, 3, 1)[i % 14]


def build_library() -> Grid:
    grid = Grid(*LIB_SIZE)
    f = LIB_FLOOR

    def foundation(x0, x1, z0, z1):
        for y in range(0, f):
            grid.fill(x0, x1, y, y, z0, z1, END_BRICK)

    foundation(19, 43, 4, 28)       # courtyard
    foundation(44, 44, 11, 21)      # approach
    foundation(6, 19, 5, 27)        # hall and alcoves
    foundation(1, 6, 13, 19)        # vault
    # Ruined wing: foundation with a few sunken cells.
    for x in range(0, 6):
        for z in list(range(1, 13)) + list(range(20, 32)):
            grid.put(x, 0, z, END_BRICK)
            if (x * 5 + z * 7) % 13 != 0:
                grid.put(x, 1, z, END_BRICK)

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

    # Low broken walls (north z=4, south z=28, east x=43 with the gate).
    lamps = []
    for i, x in enumerate(range(19, 44)):
        for z, phase in ((4, 0), (28, 5)):
            h = 3 if x in (19, 43) else low_wall_height(i + phase)
            grid.put(x, f, z, END_BRICK)
            for y in range(f + 1, f + 1 + h):
                grid.put(x, y, z, CRACKED if (x + y + z) % 4 == 0 else STONE)
            if h and x % 6 == 1:
                lamps.append((x, f + 1 + h, z))
    for i, z in enumerate(range(5, 28)):
        grid.put(43, f, z, END_BRICK)
        if 14 <= z <= 18:
            for y in range(f + 1, f + 6):
                grid.air(43, y, z)
            continue
        h = 4 if z in (13, 19) else low_wall_height(i + 3)
        for y in range(f + 1, f + 1 + h):
            if z in (13, 19):
                grid.put(43, y, z, pillar("y"))
            else:
                grid.put(43, y, z, MOSSY if (y + z) % 5 == 0 else STONE)
        if h and z % 6 == 3 and z not in (13, 19):
            lamps.append((43, f + 1 + h, z))
    grid.put(43, f + 5, 13, end_rod())
    grid.put(43, f + 5, 19, end_rod())
    for pos in lamps:
        grid.put(*pos, lantern(False))

    # Approach platform with the Watcher's book.
    for z in range(11, 22):
        grid.put(44, f, z, PURPUR if z in (11, 21) else END_BRICK)
        for y in range(f + 1, f + 6):
            grid.air(44, y, z)
    grid.put(44, f + 1, 20, lantern(False))

    # --- reading hall ----------------------------------------------------
    # Shell: walls x 6 / 19, z 8 / 24, y 3..11, interior air x 7..18 z 9..23.
    for x in range(6, 20):
        for z in range(8, 25):
            wall = x in (6, 19) or z in (8, 24)
            if x in (6, 19) and z in (8, 24):
                for y in range(f, 12):
                    grid.put(x, y, z, pillar("y"))
                continue
            if wall:
                grid.put(x, f, z, STONE)
                for y in range(f + 1, 12):
                    grid.put(x, y, z, MOSSY if (x * 3 + y + z) % 11 == 0 else STONE)
            else:
                grid.put(x, f, z, floor_mix(x, z))
                for y in range(f + 1, 12):
                    grid.air(x, y, z)
    # Roof: flat deck with a stepped ridge along x.
    for x in range(6, 20):
        for z in range(8, 25):
            grid.put(x, 12, z, PURPUR)
        for z in range(11, 22):
            if z == 11:
                grid.put(x, 13, z, stairs("south"))
            elif z == 21:
                grid.put(x, 13, z, stairs("north"))
            else:
                grid.put(x, 13, z, PURPUR)
        for z in range(14, 19):
            if z == 14:
                grid.put(x, 14, z, stairs("south"))
            elif z == 18:
                grid.put(x, 14, z, stairs("north"))
            else:
                grid.put(x, 14, z, PURPUR)
        grid.put(x, 15, 16, slab())
    for z in (8, 24):
        for x in range(6, 20):
            grid.put(x, 12, z, stairs("north" if z == 8 else "south"))

    # Door to the courtyard (x=19, z 15..17).
    for z in range(15, 18):
        for y in range(f + 1, f + 4):
            grid.air(19, y, z)
        grid.put(19, f + 4, z, PURPUR)
    for z in (14, 18):
        for y in range(f + 1, f + 5):
            grid.put(19, y, z, pillar("y"))
    # East windows.
    for z in (11, 12, 20, 21):
        for y in (7, 8):
            grid.put(19, y, z, GLASS if z in (12, 20) else pane())

    # Bookshelf bands on the long walls (above the alcove lintels).
    for x in range(11, 19):
        for z in (8, 24):
            for y in range(6, 10):
                grid.put(x, y, z, BOOKSHELF)
    for z in range(9, 24):
        for y in range(7, 11):
            grid.put(6, y, z, BOOKSHELF)

    # Alcoves: 4 north (z 6..7), 4 south (z 25..26), one themed chest each.
    alcove_books = ({0, 1, 3}, {2, 4}, {0, 5}, {1, 2, 3, 4})
    for side, tables in (("north", NORTH_TABLES), ("south", SOUTH_TABLES)):
        back, inner, opening = (5, (6, 7), 8) if side == "north" else (27, (25, 26), 24)
        facing = "south" if side == "north" else "north"
        for x in range(7, 20):
            grid.put(x, 5, back, STONE)
            for z in inner:
                grid.put(x, 5, z, STONE)
            for y in range(f, 5):
                grid.put(x, y, back, STONE if y > f else END_BRICK)
        for x in (7, 10, 13, 16, 19):
            for z in inner:
                grid.put(x, f, z, STONE)
                for y in range(f + 1, 5):
                    grid.put(x, y, z, STONE)
        for i, (ax, loot) in enumerate(zip(ALCOVE_X, tables)):
            for x in (ax, ax + 1):
                for z in inner:
                    grid.put(x, f, z, CRYING if loot == "curses" else STONE)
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
            grid.put(x, 6, z, STONE if x < 10 else slab_top())
    for z in range(9, 24):
        grid.put(10, 7, z, slab())
    for z, y in ((23, 3), (22, 4), (21, 5), (20, 6)):
        grid.put(7, y, z, stairs("north"))
        for below in range(f + 1, y):
            grid.put(7, below, z, STONE)
    for z in (21, 22, 23):
        grid.air(7, 6, z)
    grid.put(7, 7, 9, end_rod())
    grid.put(7, 7, 13, end_rod())

    # Hall lights: froglights set into the aisle, end rods on the shelf rows,
    # hanging lanterns under the roof and under the gallery.
    for pos in ((13, f, 16), (16, f, 14), (16, f, 18)):
        grid.put(*pos, FROGLIGHT)
    grid.put(15, f + 4, 11, end_rod())
    grid.put(15, f + 4, 21, end_rod())
    for pos in ((12, 11, 12), (12, 11, 20), (16, 11, 16), (16, 11, 9), (16, 11, 23),
                (8, 11, 12), (8, 11, 20), (13, 11, 16), (9, 5, 10), (9, 5, 22), (9, 5, 13), (9, 5, 19)):
        grid.put(*pos, lantern(True))

    # --- vault -----------------------------------------------------------
    for x in range(1, 7):
        for z in range(13, 20):
            edge = x in (1, 6) or z in (13, 19)
            grid.put(x, f, z, PURPUR if not edge else STONE)
            grid.put(x, 6, z, STONE)
            for y in range(f + 1, 6):
                if edge:
                    grid.put(x, y, z, STONE)
                else:
                    grid.air(x, y, z)
    for y in range(f + 1, f + 3):
        grid.air(6, y, 16)
    for z in (15, 17):
        for y in range(f + 1, f + 4):
            grid.put(6, y, z, pillar("y"))
    grid.put(6, f + 3, 16, CRYING)
    grid.put(*VAULT_CHEST, chest("east", "vault"))
    grid.air(VAULT_CHEST[0], VAULT_CHEST[1] + 1, VAULT_CHEST[2])
    grid.put(4, 5, 16, lantern(True))
    grid.put(2, f + 1, 14, bud("amethyst_cluster"))
    grid.put(2, f + 1, 18, bud("large_amethyst_bud"))
    grid.put(5, f + 1, 14, AMETHYST)

    # --- ruined west wing --------------------------------------------------
    for x in range(0, 6):
        for z in list(range(1, 13)) + list(range(20, 32)):
            if (x * 5 + z * 7) % 13 == 0:
                continue
            grid.put(x, f, z, ruin_mix(x, 0, z))
            for y in range(f + 1, 9):
                grid.air(x, y, z)
    # Broken outer walls.
    for z in list(range(1, 13)) + list(range(20, 32)):
        h = (z * 3) % 5
        for y in range(f + 1, f + 1 + h):
            grid.put(0, y, z, ruin_mix(0, y, z))
    for x in range(0, 6):
        for z, phase in ((1, 1), (31, 4)):
            h = (x * 2 + phase) % 4
            for y in range(f + 1, f + 1 + h):
                grid.put(x, y, z, ruin_mix(x, y, z))
    # The hall's west wall gave way into the north ruin.
    for z in (10, 11):
        for y in range(f + 1, f + 3):
            grid.air(6, y, z)
        grid.put(6, f + 3, z, CRACKED)
    # Cobwebs, cracked stone, a curse corner and a fallen pillar.
    for pos in ((1, 3, 2), (2, 4, 2), (1, 4, 3), (4, 3, 11), (5, 5, 12), (1, 3, 21), (4, 4, 30),
                (5, 3, 22), (1, 5, 28), (7, 10, 9), (18, 10, 23), (7, 10, 23)):
        grid.put(*pos, COBWEB)
    grid.put(2, f, 3, CRYING)
    grid.put(3, f, 3, CRYING)
    grid.put(2, f + 1, 6, pillar("x"))
    grid.put(3, f + 1, 6, pillar("x"))
    grid.put(4, f + 1, 6, pillar("x"))
    grid.put(1, f + 1, 8, pillar("y"))
    grid.put(1, f + 2, 8, pillar("y"))
    grid.put(4, f + 1, 3, block("minecraft:anvil", {"facing": "north"}))
    grid.put(3, f + 1, 9, BOOKSHELF)
    grid.put(4, f + 1, 9, BOOKSHELF)
    grid.put(3, f + 2, 9, candle())
    grid.put(2, f + 1, 10, lantern(False))
    grid.put(4, f, 24, AMETHYST)
    grid.put(4, f + 1, 24, bud("amethyst_cluster"))
    grid.put(3, f + 1, 23, bud("small_amethyst_bud", "west"))
    grid.put(2, f + 1, 29, lantern(False))
    # One cherry tree in the south ruin, leaning toward the courtyard.
    grid.put(2, 3, 26, log("stripped_cherry_log"))
    grid.put(2, 4, 26, log("stripped_cherry_log"))
    grid.put(3, 5, 26, log("cherry_log"))
    grid.put(3, 6, 26, log("cherry_log"))
    grid.put(4, 7, 26, log("cherry_log", "x"))
    for pos in ((4, 8, 26), (5, 7, 26), (3, 7, 27), (4, 7, 25), (5, 8, 27), (3, 8, 25), (2, 7, 26)):
        grid.put(*pos, leaves())

    # --- entities --------------------------------------------------------
    grid.entities.append(shulker_entity(*WATCHER_POS, YAW_EAST, 1))
    for pos in LIB_CUSTODIANS:
        grid.entities.append(bound_entity("custodian", *pos, YAW_EAST))
    grid.entities.append(bound_entity("scribe", *LIB_SCRIBE, YAW_EAST))
    return grid


def slab_top():
    return block("minecraft:purpur_slab", {"type": "top", "waterlogged": "false"})


# --- tower -----------------------------------------------------------------
#
# 13 x 28 x 13. Plinth y 0..1, walls x/z 1 and 11 (y 2..19), interior 2..10,
# core 5..7 (solid), walkway ring 4..8 around it, outer band (2..3 / 9..10)
# carries the spiral stair. Floor planes at y 2, 8, 14 and the roof at 20.

TOWER_SIZE = (13, 28, 13)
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


def build_tower() -> Grid:
    grid = Grid(*TOWER_SIZE)
    for y in (0, 1):
        grid.fill(0, 12, y, y, 0, 12, END_BRICK)
    for x in range(0, 13):
        for z in range(0, 13):
            if x in (0, 12) or z in (0, 12):
                grid.put(x, 1, z, PURPUR if (x + z) % 2 == 0 else END_BRICK)
    holes = tower_holes()
    for y in range(2, 20):
        for x in range(1, 12):
            for z in range(1, 12):
                edge = x in (1, 11) or z in (1, 11)
                if edge:
                    if x in (1, 11) and z in (1, 11):
                        grid.put(x, y, z, pillar("y"))
                    elif 9 <= y <= 12:
                        grid.put(x, y, z, BOOKSHELF)
                    elif (x + y + z) % 9 == 0:
                        grid.put(x, y, z, CRACKED)
                    else:
                        grid.put(x, y, z, STONE)
                elif 5 <= x <= 7 and 5 <= z <= 7:
                    grid.put(x, y, z, pillar("y") if (x, z) != (6, 6) else PURPUR)
                elif y in TOWER_PLANES:
                    if (x, y, z) in holes:
                        grid.air(x, y, z)
                    else:
                        grid.put(x, y, z, floor_mix(x, z) if y == 2 else STONE)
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
                grid.put(x, below, z, STONE)

    # Door (south, x=6) with an outside step.
    for y in range(3, 6):
        grid.air(6, y, 11)
    grid.put(6, 2, 11, STONE)
    grid.put(6, 2, 12, stairs("north"))
    # Windows.
    for y in (5, 11, 17):
        for pos in ((6, y, 1), (1, y, 6), (11, y, 6)):
            grid.put(*pos, GLASS)
    for y in (11, 17):
        grid.put(6, y, 11, GLASS)

    # Wall lights for the stairs and the rooms (end rods on the outer walls, head height + 1).
    for plane in (2, 8, 14):
        y = plane + 3
        for pos, facing in (((2, y, 6), "east"), ((10, y, 6), "west"), ((6, y, 10), "north"),
                            ((2, y, 10), "east"), ((10, y, 10), "west"), ((10, y, 2), "south"),
                            ((2, y, 2), "south")):
            if pos not in flights and grid.get(*pos) == AIR:
                grid.put(*pos, end_rod(facing))

    # Floor 2: the library floor. Chiseled shelves on the core, one themed chest.
    for y, books in ((9, {0, 1, 2, 4}), (10, {1, 3, 5})):
        grid.put(6, y, 5, shelf("north", books))
        grid.put(7, y, 6, shelf("east", books))
        grid.put(6, y, 7, shelf("south", books))
        grid.put(5, y, 6, shelf("west", books))
    grid.put(*TOWER_FLOOR_CHEST, chest("south", TOWER_FLOOR_TABLE))
    grid.air(TOWER_FLOOR_CHEST[0], TOWER_FLOOR_CHEST[1] + 1, TOWER_FLOOR_CHEST[2])
    grid.put(3, 9, 2, BOOKSHELF)
    grid.put(3, 10, 2, lit_candle())
    grid.put(2, 9, 3, BOOKSHELF)
    grid.put(2, 9, 4, block("minecraft:lectern", {"facing": "east", "has_book": "false", "powered": "false"}))

    # Roof: parapet slabs, corner lanterns, merlons, the canopy and the spire.
    for x in range(1, 12):
        for z in range(1, 12):
            if x in (1, 11) or z in (1, 11):
                corner = x in (1, 11) and z in (1, 11)
                grid.put(x, 21, z, lantern(False) if corner else slab())
            elif (x, 21, z) not in flights:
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
            grid.put(x, 24, z, slab())
            for y in range(21, 24):
                if grid.get(x, y, z) is None or grid.get(x, y, z) == AIR:
                    grid.air(x, y, z)
    grid.put(cx, 23, cz, lantern(True))
    grid.put(cx, 24, cz, PURPUR)
    grid.put(cx, 25, cz, pillar("y"))
    grid.put(cx, 26, cz, pillar("y"))
    grid.put(cx, 27, cz, end_rod())
    grid.put(*TOWER_CHEST, chest("east", "tower"))
    grid.air(cx, 22, cz)

    # Open sky over the roof (clears terrain, lets the roof light spread).
    for x in range(0, 13):
        for z in range(0, 13):
            for y in range(21, TOWER_SIZE[1]):
                if grid.get(x, y, z) is None:
                    grid.air(x, y, z)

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
}
# Blocks light passes through in this conservative model; everything else
# (and every cell outside the template) is opaque.
CLEAR = {
    "minecraft:air", "minecraft:lantern", "minecraft:end_rod", "minecraft:cobweb", "minecraft:candle",
    "minecraft:amethyst_cluster", "minecraft:large_amethyst_bud", "minecraft:medium_amethyst_bud",
    "minecraft:small_amethyst_bud",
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
    if any("netherrack" in name or "netherite" in name for name in ids):
        raise SystemExit("library uses a forbidden block")
    for required in (
        "minecraft:end_stone_bricks", "minecraft:purpur_block", "minecraft:purpur_stairs", "minecraft:cobweb",
        "minecraft:cherry_log", "minecraft:stripped_cherry_log", "minecraft:cherry_leaves",
        "minecraft:bookshelf", "minecraft:chiseled_bookshelf", "minecraft:anvil",
        "minecraft:purple_stained_glass", "minecraft:purple_stained_glass_pane",
        "minecraft:lantern", "minecraft:end_rod", "minecraft:candle", "minecraft:crying_obsidian",
        "minecraft:amethyst_block", "minecraft:cracked_stone_bricks", "minecraft:chest",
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
    if not standable(blocks, LIB_SCRIBE) or bid(blocks, (LIB_SCRIBE[0], 6, LIB_SCRIBE[2])) != "minecraft:stone_bricks":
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
                if bid(blocks, (x, LIB_FLOOR, z)) in ("minecraft:cracked_stone_bricks", "minecraft:amethyst_block"))
    if scars < 8:
        raise SystemExit("too few scars near the dais")
    # Path: gate -> arena -> hall door -> vault door are open at walking height.
    for pos in ((43, 3, 16), (44, 3, 16), (19, 3, 16), (19, 4, 16), (6, 3, 16), (6, 4, 16)):
        if bid(blocks, pos) != "minecraft:air":
            raise SystemExit(f"path blocked at {pos}")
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
    if any("netherrack" in name for name in ids):
        raise SystemExit("tower netherrack")
    blocks = block_index(root)
    tables = check_chests(blocks, "tower")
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
    if bid(blocks, (cx, 24, cz)) != "minecraft:purpur_block" or bid(blocks, (cx, 27, cz)) != "minecraft:end_rod":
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
    "`*` light  `%` cobweb  `t` tree  `-` slab  `_` hole/drop  blank = untouched terrain"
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
    if name and "cherry" in name:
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


def render_map(grid, y, title, xs=None):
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
    header = "    " + "".join(str(x // 10) if x % 10 == 0 else " " for x in xs)
    header2 = "    " + "".join(str(x % 10) for x in xs)
    lines = [f"{title} (floor blocks at y={y}, walking level y={y + 1}; x to the right, z down)", "",
             "```", header, header2]
    for z in range(sz):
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
    for plane, title in ((2, "floor 1"), (8, "floor 2"), (14, "floor 3"), (20, "roof")):
        parts.append("")
        parts.append(render_map(tower, plane, f"### Tower, {title}"))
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
