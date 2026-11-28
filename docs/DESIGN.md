# Violet Archive 2.0 — design

Server-side Purpur/Paper 26.3 plugin, vanilla client, no resource pack. Theme: an
order of archivists once kept knowledge on the outer End islands. Their libraries
and towers are sealed with amethyst seals and guarded by bound shulkers. Amethyst
"resonates": it is their magic, their ammunition and their lock.

Hard rules (all modules): no player commands; no plugin chat to players (action
bar only when a failure would otherwise be unclear, via `Signals.hint`); windows
only from in-world objects; every action has sound + particles on success and
failure; Paper API only (no NMS/reflection/packets); state in PDC; every visual
entity goes through `core.Transients.tag` (non-persistent, swept on load/disable);
custom-block removal paths handled; balance numbers in `config.yml` read through
`core.Settings`; enemies follow the action-RPG rules below.

## Architecture

```
violetarchive
  VioletArchivePlugin   wires modules; owns Settings, Translations, Transients
  Keys                  shared PDC keys (cross-module contracts only)
  core/                 ArchiveModule, Settings, Transients
  fx/Signals            the one signal glossary (see below)
  combat/               CombatDamage, Poise, GroundMarker, EncounterBar, StaggerHub
  bootstrap/            datapack discovery + enchantment registration
  debug/DebugRoot       /violetarchive <module> ... (op only, violetarchive.debug)
  item/    ItemModule       blade, resonant shard, recipes, enchant behaviour, names
  enchant/                  Ration, Anima, Vindicta (owned by ItemModule)
  structure/ StructureModule arming, seals, keys, loot, generate_pack.py data
  boss/    WatcherModule    the Purpur Watcher boss
  world/   WorldModule      amethyst forest, Resonant Shards, Shardlings, Archive Sentry
```

Cross-module contracts (do not change without updating every user):

| Contract | Producer | Consumer |
|---|---|---|
| Shulker PDC `watcher`/`sentry` BYTE + `lock_id` STRING | structure (arming) | boss, world |
| Chest PDC `lock_id` + vanilla lock component | structure | structure |
| `ArchiveItems.key(UUID)`, `lockTemplate`, `blade()`, `resonantShard(n)`, `is*` | item | all |
| Guard death drops the matching key | structure (`EntityDeathEvent`) | — |
| `StaggerHub.register(enemy, handler)` | boss, world (enemies) | item (blade parry, reflected bullets) |
| `Transients.tag(entity)` for every display/interaction | all | core |
| lang keys `item.violetarchive.*`, `entity.violetarchive.*` in `lang/*.json` | each module adds its own | Translations |

## Signal glossary (`fx.Signals`)

white/gray dust + crit on a wind-up = blockable · red dust / red glass marker =
unblockable, leave the shape · purple dust + reverse portal = archive magic,
projectile, teleport · green = healing · block dust underfoot = ground hit · low
beacon hum = heavy hit · amethyst "hit" click = normal hit · high amethyst ring =
projectile about to fly · rising chime = charge (higher = sooner) · amethyst
chime + end rod = success · extinguish + smoke = refused.

## Progression loop

1. Explore outer islands → find a **library** (Purpur Watcher in the yard, vault
   chest sealed) or a **tower** (Archive Sentry on the roof, chest sealed) or an
   **amethyst forest**.
2. Lectern books in the library hint at the Watcher, the seal and the shards.
3. Forest: breaking amethyst clusters yields **Resonant Shards**; disturbing a
   geode can wake **Shardlings** (swarm).
4. Picking up a Resonant Shard unlocks the recipes for the **Ration** and
   **Anima** enchanted books (recipe-book toast, vanilla discovery).
5. Beating a guard drops its **Archive Key** (never lost: it returns from the
   void, does not burn or despawn). The key hums faster near its seal.
6. Opening the seal with the key breaks it for good (key is spent), giving the
   **Watcher's Blade** (vault) and archive books. Vindicta stays loot-only.
7. The Watcher's Blade can block like a shield; a perfect parry staggers custom
   enemies and reflects shulker bullets.

## Enemy rules (from the combat appendix)

Telegraph ≥ 10–12 ticks (heavy ≥ 20–30), facing/aim locks ≥ 5 ticks before the
active frame, punish window after attacks (light ≥ 15, heavy 30–40 ticks), poise
with delayed regen and a readable stagger, at most 2 melee attackers / 1
projectile per player at a time, every attack uses the glossary, nothing homes
faster than a sprinting player, no attack from behind without sound.

