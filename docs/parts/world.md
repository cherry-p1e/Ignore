## Outer islands (world module)

Package `violetarchive.world` (`forest/`, `frost/`, `shardling/`, `sentry/`). Config: `world.forest`, `world.frost`, `world.shardling`, `world.sentry` in `config.yml`. Ticks: 20 = 1 s.

### Amethyst forest

Past 1024 blocks from the origin, one 200-block cell in five (deterministic `ForestNoise`, seed based) is amethyst forest. While a chunk generates, the populator:

- skips the chunk if an End city stands in it or its buffer. The check samples every third column, finds its top with a 4-block stride and looks only at the 8 blocks under the top for purpur blocks/pillars/stairs/slabs, magenta stained glass or end stone bricks;
- paints the whole chunk (void and chorus columns included) with `violetarchive:amethyst_forest`, one write per 4x4x4 biome cell;
- clears vanilla chorus plants from the forest, whole: every chorus plant reaching into the chunk or 12 blocks around it is flood-filled and turned to air if all of it lies inside the region and its roots stand in forest chunks; a plant rooted outside the forest, or one the region cannot see entirely, is left as it is, so no part of a plant floats;
- keeps the floor calm (`GroundCover`): end stone, with one accent only, amethyst, in rare large patches (a 10-block noise plus a quarter of 4-block detail above 0.81, about 3 % of the ground, no single-block specks); most amethyst on the floor is the shed under crowns (below);
- grows trees (`ForestGrower` places them, `TreeShape` shapes them, `ForestLayout` says where; pure code behind a small canvas over the `LimitedRegion`).

Design rules (from the v5 redesign; the earlier forest mixed 4-5 materials block by block, stuck crystals out everywhere and crowded the crowns, so nothing read as a tree): shape first, materials last; at most three materials per tree, assigned per role and never per block (structure, mass, accent); variety between trees (species, size, lean), not inside one tree; air between trees.

Where trees stand (`ForestLayout`, per world position, so chunks agree whatever order they generate in): 10-block cells, at most one tree per cell at a jittered spot from `hash(seed, cell)`. A 56-block density noise thins cells into clearings (keep chance 0.1 + 0.9 x ramp of the noise from 0.2 to 0.5). A 44-block grove noise above 0.62 makes a spire grove (spires 90 %, a hero spire in 12 %, the rest dead trees); elsewhere a canopy grove (hero broad 8 %, broad 62 %, young 22 %, dead 9 %, fallen logs 7 %). Every candidate has a priority (heroes +1, broad trees and spires +0.5) and is rejected if a higher-priority candidate within two cells stands closer than the sum of both crown radii minus one (broad 8, hero broad 10, spire 6, hero spire 7, young 5, fallen 5, dead 3), so crowns keep 1-3 air apart and rarely touch. In the offline preview about 15-25 % of the ground lies under crowns. A tree is grown by the chunk its spot lies in, on that column's ground (end stone or a shed block with air above), not at a void edge and only if the two blocks above are free.

Species (`TreeShape`), each a distinct silhouette:
  - broad crystal tree (umbrella), 15-21 high (heroes 19-22): deepslate trunk and limbs, amethyst crown. A 2x2 trunk (swept sphere radius 1.05) with a flared foot (radius 1.75 over the lowest two blocks) and 3-4 short roots diving into the ground, a lean of 0.05-0.12 blocks per block; the bole is 50-58 % of the height. 2-4 primaries (3 usually, heroes 4) leave it at staggered heights (42-62 % of the height) a golden angle (137.5 degrees) apart, pitched 25-55 degrees, 0.36-0.46 of the height long (at most 7.5), thick near the trunk; each ends in a binary split into two children 30-48 degrees apart, 0.45-0.6 of its length. Every new limb must stay 2.5 blocks (children 1.5) from every other limb but its parent, otherwise it turns or is dropped. A leader carries the top lobe. One flattened clump (radius about 3.6, heroes 3.9, 0.62-0.75 as high as wide, flatter underneath, boundary wobbled by a 6-block noise, 30 % of the outermost cells dropped) sits one block above each tip, so siblings merge into 2-4 lobes with sky between them;
  - crystal spire, 15-22 high (heroes 23-26), in its own groves: one faceted prism (octagonal section, radius 1.5-2.2, constant to 68 % of its length, then a pointed termination) tilted 3-9 degrees, with a radial fan of 2-4 satellite prisms leaning 14-28 degrees away from it (0.4-0.65 of its length), a cluster on every tip, a calcite ring where it breaks out of the ground and two budding amethyst on upper faces;
  - young tree, 9-12 high: a one-block deepslate trunk with a slight lean, two limbs and a leader, three small lobes (radius 2.1-2.6);
  - dead tree, 9-14 high: bare blackstone, 2x2 below 60 % from 12 high, 2-3 bare limbs at staggered heights, the longer ones forking once, a cluster or an end rod on each tip;
  - fallen log: a deepslate stump and a log lying beside it (7-12 long, 2x2 from 10), clusters every four blocks on top.

Rasterising: thick parts are swept spheres; one-block limbs are walked 6-connected (each step along the axis with the largest remaining distance), so limbs never hang on edge contacts; deepslate keeps its grain along the limb (axis from the step direction). Cleanup on the in-memory shape: crown cells with five or more open faces are removed, open cells with four or more crown faces filled, then everything not connected to the base is dropped.

