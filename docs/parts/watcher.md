## Purpur Watcher (boss)

Code: `src/main/java/violetarchive/boss/`. The structure module arms the library
shulker (PDC `violetarchive:watcher` + `lock_id`), sets its health and adds the
key and shard drops. The boss module adds the behaviour below.

### Discovery and cost

- A watcher is registered when its entities load (`EntitiesLoadEvent`), when
  the plugin enables (every loaded shulker is scanned), and when a player
  comes within 32 blocks (checked once a second).
- On registration the vanilla shulker attack goal and peek goal are removed.
  Watcher shulker bullets are also cancelled in `ProjectileLaunchEvent`.
  Teleports are cancelled in `EntityTeleportEvent`. The watcher's seat block
  is never touched.
- One shared timer ticks only **active** watchers. A watcher with no player
  within 32 blocks, full health, phase one and nothing lifted goes dormant.
  Its orbit shards are removed and the bar is hidden.
- Every loaded watcher is registered in `combat.StaggerHub`, so a Watcher's
  Blade parry or a reflected bullet can stagger it.

### Enemy card as implemented

```
Base: Shulker (attached, never teleports, no vanilla bullets). HP: structure module.
Look: purple shell, 4 orbiting amethyst-shard item displays. The shell is shut
      during wind-ups, half open after a hurl or wave, wide open after the slam
      and when staggered.
| Attack | Shape | Telegraph | Dmg | Shield | Window | Safe zone |
| Hurl (P1: 1 block; P2: up to 3, released 10t apart) | straight line to an aim point locked 6t before release, 0.5 b/t, max 24 blocks, stops on solid blocks | an orbit shard flies to a plain block; the block rises 1.2 and shakes for 20t, white dust, rising chime; last 6t: white aim line + high ring | 5 | yes | 25t RECOVERY, shell half open | step sideways |
| Resonant Slam (a target within 5 blocks for 60t, or nothing else possible up close) | circle r=4 around the seat | shell shut, red glass marker grows 30t, red dust ring, low hum at start and halfway | 7 + knockback 0.9 | no (shield knocked down) | 50t EXPOSED, x1.5 damage | step outside r=4 |
| Prism Wave (phase two) | ring expanding along the ground at 0.35 b/t to r=10, band 0.6 wide, 0.6 high | 25t rising chime, shards sink and line up round the seat, purple ring at its feet | 4 | no | 30t RECOVERY | jump over the ring |
Poise 100; regen after 80t at 2/t. Player melee and player projectiles drain
poise via Poise.poiseDamageFor (axe 30, crit 25+, sword 15, arrow 5...).
Shattering a lifted block = 25. StaggerHub parry = guaranteed stagger.
Stagger 60t: unreleased lifted blocks drop back, shell wide open, x1.75 damage,
one orbit shard falls to the ground (it comes back on reset).
Phase 2 at 50% health: 40t PHASE_SHIFT, invulnerable, push-back (no damage) at
the start and a weaker one with the shell/amethyst burst halfway, bar PURPLE ->
PINK, then Prism Wave is in the pool and Hurl throws up to 3 blocks.
Leash: no player within 40 blocks for 600t -> full heal, phase one, blocks back,
shards regrow, bar hidden, watcher goes dormant.
Death: shards collapse into the shell, end-rod/amethyst burst and sound, all
lifted blocks restored, bar hidden, StaggerHub entry removed.
```

Attack choice (`AttackPicker`): slam when a target has stayed within 5 blocks
for 60 ticks; otherwise hurl when a block can be lifted and the target is within
20 blocks; in phase two the wave competes with the hurl (40% wave) when the
target is within 10 blocks; slam as a fallback up close. No attack is chosen
a third time in a row. If that leaves nothing, the watcher pauses for twice the
rest time and its history is cleared. There are 30 ticks of rest between
attacks and 40 ticks before the first attack after waking.

Shatter: each lifted block carries an `Interaction` hitbox (1.1 x 1.1). A
player's melee swing at it (`PrePlayerAttackEntityEvent`, cancelled) or any
arrow/trident not shot by the watcher passing within 0.7 blocks of its centre
shatters it. The block goes back in its hole, amethyst chime + end rod, and the
watcher loses 25 poise.

Thrown blocks deal damage through `CombatDamage.hitFrom` from the block's
position, so a raised shield facing it blocks the hit. The hit test sweeps the
block (half size 0.45) along its step against each target's bounding box.