### Enemy card: Purpur Watcher (boss, library yard)

```
Base: Shulker (attached, never teleports; vanilla bullet cancelled)  HP 80 (config)
Look: purple shell, 4 orbiting amethyst shards = its ammunition; when the shell
      gapes after an attack it is exposed. Weakness: lifted blocks can be shattered.
Question: can you read a telekinetic thrower and punish when it opens up?
Answers: skill: sidestep straight throws, shatter lifted blocks (melee/arrow),
         leave the red ring, hit during "exposed"; preparation: shield, bow,
         Watcher's Blade parry (second visit), Slow Falling is not needed.
| Attack | Shape | Telegraph | Dmg | Shield | Window | Safe zone |
| Hurl (P1: 1 block, P2: up to 3 staggered 10t) | straight line to aim point locked 6t before release | shard flies to a plain block; block rises & shakes 20t, white dust, rising chime; white aim line last 6t | 5 | yes | 25t shell half-open | step sideways |
| Resonant Slam (player within 5 blocks for 3 s) | circle r=4 | red glass marker grows 30t + low hum, shell shut | 7 + knockback | no | 50t EXPOSED (shell open, ×1.5 dmg) | step outside r=4 |
| Prism Wave (P2 only) | expanding ground ring, height 0.6 | 25t rising tone, shards align, purple ring at feet | 4 | no | 30t | jump over the ring |
Poise 100, regen after 80t at 2/t. Shatter = 25, axe/crit as Poise.poiseDamageFor;
parry/reflect = guaranteed. Stagger 60t: shell wide open, ×1.75 dmg, one orbit shard falls.
Phase 2 at 50%: 40t invulnerable transition, push-back wave (no dmg), bar PURPLE→PINK, Prism Wave unlocked.
Leash: no player within 40 blocks for 30 s → full heal, phase 1, blocks restored.
Loot: archive key (structure module) + 2–3 Resonant Shards.
No griefing: only plain whitelisted non-tile blocks are lifted; exact BlockData is
restored; a filled hole drops the block as an item; lifted blocks are journaled in
chunk PDC so a crash restores them on next load.
```

### Enemy card: Archive Sentry (elite, tower roof)

```
Base: Shulker. Look: purple shell; a purple aim line betrays every shot.
Question: do you use cover and timing against a sniper?
Answers: skill: break line of sight, hit its bullet back (reflect), climb fast;
         preparation: shield, Watcher's Blade (parry reflects), milk/slow falling.
| Bolt | homing shulker bullet (vanilla speed), max 1 in air | 20t: shell opens, purple aim line, high ring | vanilla + levitation 60t | yes | 30t | cover |
Reflect: hitting its bullet sends it back at the sentry → 40 poise + forced open shell.
Poise 60. Stagger 60t (shell open, ×1.5 dmg). Teleport limited to 10 blocks from home (PDC).
Loot: archive key + 1 Resonant Shard.
```

### Enemy card: Shardling (swarm, amethyst forest)

```
Base: Endermite (goal mob) wearing an amethyst-cluster ItemDisplay passenger, 6 HP.
Wakes when a player breaks an amethyst cluster/budding amethyst in the forest
(chance), after 20t of nearby clusters humming + purple dust (ambush with a tell).
| Lunge | short dash along locked line | 12t crouch: shard glows white, click | 2 | yes | 20t | sidestep/block |
Tokens: ≤2 lunging per player, ≥10t between telegraphs; others circle at 3–5 blocks.
Weakness: axes shatter it in one hit. Loot: 0–1 Resonant Shard.
```

## Items

- **Resonant Shard** — paper base, amethyst model, glint, uncommon. Cancelled in
  any vanilla crafting recipe.
- **Ration book** (shapeless): book + 2 Resonant Shards + golden carrot.
- **Anima book** (shapeless): book + 2 Resonant Shards + ender pearl.
- **Watcher's Blade** — diamond sword with `BLOCKS_ATTACKS`; perfect parry window
  6 ticks after raising; parry cancels the hit, staggers registered enemies,
  reflects shulker bullets; 30-tick cooldown after a parry.
- Archive enchanted books (Vindicta, Ration, Anima) float briefly when dropped.

## Seals

Sealed chest: cannot be mined (refuse fx), blast-proof, hoppers cannot pull from
it, faint amethyst particles while a player is near. Matching key in either hand
opens it once: seal shatters (sound + shards), lock and `lock_id` removed, key
consumed. Wrong key / no key keeps the vanilla "locked" denial.
