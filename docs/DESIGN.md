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
  bound/   BoundModule      the Bound: Archive Custodian, Archive Scribe, Pages
  world/   WorldModule      amethyst forest, frozen underside, Resonant Shards, Shardlings, Archive Sentry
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
   Under some islands lies the **frozen underside** (an inverted biome: frost
   crust, hanging ice spikes, lantern fungi; see `docs/parts/world.md`). It is
   scenery and a place to explore by bridge or elytra, with no mechanic of its own.
2. Lectern books in the library hint at the Watcher, the seal and the shards.
3. Forest: breaking amethyst clusters yields **Resonant Shards**; disturbing a
   geode can wake **Shardlings** (swarm).
4. Picking up a Resonant Shard unlocks the recipes for the **Ration** and
   **Anima** enchanted books (recipe-book toast, vanilla discovery).
5. Beating a guard drops its **Archive Key** (never lost: it returns from the
   void, does not burn or despawn). The key chimes higher the closer it is to its seal.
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
Base: Endermite (goal mob) wearing an amethyst-cluster BlockDisplay passenger, 6 HP.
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

---

# 2.1 — enemies and buildings rebuilt around the combat rules

## Faction: the Bound

The archivists bound servants to their buildings. All Bound share the signal
glossary, the attack-token coordinator (`combat.TokenCoordinator`, moved from
`world/`) and the rule "first meet a new type alone, then in a pair, then mixed".

| Enemy | Archetype | Where | Base mob |
|---|---|---|---|
| Purpur Watcher | boss, telekinetic turret | library courtyard (arena) | Shulker |
| Archive Custodian | heavy knight / shield-bearer | tower floor 1 (alone), library hall (pair) | Zombie |
| Archive Scribe | caster / summoner, priority target | library hall (behind the Custodians), tower floor 3 | Evoker (vanilla spells removed) |
| Page | swarm minion, dies with its Scribe | summoned | Vex (invisible) + paper ItemDisplay |
| Archive Sentry | sniper elite | tower roof | Shulker |
| Shardling | swarm ambusher | amethyst forest | Endermite |

### Spawn contract

Buildings carry their Bound as template entities with
`BukkitValues {"violetarchive:enemy": "<id>"}` (`custodian`, `scribe`) and
`PersistenceRequired`. The enemy module "dresses" any mob carrying that key
(equipment, attributes, brain) on `EntitiesLoadEvent` / `EntityAddToWorldEvent`
and marks it `violetarchive:dressed`. Brains are not saved, so a reload re-installs
them. Bound never despawn and never wander more than 16 blocks from their
`violetarchive:home` (set on first dress if missing).

### Enemy card: Archive Custodian (heavy, shield-bearer)

```
Base: Zombie, SCALE 1.1, 40 HP, armour = violet-dyed leather with amethyst trims,
      purple-banner shield (off hand), iron axe. Name "Archive Custodian".
Look/weakness: the shield covers only its front; the axe sticks in the floor after a cleave.
Question: can you get around a defence, and are you patient?
Answers: skill: flank, wait for the cleave and punish; preparation: axe (poise),
         Watcher's Blade parry, Knockback.
Guard: while not attacking, hits from the front 100° are blocked (clang + crit sparks,
       no damage, poise -5); axe hits on the guard deal full poise.
| Attack | Shape | Telegraph | Dmg | Shield? | Window | Safe |
| Shield Bash | short lunge, hits a 2.5 x 1.2 line | 12t: shield up, white dust, click | 4 + knockback | yes | 15t | step aside |
| Sweep | 120° arc r=3 (answer to circling) | 18t: axe drawn back, white dust, click | 5 | yes | 20t | step back |
| Overhead Cleave | line 3.5 long, 1 wide, facing locked 6t before | 24t: shield lowered, red dust at the axe, low hum | 8, breaks shields | no | 35t axe stuck (block dust) | step sideways |
Super armour during the Cleave wind-up (no knockback). Poise 70, regen after 80t.
Stagger 50t: guard down, x1.5 damage.
Rage at 40% HP: roar, soul-fire particles at the head, SCALE +0.1; Cleave becomes a
two-hit combo (second cleave has its own 16t wind-up, branch shown by the shield staying low);
after the combo 40t "winded" window (heavy breath particles).
Group: melee token; with a Scribe it stays between player and Scribe.
Loot: iron nuggets/ingot, 30% Resonant Shard, 8% Custodian's Aegis (shield that knocks
      attackers back on a block; lore tells how the Custodians held the doors).
```

### Enemy card: Archive Scribe (caster, summoner)

```
Base: Evoker with vanilla spell/attack goals removed, 24 HP, holds a book.
Keeps 8-12 blocks away; retreats at most 2 steps, then fights helplessly up close.
Question: can you see who matters and push through to it?
Answers: skill: rush it past the Custodians, break line of sight, hit Ink Bolts back;
         preparation: bow, Watcher's Blade parry.
| Ink Bolt | slow orb (0.35 b/t, turns ≤4°/tick), purple trail | 16t: book glows, purple dust at the hand, high ring | 4 + Slowness I 40t | yes | 20t | strafe / cover |
| Binding Script | ticking threat on one player | 40t channel: purple line to the target, rising tone; any hit on the Scribe or broken line of sight interrupts | 5 + Slowness IV 30t, unblockable | no | 40t (exhausted) | break LOS / hit it |
| Summon Pages | 2-3 Pages, max 3 alive | 30t: pages swirl around it, book page-turn sounds | — | — | 30t | kill the Scribe |
Ink Bolt can be reflected by hitting it (or a parry): it flies back and staggers the Scribe.
Poise 25. Stagger 60t. Death dissolves its Pages. Ranged token: 1 projectile per player.
Loot: book & quill or enchanted book 15%, 50% Resonant Shard.
Page: Vex, invisible, paper ItemDisplay passenger, 4 HP, 2 dmg touch with 12t white
      telegraph (it stops and flutters), uses melee tokens.
```

## Buildings 2.1

### Library (rebuilt, ~45 x 30 x 33)

Entrance → **courtyard arena** → **reading hall** → **vault**.
- Courtyard: flat 23x23 floor (end stone bricks / purpur), the Watcher on a raised
  dais in the centre, 4 cover pillars (2x2, 4 high, plain liftable blocks — the
  Watcher can throw your cover), low broken walls, end-rod and lantern light (no
  dark spots), scars of thrown stones (raw end stone, scattered amethyst) as the
  lair hint. Ceiling none.
- Reading hall: bookshelves, chiseled bookshelves, the three lore lecterns, side
  alcoves with the themed loot chests; two Custodians at the vault door and a Scribe
  on a gallery behind them (template entities, spawn contract above).
- Vault: small room, the sealed vault chest; door opens from the hall. Walled up
  into a keep with a hip roof, the tallest mass of the library.
- West wing ruined (cobwebs, broken end stone brick, chorus rooted in the floor).
- Look (2.1 building pass): end stone brick walls, purpur frame, dark slate roofs
  (steep hall gable facing the courtyard, lean-to aisles), blackstone plinth,
  amethyst accents; End materials only (docs/parts/buildings.md).

### Tower (rebuilt, ~13 x 31 x 13)

Spiral stair around a core; each floor is an encounter that teaches one thing:
floor 1: one Custodian (alone); floor 2: library floor with a themed loot chest;
floor 3: a Scribe with a Custodian; roof: the Sentry with 3-4 waist-high merlons as
cover, the sealed chest under a small canopy with a needle spire. Lit throughout.
Outside: purpur corner buttresses, string courses, a corbelled blackstone crown
with a parapet and four lantern pinnacles.