Materials by role: structure deepslate (dead trees blackstone, a spire's foot calcite), mass amethyst (budding amethyst looks the same and is kept for the Shardling wake and harvest: up to three on lower crown tops, two on a spire), accents on at most about 5 % of the crown's top faces: clusters on the highest top faces at least four blocks apart, one pearlescent froglight under the core of the two biggest lobes of a broad tree (seen from below), end rods on dead limbs. Under each broad and young crown the end stone turns to amethyst (the shed) in 4-block noise patches, densest under the middle of each lobe, like petals under a cherry tree; this goes through a canvas call that only ever replaces plain end stone. A few crystals (buds and clusters, 3-5 around a broad trunk, 1-2 around a young one, 2-4 around a spire) lie on the ground at the foot, at least three blocks apart. The crystal undergrowth (below) grows in drifts at tree feet; there is none on open ground. No glass, tuff, basalt, obsidian or verdant froglight any more.


Crystal undergrowth (`Undergrowth`, stage 1 of filling the forest floor). Each standing broad, spire or young tree gets one drift, laid by the chunk that grows the tree right after all of that chunk's trees are committed (so a drift never takes a block a sibling tree needs); dead trees and fallen logs stay bare. Distances are measured from the tree's footprint at y = 1 (trunk, flare, roots, a spire's calcite ring). The drift reaches 6 blocks from a broad foot (heroes 7), 5.5 from a spire (heroes 6.5), 3.5 from a young tree, plus up to 3 more (young 2) by how open the spot is (1 - `ForestLayout.presence`, the clearing ramp): a tree at a clearing's rim pushes a tongue of growth out into the light. The tongue points down the presence slope (toward the clearing), or a direction from the tree's hash where the slope is flat; half the trees get a second, 60 % tongue 100-160 degrees off. Off the tongue axis the reach shrinks (cos^3, down to 20 % behind the trunk), so a drift is a lopsided collar plus a tongue, never an even ring. Per column the chance is (1 - t)^0.9 x 0.85 x `undergrowth` x (0.3 + 0.7 x tongue) x a 4-block rag noise (0.55-1.45), t being the share of the reach. Accepted columns are placed nearest first; size by t (jittered +-0.12): below 0.16 a shrub, below 0.42 a bush, else a tuft. Pieces (all only into air):
- shrub: a 1-high block (half are 2 high) with a medium bud on top (small on a tall one), a bud on its outer face, and a low block beside it along the trunk's curve;
- bush: one block with a bud on top (medium 60 %), sometimes a bud on its outer face;
- tuft: one bud on the ground (medium 45 %, else small).
Blocks: amethyst; a spire's bushes and shrub side blocks are calcite, like its base ring; at most three blocks per piece. Only small and medium buds: no cluster, large bud or budding amethyst, so the undergrowth drops no shards and cannot wake Shardlings (see the balance note under Shards). Shrubs and bushes keep a free column around them, tufts may gather into patches. A piece stands only on ground blocks (end stone, the shed, calcite) at most two above the tree's spot, with three blocks of air above and solid neighbours (no void edge), and never within 6.5 blocks of another broad tree or spire spot, 3.5-4 of a young or dead one, or on a fallen log's strip, whether or not that tree has grown yet. Offline about 8 pieces per tree, 1-3.5 % of the ground columns. `world.forest.undergrowth` (default 1, 0 = none, up to 2) scales it; generation only. `UndergrowthTest` checks the falloff from the trunk, shrubs nearer than tufts, the lopsided shape, the share cap, that every piece belongs to a tree, the palette, support and facing, determinism, the off switch and void edges.

The biome (`amethyst_forest.json`) no longer washes everything lavender: fog `#24262C` (dark, nearly neutral grey; under night vision the client brightens fog to its hue, so a saturated fog turns into a lavender wall) from 36 to 120 blocks, sky light `#E2E6F0` (near-neutral cool white instead of lavender), ambient light `#28323A` (cool shadows against violet highlights), block light tint `#FFF1E0`. Ambient particles stay client-side and free for the server: end rod motes, violet dust and a smaller share of cyan dust.

Every crystal is placed against a solid block, and every tree only fills air. Region fitting: Paper's `LimitedRegion` reaches 16 blocks (`getBuffer()`) around the chunk at full world height; the largest trees reach about 13 blocks from their spot. Each tree is planned in full first: if a block would fall outside (smaller regions in tests), it is planned again at 85 % and 70 % size, otherwise skipped, so nothing is cut off. Its lowest layer stands on the ground (dips of up to three blocks are filled with the same block, bumps are grown through), and before writing, any planned block not connected to something solid (a limb cut by a neighbour) is dropped, then any crystal that lost its support. Everything comes from the seed and the cell, not from the chunk's `Random`. `ForestPreview` (test scope) grows an 8x8-chunk island in memory and renders isometric PNGs (`_species` shows every kind, `_big` the broad and spire rows, heroes included). `ForestGrowerTest` checks the region and air rules, heights, at most three materials per tree with few accents, umbrella shape (trunk shows, crown wider than tall, limbs at several heights, wood one 6-connected piece, nothing floats), chorus clearing and chunk-order independence; `GroundCoverTest` the calm floor, `UndergrowthTest` the drifts. The shapes were prototyped first in Python with the building toolkit (one placeholder material, then materials, squint test).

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

Balance: the crystal undergrowth uses only small and medium buds, amethyst blocks and calcite. Those give no shard here, are not a Shardling trigger (only clusters and budding amethyst wake a grove) and do not grow (no budding amethyst beside them), so a fuller floor adds no farm. They do count as crystals a woken grove hums from and Shardlings climb out of, which changes only where an ambush comes from, never how often.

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

`world.forest`: `cluster-shard-chance`, `large-bud-shard-chance`, `fortune-extra-chance`, `max-fortune`, `undergrowth` (0-2, generation only).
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
