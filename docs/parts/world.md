## Outer islands (world module)

Package `violetarchive.world` (`forest/`, `frost/`, `shardling/`, `sentry/`). Config: `world.forest`, `world.frost`, `world.shardling`, `world.sentry` in `config.yml`. Ticks: 20 = 1 s.

### Amethyst forest

Past 1024 blocks from the origin, one 200-block cell in five (deterministic `ForestNoise`, seed based) is amethyst forest. While a chunk generates, the populator:

- skips the chunk if an End city stands in it or its buffer. The check samples every third column, finds its top with a 4-block stride and looks only at the 8 blocks under the top for purpur blocks/pillars/stairs/slabs, magenta stained glass or end stone bricks;
- paints the whole chunk (void and chorus columns included) with `violetarchive:amethyst_forest`, one write per 4x4x4 biome cell;
- covers top end stone with noise patches (`GroundCover`): mostly end stone, amethyst in the densest spots, a calcite rim around them that frays into scattered calcite specks; a second, independent noise lays darker rock where the island's deeper stone shows through (tuff patches flecked with smooth basalt, fraying into tuff specks) and rare obsidian specks dot open end stone (about 52 % end stone, 17 % calcite, 15 % amethyst, 16 % tuff/basalt, under 1 % obsidian). Columns under a crown that a neighbouring chunk already grew are looked through, so the ground under it is covered too;
- grows trees (`ForestGrower`, pure geometry behind a small canvas over the `LimitedRegion`). Per chunk 2-6 trees, 1-3 of them big (spires and broad trees), more where a 40-block density noise is high, so there are thick stands and clearings, plus 2-4 saplings; big trees keep 8-14 blocks apart at the trunk, so the ground under the canopies stays walkable. A 36-block grove noise weights the species, so some groves are spire fields and others broad canopies. A slower 56-block tint noise sets how much of each crown is cool cyan crystal (12-80 %), so neighbouring groves read as violet stands with cyan flecks or cyan-glass canopies with amethyst flecks. Palette rule: only crystal growth and End-stone geology (no Nether, ocean or deep-dark blocks); amethyst leads, dark stone gives value contrast, glass gives the cool second hue, and each species reads by colour as well as silhouette:
  - crystal spire (violet and white): 14-24 high (a group's hero spire 21-26), a tapering cone up to 7 wide at the foot that stays 3 wide to about half height (calcite with tuff at the base, amethyst with calcite veins and a rare pearlescent froglight in the middle, amethyst, budding amethyst and purple glass on top), always leaning a block every quarter to half of its height in one direction, an amethyst cluster on the tip, shards with clusters jutting out at evenly spread heights and golden-angle directions, and 1-3 small spires (3-7 high) at its foot;
  - broad tree (dark trunk, violet/cyan crown): 15-21 high, shaped against the "lollipop" look (straight column, spokes at one height, one flat-bottomed blob). A 2x2 deepslate trunk (11-14, some tuff and blackstone) that leans 0.07-0.14 blocks per layer above the third layer in one direction and ends in a 2-3 block leader with a small top clump; buttresses (a third of the trees, and every hero, are flared to about 4x4 for the lowest 3-4 blocks) and 4-8 blackstone/smooth-basalt roots running along the ground. 4-6 limbs leave the trunk at different heights (from half to the top of the trunk) spaced by the golden angle (about 137 degrees): low limbs long (about 7-9) and flat, high ones short and steep; the lowest is two blocks thick near the trunk. Each limb forks once about 60 % along (long limbs of buttressed trees twice) into two steeper children, all drawn as 6-connected lines. Crystal sits only at the limb tips: flattened, lumpy, half-hollow clumps (radius 2-4, varied by 30 %, about 0.6 as high as wide, domed underneath), with sky between clumps so the limbs show. Value follows the light: clump undersides are darker (tinted glass, purple glass, a little crying obsidian), tops lighter (light-blue glass, budding amethyst). Smooth 3D patches split each clump into amethyst and cool crystal (cyan, light-blue, tinted glass) by the grove tint. About 2.5 % of the upper shell are lights: pearlescent froglights, a verdant one only inside cyan crystal (30 % of those). Buds hang underneath; a few end rods jut from the bark like thorns of light. A group's hero broad tree has the tallest trunk and is always buttressed;
  - young tree: the step between sapling and broad tree, 8-12 high, a one-block trunk with a slight lean and short roots, 2-3 limbs at different heights by the golden angle that fork once, small flattened clumps at their tips and on top;
  - sapling: a short deepslate/tuff stem with a tiny crown in the grove's tint, or a crystal tuft (1-2 amethyst blocks with a cluster on top);
  - dead tree (grey/black): a bare blackstone/tuff trunk (7-13) with a smooth-basalt top, bare dark limbs at staggered heights by the golden angle and a few end-rod thorns; from 10 high it is 2x2 with a jagged broken top, a few buttresses and thicker branches;
  - fallen trunk: a log of deepslate, tuff and smooth basalt (6-11 long) lying on the ground next to a broken stump, buds, clusters and the odd upright end rod growing from its top; logs of 8 and more are 2x2 thick with a 2-wide stump;
- shades the floor under each broad and young tree's clumps: bare end stone there turns to tuff (smooth basalt near the trunk) in noisy patches, densest under the middle of a clump and fraying at its rim, through a separate canvas call that only ever replaces plain end stone;
- drops crystals at tree bases: buds and clusters on the ground 2.5-6.5 blocks around broad trunks (1.5-4 around young ones), densest next to the trunk;
- scatters undergrowth on open ground in drifts (a 6-block noise scales the density between about a quarter and nearly twice the average): buds and clusters, a few knee-high crystal tufts and a rare end rod.

Groups: a chunk's trees stand as one group instead of being spread evenly. The first usable spot is the group's hero, always a big tree (spire with chance 0.15 + 0.7 x grove noise, otherwise broad), grown at the top of its size range; the other spots are tried in order of distance from it (plus up to 5 blocks of jitter), so young trees, saplings, dead trunks and logs come up around their parent and a thin stand leaves a clearing on the far side. Before a tree is written, its plan is pruned: any solid block that does not touch (through faces, edges or corners) something already solid, such as a lone crystal left by a ragged clump rim, is dropped, then any crystal that lost its support, so nothing floats.

The biome (`amethyst_forest.json`) no longer washes everything lavender: fog `#24262C` (dark, nearly neutral grey; under night vision the client brightens fog to its hue, so a saturated fog turns into a lavender wall) from 36 to 120 blocks, sky light `#E2E6F0` (near-neutral cool white instead of lavender), ambient light `#28323A` (cool shadows against violet highlights), block light tint `#FFF1E0`. Ambient particles stay client-side and free for the server: end rod motes, violet dust and a smaller share of cyan dust.

Every crystal is placed against a solid block. Trees keep apart by species footprint, skip void edges and spots where a neighbouring chunk's tree already stands at head height (within 2 blocks, 3 for big trees), and leave walkable gaps. Wide trunks grow out of one-block bumps and fill dips of up to three blocks under their foot; a trunk column over the void does not fit. Region fitting: Paper's `LimitedRegion` reaches 16 blocks (`getBuffer()`) around the chunk at full world height, and every species has a full-size reach (broad and fallen 15, spire 12, young 9, dead 7, sapling 3) and a 32-block height allowance; a tree is only planted on a spot where that whole box is inside the region, so in the real game every spot in the chunk fits and big trees are never shrunk at the edge. Each tree is still planned in full first: if a block would fall outside (smaller regions in tests) or a trunk column does not fit, it is planned again smaller (spires, dead trees and logs at 80 % and 62 %, broad trees at 85 % and then as a young tree), then as a sapling, otherwise skipped, so nothing is cut off. Columns under a neighbouring chunk's tree are looked through up to 40 blocks down for the ground cover. Everything comes from the chunk's `Random` and the seed. `ForestPreview` (test scope) grows a 5x5-chunk island in memory and renders isometric PNGs to check the look without a server (`_species` shows every kind, `_big` the spire and broad rows larger). `ForestGrowerTest` checks the broad-tree shape: limbs at several heights, darker clump undersides, shaded ground and no floating blocks.

It runs on world-generation threads and only touches the `LimitedRegion`. Chunks that are already saved are never changed.

### Frozen underside (biome `violetarchive:frozen_underside`)

Story: the undersides of some outer islands have faced the void for ages without light; the void's cold crept into the stone, meltwater from the island's slow warmth froze into spikes as tall as towers, and where the stone stays warm the crust thaws and fungi hang from it like lanterns. An inverted biome: the island's belly is the ground.

Package `world/frost/`: `FrostNoise` (where), `Underside` (belly scan), `FrostGrower` (pure geometry over a `Canvas`), `FrostPopulator` (glue, biome paint, admin stats), `FrostBiome`, `FrostTuning` (`world.frost`). The populator is attached after the forest populator (`ForestListener` attaches both, in order), so a forest island can be frozen underneath; the forest paints whole columns and the frost repaints only the cells under the belly.

- **Where.** `FrostNoise`: two-octave value noise (240 and 80 blocks), threshold taken from a fixed sample grid so that `coverage` (0.22) of the area lies above it; intensity ramps 0 → 1 over a 0.07 noise band (a few dozen blocks), so frost thins out at the edge of a field instead of stopping at a cell wall. Zero within 1024 blocks of the origin, ramping in up to 1152. Most outer land is one connected highland, so "some islands" in practice means frozen regions; small islands inside a field freeze whole.
- **Scan.** `Underside.scan` over the chunk plus a 12-block margin (40x40 columns; `LimitedRegion` reaches 16): the lowest non-air block of each column below y 160 (climbing in strides of 4, then back to the exact block), the top of that mass, a chamfer distance to the nearest empty column (`rim`, capped at 16) and the local surface (highest top within 6 columns). Real End bellies sit at y 11-28 in the middle of big landmasses and rise to 40-55 at the rims; the world floor is y 0, so most spikes have 10-20 blocks of room.
- **Skip.** Chunks with no intensity, End-city chunks (`AmethystForestPopulator.containsCity`, the same top-of-column purpur scan), windows with no island.
- **Crust and rime.** Frost strength = intensity x smoothstep(depth under the local surface, from 3 to 15 blocks). Downward faces (each column's bottom block, only if it is at least 2 below the column's own top) get crust in 5-block noise patches that close as strength rises: snow (primary), packed ice where a 9-block noise is high (secondary), blue ice along a thin ridge of a 16-block noise (veins, accent). Side faces that look into the air under the island (below a neighbour's bottom, or beside an empty column) get rime by a slanted 3D-ish noise: crust mix deep down, snow higher, snow/calcite specks near the fade line. Nothing within 3 blocks of a column's top is ever touched, so the lit top and upper rim stay untouched; looking over the edge you see frost appear on the lower flank.
- **Thaw.** Around big and medium fungus sites (radius 3.6 / 2.2, fading over 1.6) the crust and rime stay off: dark end-stone patches in the white crust, the fungi's reason to be there.
- **Spikes** sit on jittered global grids (one candidate per cell; cells decided from the seed, so neighbouring chunks agree):
  - hero: grid 28, jitter 8, chance = 0.8 x intensity x 64-block cluster noise x (1 - colony) x `spike-density`; anchor = the lowest belly column within 3 blocks that still has 18 blocks of air below, else the column with the most room; needs rim >= 6 and thickness >= 8. 16-30 long (x `spike-length`, x 0.7-1.0 by intensity), root radius 3-4.4, taper exponent 1.2-1.55, a slight bulge in the upper third, a lean of up to 0.16 block per layer in one direction, an elliptical section (0.72-1.0) and a small smooth wobble. Packed ice with blue-ice streaks in 9 angular bins that twist down the spike, a snow collar (top 10 % outer shell, plus a ring where the belly is right above), light-blue glass from 80 %, white glass at the tip; 70 % have an end rod (facing down) under the tip, 35 % a band of light-blue glass around a pearlescent froglight at 42 % of the length. Where the belly is low the hero is shortened to the room (to y 0, or 3 above anything below) but slimmed to radius <= length / 3.2; otherwise it is planned again at 80/64/50 % and finally falls back to a medium spike;
  - medium: grid 8, jitter 2, chance = intensity x (0.1 + 0.6 x nearness to a hero candidate within 18) x (1 - colony); none within 4.5 of a hero site; rim >= 3. 7-14 long, radius 1.4-2.3, the same palette without lights;
  - small: grid 4, jitter 1, chance = intensity x (0.04 + 0.5 x nearness to a hero (14) or medium (8)); 2-6 long; 40 % are crystal drips (calcite, light-blue glass, white glass tip);
  - fringe: rim columns (rim 1) where a 5-block run noise is high: 1-3 blocks (3-5 in strong runs) of packed ice with a glass tip.
  Every layer of a spike stays joined to the one above (a thin tip never jumps sideways; a moved centre gets an L-shaped bridge); the root is filled up to an uneven belly (up to 6 blocks).
- **Fungi** (`fungi: true`): grid 6, jitter 2, in colonies where a 30-block colony noise is high (smoothstep 0.6-0.7), chance 0.85 x colony x `fungus-density`, intensity >= 0.15, rim >= 2. Old big fungi (only on even grid cells, colony > 0.7): stalk 5-8 with a kink and a thicker foot, cap radius 3.2-4.4 in three domed discs (0.45, 0.75, 1.0) plus a frayed skirt that always hangs from the cap above; 60 % glow (a pearlescent froglight in the middle of the gills). Medium: stalk 3-5, cap radius 2.2-2.8 in two discs, 25 % glow. Small: stalk 1-2, a 5-block cap or a single button. Species by a 40-block drift noise (brown mushroom block or pale = mushroom stem used as cap), 15 % strays. Every cap block with nothing of the fungus under it is placed with its down face off, so the pores (gills) show from below.
- **Biome paint.** Per 4x4 cell column with intensity >= 0.05: from (lowest bottom - 12 - 30 x `spike-length`) up to min(bottom + 4, top - 10) over the island columns in the cell; a void cell beside a belly (within 8) paints up to the highest such ceiling nearby. Only whole cells inside the band. The top of every island keeps its biome; standing on an island you never enter the frost biome.
- **Writes.** Crust and rime replace only plain end stone; everything else replaces only air. A formation is planned in full and committed only if all of it lies in the region (in the real game every one fits; smaller test regions make them shrink or skip). Everything comes from the seed and block positions (no chunk `Random`).
- **Biome JSON** (`frozen_underside.json`): fog `#121A24` from 18 to 96 blocks, `sky_light_factor` 0 (unlit), sky light `#8EA6C8`, ambient light `#1A2433`, block light tint `#DCEBFF`; particles snowflake (0.006) and pale-blue dust (0.004); ambient sounds: `ambient.cave` mood, additions `block.powder_snow.break` (0.004); temperature -0.7, no precipitation (the End has no weather; and nothing falls as snow), `snow_golem_melts` false; endermen as in the End; no features or carvers. Packed ice, blue ice and snow blocks do not melt next to the end rods and froglights (plain ice would).
- **Cost.** Only frozen chunks with islands do work: about 1600 column scans (a few dozen block reads each) and a few thousand writes. Runs on world-generation threads, touches only the `LimitedRegion`; chunks that are already saved are never changed.
- **Previews.** `FrostPreview` (test scope) grows a 6x6-chunk island with a belly in memory and renders it from below and from the side.

### Resonant Shards

Breaking a crystal in the forest biome (the block's own biome is read from the biome registry) in survival or adventure:

| Block | Shard chance | Fortune | Silk Touch |
|---|---|---|---|
| amethyst cluster | `cluster-shard-chance` 1.0 | each level: +1 with `fortune-extra-chance` 0.33 (up to `max-fortune` 3) | no shard |
| large amethyst bud | `large-bud-shard-chance` 0.35 | same | no shard |

The shard drops next to the vanilla drops with an amethyst chime and end-rod sparkle. The listener is `BlockBreakEvent` at MONITOR with `ignoreCancelled`, and it respects `isDropItems()`. Nothing drops in creative.

### Shardling (swarm, forest)

Breaking a cluster or a budding amethyst in the forest has a `wake-chance` (0.20) to wake the grove, with a per-player `wake-cooldown-ticks` (600). First, crystals within `wake-radius` (6) hum with the amethyst resonate sound and purple dust for `hum-ticks` (20), and the pitch rises. Then `min-count`..`max-count` (2-4) Shardlings climb out beside those crystals and target the player.

```
Base: Endermite, vanilla MOVE/LOOK goals replaced by a MobGoals brain; an amethyst-cluster
      BlockDisplay rides on its back (transient). PDC violetarchive:shardling. 6 HP. Never saved.
| Lunge | dash along the locked line | 12t crouch: stops, crystal squashes and glows white, click; white dust + crit every 3t; aim locks 5t before (second click) | 2, blockable (CombatDamage.hit) | yes | 20t recovery, stands still | sidestep / block |
Active window: 6t of dash at lunge-speed 0.55, first contact only.
Tokens: at most 2 Shardlings lunge at one player; 10t minimum between two wind-ups on one player.
        The others circle at 3-5 blocks (each has its own radius), or close in when a token is free.
Poise 12 (sword hit breaks it); stagger 20t; StaggerHub-registered (a parry staggers it).
Weakness: any axe hit shatters it (amethyst break sound + shards).
Loot: Resonant Shard with shard-drop-chance 0.5.
Leash: removed when no player is within 48 blocks for 60 s; also gone on chunk unload, restart, disable.
```

### Archive Sentry (elite, tower roof)

A shulker with `violetarchive:sentry` (set by the structure module). Home is `violetarchive:home` INTEGER_ARRAY `[x,y,z]`; if it is missing, the world module stores the current block. Other shulkers (End cities) stay vanilla.

```
Vanilla SHULKER_ATTACK and SHULKER_PEEK goals are removed and any vanilla sentry bullet launch is
cancelled (it only asks for the next telegraph). The brain runs on a shared 1-tick timer.
IDLE: shell shut (vanilla +20 armour, arrows bounce).
| Bolt | one homing shulker bullet (vanilla speed), max 1 in the air per sentry, 1 per player from all sentries |
  20t telegraph: shell opens, high amethyst ring, purple aim line every 2t, rising chime every 4t;
  the aim line freezes 6t before release; no line of sight at release = the shot fizzles (smoke) |
  vanilla bullet damage + Levitation shortened to 60t | shield blocks | 30t window, shell open | cover |
Reflect: hitting the bolt (melee via PrePlayerAttackEntityEvent, or any player-caused damage) sends a new
  bullet back at the sentry (shooter = player, PDC violetarchive:reflected). When it lands: 4 damage,
  40 poise, shell forced open for EXPOSED 40t (x1.5 damage).
Poise 60, regen after 80t at 1/t; normal hits use Poise.poiseDamageFor. Stagger 60t: shell open, x1.5.
Teleports (EntityTeleportEvent) further than 10 blocks from home are cancelled.
Registered in StaggerHub (parry = guaranteed stagger). No boss bar.
```

Cross-module API: `WorldModule.reflect(ShulkerBullet, LivingEntity)` turns a sentry bolt back, for a parry.

### Config keys

`world.forest`: `cluster-shard-chance`, `large-bud-shard-chance`, `fortune-extra-chance`, `max-fortune`.
`world.frost`: `enabled`, `coverage` (0-1), `spike-length` (0.4-1.5), `spike-density` (0-3), `fungi`, `fungus-density` (0-2); generation only, new chunks.
`world.shardling`: `wake-chance`, `wake-cooldown-ticks`, `wake-radius`, `hum-ticks`, `min-count`, `max-count`, `health`, `damage`, `windup-ticks` (>= 12), `lock-ticks` (>= 5), `active-ticks`, `recovery-ticks` (>= 15), `lunge-range`, `lunge-speed`, `chase-speed`, `circle-min`, `circle-max`, `max-lunging`, `telegraph-gap-ticks` (>= 10), `poise`, `poise-regen-delay`, `poise-regen`, `stagger-ticks`, `shard-drop-chance`, `leash-radius`, `leash-seconds`.
`world.sentry`: `range`, `telegraph-ticks` (>= 20), `lock-ticks` (>= 5), `window-ticks`, `cooldown-ticks`, `levitation-ticks`, `poise`, `poise-regen-delay`, `poise-regen`, `stagger-ticks`, `reflect-poise`, `reflect-damage`, `exposed-ticks`, `exposed-multiplier`, `teleport-radius`.
A value that is out of range logs a warning and the default is used.

Lang: `entity.violetarchive.shardling` (the Shardling's hidden name, used in death messages).

### Debug: `/violetarchive world ...` (permission `violetarchive.debug`)

| Subcommand | Purpose |
|---|---|
| `locate forest` | Nearest forest chunk (deterministic, no chunk loading). |
| `tp forest` | Player: loads candidate forest chunks async and teleports onto the first with ground. |
| `locate frost` | Nearest fully frozen chunk (pure, no chunk loading), what the populator grew since start, and the nearest recently grown hero spike and big fungus. Works for a player or `execute as <player>`. |
| `tp frost` | Loads candidate frozen chunks async; a flying player is put 12 blocks under the first belly looking up, others on the island top. |
| `spawn shardling [n]` | Player: n Shardlings 3 blocks ahead, targeting you. Console: on a small end-stone pad at 7014 120 8 in the End. |
| `spawn sentry` | Player: an Archive Sentry 3 blocks ahead (no lock id/key). Console: on the test pad. |
| `wake` | Player: wake the grove at the looked-at block (no chance roll, no cooldown). |
| `inspect` | In the End also: biome, frost intensity, underside and top of your column. Nearest Shardling or Sentry: state, HP, poise, tokens, target, bullet, home. |
| `selftest` | Console-safe. Builds a pad at x=7014 in the End and paints it forest. Tests shard drop, Silk Touch and Fortune, forest-chunk painting (frost may repaint the cells under a belly), a frozen island near -70000 70000 (frost biome under the belly, the top's own biome, crust on the underside), Shardling spawn, passenger, brain, parry, shatter and despawn. Steps the sentry with a simulated clock to test vanilla-bullet cancel, the 20t telegraph, one bolt, reflect, poise, exposed damage, stagger, the teleport clamp and that ordinary shulkers stay vanilla. Then restores blocks and biomes, checks for orphan transients, and starts a short live phase. |
| `selftest-report` | Results of the live phase, which runs a few seconds on real ticks (the sentry fires on its own), then final cleanup checks. |