### No griefing

- Liftable: config whitelist (default end stone, end stone bricks, purpur
  block/pillar, stone bricks + cracked/mossy, cobblestone, calcite, amethyst
  block). Entries that are block entities, falling blocks or not full opaque
  blocks are refused at load with a warning.
- A block is lifted only if it is within 6 blocks of the watcher and at least
  2 away. It must not be the watcher's own block or its seat, must not be a
  block entity, and must not already be lifted or journaled. The block above
  must be air, every other neighbour must be air or a full solid block, and no
  hanging entity may be on it.
- Journal: before a block leaves its hole, its exact BlockData string is
  stored in the chunk PDC (`violetarchive:wlift_<x>_<y>_<z>`). The entry is
  removed when the block is restored. On `ChunkLoadEvent` (one tick later) and
  on enable, journaled holes are restored. Holes a live watcher still holds
  are skipped. If the hole is air, the block goes back. If something filled
  the hole, the block drops as an item.
- All lifted blocks are restored on leash, death, stagger/interrupt (unreleased
  ones), entity unload, chunk unload (holes in that chunk) and plugin disable.

### Config (`watcher:` in config.yml)

`activation-radius` 32, `bar-radius` 32, `first-attack-delay` 40,
`rest-ticks` 30, `stagger-ticks` 60, `exposed-multiplier` 1.5,
`stagger-multiplier` 1.75, `phase-two-fraction` 0.5, `phase-shift-ticks` 40,
`phase-shift-push` 1.2, `phase-shift-push-radius` 8, `leash-radius` 40,
`leash-ticks` 600;
`poise.max` 100, `poise.regen-delay` 80, `poise.regen-per-tick` 2,
`poise.shatter` 25;
`hurl.windup-ticks` 20 (min 12), `hurl.aim-lock-ticks` 6 (min 5),
`hurl.recovery-ticks` 25, `hurl.volley-gap-ticks` 10,
`hurl.max-blocks-phase-two` 3, `hurl.damage` 5, `hurl.speed` 0.5 (max 0.6),
`hurl.max-range` 24, `hurl.lift-radius` 6, `hurl.min-lift-distance` 2,
`hurl.target-range` 20, `hurl.hit-margin` 0.45,
`hurl.arrow-shatter-distance` 0.7, `hurl.rise-height` 1.2;
`slam.trigger-radius` 5, `slam.trigger-ticks` 60, `slam.radius` 4,
`slam.windup-ticks` 30 (min 20), `slam.exposed-ticks` 50, `slam.damage` 7,
`slam.knockback` 0.9;
`wave.windup-ticks` 25 (min 20), `wave.recovery-ticks` 30, `wave.damage` 4,
`wave.speed` 0.35, `wave.max-radius` 10, `wave.band-width` 0.6,
`wave.height` 0.6, `wave.chance` 0.4;
`liftable` (list of block names).
A missing key uses the default silently; a value that is not a number or out of range logs a warning and uses
the default.

Lang key: `entity.violetarchive.purpur_watcher` is the boss-bar name, with the
fallback "Purpur Watcher".

### Debug (`/violetarchive watcher ...`, permission `violetarchive.debug`)

- `spawn`: when a player runs it, builds an 11x11 end-stone-brick pad 7 blocks
  in front of the player, with a few purpur and calcite blocks. When the
  console runs it, the pad is at End 6200 70 6200. Either way it spawns a
  marked watcher (80 HP, a debug value) and wakes it.
- `trigger hurl|slam|wave|stagger|phase`: forces one of these on the nearest
  watcher. `wave` also works in phase one. Attacks are refused during the
  phase shift.
- `inspect`: shows the nearest watcher's state, phase, health, poise, lifted
  count, journal entries in the 3x3 chunks around it, recent attacks, leash
  timer, fallen shards and target count.
- `reset`: runs the leash reset now.
- `selftest`: console-friendly. Builds an obsidian arena at End 6000 70 6000
  with one purpur pillar (axis=x), a chest and a barrel. Spawns a marked
  watcher with test targets: unaware zombies and a floating armor stand. Then
  it drives the brain tick by tick and checks every rule. A short live run on
  the real timer follows, then a kill.
- `selftest-report`: one PASS/FAIL line per check. While the test still runs,
  the last line is `SELFTEST PENDING`.
