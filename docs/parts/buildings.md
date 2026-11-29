## Buildings 2.1: library and tower (structure templates)

Both templates are written by `tools/generate_pack.py` (deterministic, no
randomness) into `src/main/resources/pack/data/violetarchive/structure/` and
placed by the datapack as single-piece jigsaw structures: `start_height` 0
projected to `WORLD_SURFACE_WG` (template y=0 replaces the surface block),
`terrain_adaptation` `beard_thin` (the game builds terrain up under the
foundation), biomes end midlands/highlands/barrens only, and
`dimension_padding` 10, which refuses a start whose column is empty (it would
otherwise land at the bottom of the world). Coordinates below are template coordinates
(origin = the template's north-west bottom corner, +x east, +z south); the game
rotates the whole template at placement. Template mobs are undressed vanilla
mobs with `PersistenceRequired`, `NoAI:0b` and
`BukkitValues {"violetarchive:enemy": "custodian" | "scribe"}`; the enemy module
dresses them (DESIGN 2.1, spawn contract).

### Look and story (both buildings)

The order of archivists built both from the island under them, so the two
read as one family from a distance:

| Role | Blocks | Where |
|---|---|---|
| Walls (~60 %) | end stone bricks, worn back to raw end stone in patches (at the foot of walls, on the corners, on the tower's north face, on the hall's ruin side) | all walls, the hall attic, the keep |
| Frame (~30 %) | purpur pillars/blocks (light-mid violet); deepslate tile and brick stairs (dark roofs, hall and tower floors); polished blackstone bricks (plinths, the tower crown, the gate) | pilasters, buttresses, jambs, roofs, plinth course, string courses |
| Accent (~10 %) | amethyst (the order's magic and its seals), purple glass, crying obsidian, end rods, lanterns on iron chains, soul lantern in the vault | entrances, rose window, seal mark, keystone, finials |

No overworld masonry, moss, cobblestone or wood trees: nothing grows or rains
in the End. Wear is broken brick faces, the Watcher's scars in the yard,
amethyst seeping out of the seals, a crying-obsidian streak under the tower's
roof chest, and chorus that rooted where the ruined wing's floor broke open.
`tools/generate_pack.py` refuses (and `StructureNbtTest` fails on) stone
bricks, cobblestone, moss, cherry, prismarine, nether wart blocks, sculk and vines.

### Library (45 x 30 x 33)

Story: the order's lending library. Its west wing fell long ago; the vault
behind it was walled up into a sealed keep, and the Purpur Watcher was set in
the yard, where it has thrown the yard's own stones at every visitor since.
From the gate (east) the arena, the dais and the hall's east gable with its
rose window line up on one axis; the keep rises behind the gable.

Ground floor blocks at y=2 (foundation y=0..1, its exposed edge in polished
blackstone bricks), walking level y=3.

| Part | Where | Notes |
|---|---|---|
| Approach | x=44, z=11..21 | "The Watcher" lectern at (44,3,12) |
| Gate | x=43, z=13..19 | purpur jambs y=3..8, blackstone pointed arch (opening z=14..18, up to y=8 in the middle), slate gable with end rod, lantern on a chain at (43,7,16) |
| Courtyard arena | x=20..42, z=5..27 (23 x 23), centre (31,16) | one floor level, open sky (explicit air up to y=29); end stone brick floor with purpur rings and axes, a polished deepslate border, froglight grid every 6 blocks; raw end stone and amethyst scars round the dais |
| Dais | x=30..32, z=15..17, y=3 | seat (31,3,16) purpur pillar; Watcher shulker at (31,4,16), `guard_slot` 1; end rods and amethyst buds on the corners |
| Cover pillars | 2x2x4 at x=26..27 / 35..36, z=11..12 / 20..21, y=3..6 | purpur + end stone bricks (liftable); the inner top block of each is in the Watcher's lift reach (6) |
| Low broken walls | z=4, z=28, x=43 | whole (3 high) next to the purpur posts at x=19/31/43 and the gate, torn down mid-span; slab caps, lanterns on the posts |
| Reading hall | x=7..18, z=9..23, y=3..11, flat purpur ceiling y=12 | door from the courtyard at x=19, z=15..17 under a pointed head with an amethyst keystone; deepslate tile floor with a polished deepslate aisle edged in calcite; shelf rows, chiseled bookshelves, "The Ledger" (12,3,12) and "The Vault" (12,3,20); lanterns on chains |
| Hall roof | x=5..19, z=7..25 | 1:1 deepslate tile gable, ridge along x at y=21 (purpur ridge), solid attic; east gable infill set back to x=18 under the roof edge, purpur king post and end rod; flèche at (13,22..25,16) |
| East front | x=19 | purpur pilasters at z=8/11/14/18/21/24; the bays beside the central bay are set back to x=18 from y=7 with tall windows (z=9..10, 22..23); rose window over the door |
| Long walls | z=8 / z=24 | lean-to slate roofs over the alcoves (eave y=5 at z=4/28 up to y=8 at z=7/25), clerestory windows y=9..10 between purpur brackets that carry the eave |
| Alcoves | north z=6..7, south z=25..26, x=8/11/14/17 | chests north: swords, bows, armor, tools; south: depths, mending, curses, supplies |
| Gallery | x=7..10, floor y=6 (deepslate tiles), z=9..23 | stair at x=7, z=23..20; Scribe at (8,7,16); a chiseled shelf with one book under the stair (9,3,23) |
| Vault door | (6,3..4,16) | two Custodians at (8,3,15) and (8,3,17), facing east |
| Vault keep | x=1..6, z=13..19, walls to y=23 | vault room x=2..5, z=14..18, y=3..5 (obsidian/purpur floor, soul lantern), sealed chest (2,3,16), `seal_slot` 1; solid above the vault; clasping buttresses on the west corners, the seal mark (amethyst cross round crying obsidian) and tinted-glass slits, a corbel cornice with amethyst corners, a 1:1 slate hip roof (y=24..27) with a purpur finial and end rod at y=28 |
| Ruined west wing | x=0..5 around the keep | broken walls tallest by the keep, raw end stone and purpur in the floor, cobwebs, fallen pillar, anvil; chorus on raw end stone at (2..3,2,26) and (1..2,2,5); breach into the hall at (6,3..4,10..11) |

The vault chest is 29 blocks from the Watcher; `ArchiveKind.LIBRARY` pairs
them within 36 when an old building is repaired.

### Tower (13 x 31 x 13)

Story: a reading tower and lookout of the same order, with its library floor
halfway up and the archive chest on the roof under a canopy, watched by the
Sentry. The crown is corbelled out over the shaft; the seal on the roof chest
weeps crying obsidian down the west wall.

Plinth y=0..1 (ring 0 in polished blackstone bricks), walls at x/z 1 and 11,
solid core x/z 5..7, a walkway ring (x or z = 4 or 8) round the core, and the
spiral stair in the outer band. Floor planes at y=2, 8, 14, roof at y=20;
each flight has 5 steps, a landing and a final step set into the next floor,
with two blocks of headroom. Froglights in the floor planes light both floors,
end rods on the walls.

The outside lives on ring 0 (x or z = 0 / 12): a battered foot of blackstone
stairs, clasping purpur corner buttresses (the full L up to y=13, the corner
post up to the crown), deepslate string courses at y=8 and 14, two-high purple
windows with stair sills and slate lintels on every floor, a corbelled
blackstone crown (y=19..20) carrying an end stone brick wall parapet at y=21
and four pinnacles with lanterns at the corners, a purpur porch with hanging
lanterns at the door, amethyst crusting the north-east foot.

| Floor | Contents |
|---|---|
| 1 (y=3..7) | door south (6,3..5,11); one Custodian at (3,3,3) by the first flight |
| 2 (y=9..13) | library floor: bookcases on the west (x=2) and east (x=10) walls, chiseled shelves on the core, `mending` chest at (2,9,2), empty lectern |
| 3 (y=15..19) | Custodian at (7,15,9) in front of the Scribe at (9,15,9) |
| Roof (y=21) | Sentry shulker at (6,21,6), `guard_slot` 2; 4 waist-high merlons; walkable rim (ring 1 and the crown) inside the parapet; sealed chest (3,21,9), `seal_slot` 2, under a slate canopy with a purpur needle (amethyst at y=29, end rod at y=30) |

### Maps

<!-- maps:start (generated by tools/generate_pack.py) -->

`#` wall/solid  `.` floor  `+` froglight in the floor  `O` liftable cover pillar  `D` dais  `W` Purpur Watcher  `Y` Archive Sentry  `K` Custodian  `S` Scribe  `c` loot chest  `V` sealed chest  `L` lectern  `B` bookshelf  `/` stair  `*` light  `%` cobweb  `t` chorus  `-` slab  `_` hole/drop  blank = untouched terrain

### Library, ground floor (floor blocks at y=2, walking level y=3; x to the right, z down)

```
    0         1         2         3         4    
    012345678901234567890123456789012345678901234
  0 
  1 ######
  2 .%...
  3 # ..#.
  4 ......             #####..###########.#.####
  5 .t.... #############.......................#
  6 #.###. #cB#cB#cB#cB#.......................#
  7 #..... #..#..#..#..#..+.....+.....+.....+..#
  8 ##....##..B..B..B..#.......................#
  9 #..BB.#............#.......................#
 10 #.*..-.............#.......................#
 11 #...%.........BBBB.#......OO.......OO......#.
 12 ##.. .#.....L......#......OO.......OO......#L
 13 #######............#..+.....+.....+.....+..#.
 14  ##..##.........+..#.........................
 15  #....#.K.....................DDD............
 16  #V..........+................DWD............
 17  #....#.K.....................DDD............
 18  ##...#.........+..#.........................
 19 #######............#..+.....+.....+.....+..#.
 20 ##....##....L......#......OO.......OO......#*
 21 #%....##......BBBB.#......OO.......OO......#.
 22 #.. .%##...........#.......................#
 23 #..#..#/.B.........#.......................#
 24 #...#.##..B..B..B..#.......................#
 25 #... . #..#..#..#..#..+.....+.....+.....+..#
 26  .t... #cB#cB#cB#cB#.......................#
 27 #..... #############.......................#
 28 .....              #####..###########.#.####
 29 . *...
 30 ......
 31 .#.#.#
 32 
```

### Library hall, gallery level (floor blocks at y=6, walking level y=7; x to the right, z down)

```
    0         1         
    01234567890123456789
  0 
  1 _._._.
  2 _____
  3 _ ____
  4 ______             *
  5 ______ /////////////
  6 __ ___ /////////////
  7 ______ #############
  8 ______#####BBBBBBBB#
  9 /__ __B*..-_______#/
 10 ______B...-_______#/
 11 /_____B...-____.___#
 12 ##__ _B...-_______#/
 13 ######B*..-_______#/
 14  #####B...-________#
 15  #####B...-________#
 16  #####B.S.-________#
 17  #####B...-________#
 18  #####B...-________#
 19 ######B...-_______#/
 20 ##____B/..-_______#/
 21 #_____B_..-____.___#
 22 ___ __B_..-_______#/
 23 ______B_..-_______#/
 24 ______#####BBBBBBBB#
 25 ____ _ #############
 26  t.t__ /////////////
 27 __.___ /////////////
 28 _____              *
 29 _ ____
 30 ______
 31 ______
 32 
```

### Tower, floor 1 (floor blocks at y=2, walking level y=3; x to the right, z down)

```
             1 
    12345678901
  1 ###########
  2 #../####..#
  3 #.K/####..#
  4 #..+...+###
  5 #...###...#
  6 #.+.###.+.#
  7 #...###...#
  8 #..+...+..#
  9 #....+....#
 10 #.........#
 11 #####.#####
```

### Tower, floor 2 (floor blocks at y=8, walking level y=9; x to the right, z down)

```
             1 
    12345678901
  1 ###########
  2 #cB.._____#
  3 #B..._____#
  4 #L.+...+//#
  5 #B..#B#..B#
  6 #.+.B#B.+.#
  7 #B..#B#..B#
  8 ###+...+.B#
  9 #..####/..#
 10 #..####/..#
 11 ###########
```

### Tower, floor 3 (floor blocks at y=14, walking level y=15; x to the right, z down)

```
             1 
    12345678901
  1 ###########
  2 #../####..#
  3 #../####..#
  4 #..+...+###
  5 #...###...#
  6 #.+.###.+.#
  7 #...###...#
  8 #//+...+..#
  9 #_____K.S.#
 10 #_____....#
 11 ###########
```

### Tower, roof (floor blocks at y=20, walking level y=21; x to the right, z down)

```
    0         1  
    0123456789012
  0 #############
  1 #...........#
  2 #....._____.#
  3 #...##_____.#
  4 #...+...+//.#
  5 #.#.........#
  6 #.#+..Y..+..#
  7 #........##.#
  8 #.#.#...+...#
  9 #..V..##....#
 10 #.#.#.......#
 11 #...........#
 12 #############
```

<!-- maps:end -->
