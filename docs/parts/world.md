## Outer islands (world module)

Package `violetarchive.world` (`forest/`, `shardling/`, `sentry/`). Config: `world.forest`, `world.shardling`, `world.sentry` in `config.yml`. Ticks: 20 = 1 s.

### Amethyst forest

Past 1024 blocks from the origin, one 200-block cell in five (deterministic `ForestNoise`, seed based) is amethyst forest. While a chunk generates, the populator:

- skips the chunk if an End city stands in it or its buffer. The check samples every third column, finds its top with a 4-block stride and looks only at the 8 blocks under the top for purpur blocks/pillars/stairs/slabs, magenta stained glass or end stone bricks;
- paints the whole chunk (void and chorus columns included) with `violetarchive:amethyst_forest`, one write per 4x4x4 biome cell;
- covers top end stone with noise patches (`GroundCover`): mostly end stone, amethyst in the densest spots, a calcite rim around them that frays into scattered calcite specks; a second, independent noise lays darker rock where the island's deeper stone shows through (tuff patches flecked with smooth basalt, fraying into tuff specks) and rare obsidian specks dot open end stone (about 52 % end stone, 17 % calcite, 15 % amethyst, 16 % tuff/basalt, under 1 % obsidian). Columns under a crown that a neighbouring chunk already grew are looked through, so the ground under it is covered too;
- grows trees (`ForestGrower`, pure geometry behind a small canvas over the `LimitedRegion`). Per chunk 2-6 trees, 1-3 of them big (spires and broad trees), more where a 40-block density noise is high, so there are thick stands and clearings, plus 2-4 saplings; big trees keep 8-14 blocks apart at the trunk, so the ground under the canopies stays walkable. A 36-block grove noise weights the species, so some groves are spire fields and others broad canopies. A slower 56-block tint noise sets how much of each crown is cool cyan crystal (12-80 %), so neighbouring groves read as violet stands with cyan flecks or cyan-glass canopies with amethyst flecks. Palette rule: only crystal growth and End-stone geology (no Nether, ocean or deep-dark blocks); amethyst leads, dark stone gives value contrast, glass gives the cool second hue, and each species reads by colour as well as silhouette:
  - crystal spire (violet and white): 14-26 high, a tapering cone up to 7 wide at the foot that stays 3 wide to about half height (calcite with tuff at the base, amethyst with calcite veins and a rare pearlescent froglight in the middle, amethyst, budding amethyst and purple glass on top), sometimes leaning, an amethyst cluster on the tip, diagonal shards with clusters jutting out and 1-3 small spires (3-7 high) at its foot;
  - broad tree (dark trunk, violet/cyan crown): 12-22 high. A 2x2 deepslate trunk (9-14, some tuff and blackstone) with buttresses (a third of the trees are flared to about 4x4 for the lowest 3-4 blocks) and 4-8 blackstone/smooth-basalt roots running along the ground. 3-5 diagonal branches in two tiers, two blocks thick near the trunk, each ending in a lumpy, half-hollow crown (radius 3-4), with a bigger crown (radius 4-5.5) on top. Smooth 3D patches split each crown into amethyst (sparse purple glass, budding amethyst, crying obsidian) and cool crystal (cyan, light-blue and tinted glass) by the grove tint. About 2 % of shell blocks are lights: pearlescent froglights, a verdant one only inside cyan crystal (30 % of those). Buds hang underneath; a few end rods jut from the bark like thorns of light;
  - young tree: the step between sapling and broad tree, 9-12 high, a one-block trunk with short roots, 2-3 branches and small crowns in the same palette;
  - sapling: a short deepslate/tuff stem with a tiny crown in the grove's tint, or a crystal tuft (1-2 amethyst blocks with a cluster on top);
  - dead tree (grey/black): a bare blackstone/tuff trunk (7-13) with a smooth-basalt top, stubby blackstone/basalt branches and a few end-rod thorns; from 10 high it is 2x2 with a jagged broken top, a few buttresses and thicker branches;
  - fallen trunk: a log of deepslate, tuff and smooth basalt (6-11 long) lying on the ground next to a broken stump, buds, clusters and the odd upright end rod growing from its top; logs of 8 and more are 2x2 thick with a 2-wide stump;
- scatters undergrowth on open ground: buds and clusters, a few knee-high crystal tufts and a rare end rod.

The biome (`amethyst_forest.json`) no longer washes everything lavender: fog `#24262C` (dark, nearly neutral grey; under night vision the client brightens fog to its hue, so a saturated fog turns into a lavender wall) from 36 to 120 blocks, sky light `#E2E6F0` (near-neutral cool white instead of lavender), ambient light `#28323A` (cool shadows against violet highlights), block light tint `#FFF1E0`. Ambient particles stay client-side and free for the server: end rod motes, violet dust and a smaller share of cyan dust.

Every crystal is placed against a solid block. Trees keep apart by species footprint, skip void edges and spots where a neighbouring chunk's tree already stands at head height (within 2 blocks, 3 for big trees), and leave walkable gaps. Wide trunks grow out of one-block bumps and fill dips of up to three blocks under their foot; a trunk column over the void does not fit. Region fitting: Paper's `LimitedRegion` reaches 16 blocks (`getBuffer()`) around the chunk at full world height, and every species has a full-size reach (broad and fallen 15, spire 12, young 9, dead 7, sapling 3) and a 32-block height allowance; a tree is only planted on a spot where that whole box is inside the region, so in the real game every spot in the chunk fits and big trees are never shrunk at the edge. Each tree is still planned in full first: if a block would fall outside (smaller regions in tests) or a trunk column does not fit, it is planned again smaller (spires, dead trees and logs at 80 % and 62 %, broad trees at 85 % and then as a young tree), then as a sapling, otherwise skipped, so nothing is cut off. Columns under a neighbouring chunk's tree are looked through up to 40 blocks down for the ground cover. Everything comes from the chunk's `Random` and the seed. `ForestPreview` (test scope) grows a 5x5-chunk island in memory and renders isometric PNGs to check the look without a server (`_species` shows every kind, `_big` the spire and broad rows larger).

It runs on world-generation threads and only touches the `LimitedRegion`. Chunks that are already saved are never changed.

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
`world.shardling`: `wake-chance`, `wake-cooldown-ticks`, `wake-radius`, `hum-ticks`, `min-count`, `max-count`, `health`, `damage`, `windup-ticks` (>= 12), `lock-ticks` (>= 5), `active-ticks`, `recovery-ticks` (>= 15), `lunge-range`, `lunge-speed`, `chase-speed`, `circle-min`, `circle-max`, `max-lunging`, `telegraph-gap-ticks` (>= 10), `poise`, `poise-regen-delay`, `poise-regen`, `stagger-ticks`, `shard-drop-chance`, `leash-radius`, `leash-seconds`.
`world.sentry`: `range`, `telegraph-ticks` (>= 20), `lock-ticks` (>= 5), `window-ticks`, `cooldown-ticks`, `levitation-ticks`, `poise`, `poise-regen-delay`, `poise-regen`, `stagger-ticks`, `reflect-poise`, `reflect-damage`, `exposed-ticks`, `exposed-multiplier`, `teleport-radius`.
A value that is out of range logs a warning and the default is used.

Lang: `entity.violetarchive.shardling` (the Shardling's hidden name, used in death messages).

### Debug: `/violetarchive world ...` (permission `violetarchive.debug`)

| Subcommand | Purpose |
|---|---|
| `locate forest` | Nearest forest chunk (deterministic, no chunk loading). |
| `tp forest` | Player: loads candidate forest chunks async and teleports onto the first with ground. |
| `spawn shardling [n]` | Player: n Shardlings 3 blocks ahead, targeting you. Console: on a small end-stone pad at 7014 120 8 in the End. |
| `spawn sentry` | Player: an Archive Sentry 3 blocks ahead (no lock id/key). Console: on the test pad. |
| `wake` | Player: wake the grove at the looked-at block (no chance roll, no cooldown). |
| `inspect` | Nearest Shardling or Sentry: state, HP, poise, tokens, target, bullet, home. |
| `selftest` | Console-safe. Builds a pad at x=7014 in the End and paints it forest. Tests shard drop, Silk Touch and Fortune, forest-chunk painting, Shardling spawn, passenger, brain, parry, shatter and despawn. Steps the sentry with a simulated clock to test vanilla-bullet cancel, the 20t telegraph, one bolt, reflect, poise, exposed damage, stagger, the teleport clamp and that ordinary shulkers stay vanilla. Then restores blocks and biomes, checks for orphan transients, and starts a short live phase. |
| `selftest-report` | Results of the live phase, which runs a few seconds on real ticks (the sentry fires on its own), then final cleanup checks. |
