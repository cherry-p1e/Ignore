## The Bound (bound module)

Package `violetarchive.bound`. Config: `bound` in `config.yml`. Ticks: 20 = 1 s.
The shared attack-token coordinator now lives in `violetarchive.combat.TokenCoordinator`
(moved from `world/`, behaviour unchanged; Shardlings and the Sentry use it from there).

### Spawn contract

Any `Mob` whose PDC has `violetarchive:enemy` STRING = `custodian` (must be a Zombie) or
`scribe` (must be an Evoker) is dressed when it is added to a world (`EntityAddToWorldEvent`),
when its chunk's entities load (`EntitiesLoadEvent`) and on plugin enable (scan of every
loaded world). Dressing:

- sets `violetarchive:home` INTEGER_ARRAY `[x,y,z]` to the current block if missing;
- the first time only (no `violetarchive:dressed` yet): equipment and full health;
- every time: name (translatable, hidden name tag), base attribute values (set, never stacked),
  all equipment drop chances 0, `setPersistent(true)`, `setRemoveWhenFarAway(false)`,
  no despawn in peaceful, no item pickup;
- removes every vanilla goal (`MobGoals.removeAllGoals`: movement, look, targeting and the
  Evoker's spell goals `EVOKER_ATTACK_SPELL` / `EVOKER_SUMMON_SPELL` / `EVOKER_WOLOLO_SPELL` /
  `EVOKER_CASTING_SPELL`) and installs one brain goal (`violetarchive:bound_brain`). Purpur's
  ridable `has_rider` goal cannot be removed and only runs while a player rides the mob;
- marks `violetarchive:dressed` BYTE.

Re-dressing is idempotent (one brain goal, health and equipment untouched). Brains are not
saved, so a reload or chunk load re-installs them. Zombie extras: `shouldBurnInDay false`,
no door breaking, adult (a chicken jockey's chicken is removed), `SPAWN_REINFORCEMENTS 0`,
conversion timer stopped and every `EntityTransformEvent` of a Bound or Page is cancelled
(no drowned). Evoker extras: cannot join raids, not a patrol leader, spell NONE.

Optional `violetarchive:group` STRING: a Custodian shields a Scribe of the same group
(same string, or both without one) within `custodian.escort-range` (16).

### Shared rules

- Targets: the brain chooses the nearest survival/adventure player in sight within
  `aggro-range` (16), keeps it while within `drop-range` (24), and switches to a player who hits it.
- Leash: farther than `leash-radius` (16) from home, or a target more than 4 blocks beyond
  the leash: the target is dropped and the Bound walks home (state RETURN), ignoring targets
  until it is within 3 blocks of home. Without a target it walks back to within 2 blocks.
- Mend: no player within `reset-radius` (32) for `reset-seconds` (30): health refills by
  `reset-heal-per-second` (2), poise resets; a Custodian leaves rage when full.
- Tokens: one melee coordinator for all Custodians and Pages (`melee-tokens` 2 per player,
  `telegraph-gap-ticks` 10 between two wind-ups on one player); one ranged coordinator for all
  Scribes (1 per player: one Ink Bolt in the air or one Binding Script at a time).
- Every live Custodian, Scribe and Page is registered in `combat.StaggerHub`
  (parry = guaranteed stagger; other poise hits drain poise).
- Player hits drain poise through `Poise.poiseDamageFor` (axe 30, crit 25+, sword 15, arrow 5,
  other 6). Staggered Bound take `stagger-multiplier` (1.5) damage.

### Enemy card as implemented: Archive Custodian

```
Base: Zombie, SCALE 1.1, 40 HP, knockback resistance 0.3. Violet-dyed leather (0x5B2A86) with
      amethyst Sentry trims, iron axe, purple banner shield (magenta lozenge, white roundel,
      black border) in the off hand. Name "Archive Custodian".
Guard: in IDLE / CHASE / RETURN a hit whose source (attacker or projectile position) lies in
       the front 100 degrees is cancelled: shield-block clang + anvil tick, crit sparks, poise -5.
       An axe swing on the guard deals its full poise (30 x cooldown). Guard is down while
       attacking, recovering, winded and staggered.
| Attack | Shape | Telegraph | Dmg | Shield | Window | Safe |
| Shield Bash | line 2.5 long, 1.2 wide (plus a 0.45 lunge) | 12t: arms up, white dust + crit at the shield every 3t, click at start; facing locks 5t before (second click) and a white line shows the reach | 4 + knockback 0.8 | yes | 15t | step aside |
| Sweep | 120 degree arc r=3 | 18t: white dust at the axe side, click; locks 6t before, white arc of dust | 5 | yes | 20t | step back |
| Overhead Cleave | line 3.5 long, 1 wide | 24t: shield leaves the off hand, red dust over the axe, low hum at start and halfway; locks 6t before, red line on the floor | 8, unblockable (a raised shield is knocked down) | no | 35t, axe stuck: block dust at the blade every 5t | step sideways |
Attack choice (CustodianPicker): nothing beyond 3.5 blocks (it walks in). Target holding a
shield up for 20t -> Cleave first; target circling (bearing change ~3+ deg/tick) or more than
50 degrees off its facing -> Sweep; within 2.5 in front: 50% Bash, 30% Sweep, 20% Cleave;
2.5-3 blocks: Sweep or Cleave; 3-3.5: Cleave. No attack a third time in a row.
Facing: tracks the target during the pose, then the yaw is frozen for the last lock ticks and
the active frame tests the shape along the frozen yaw (setRotation every step, no lookAt).
Active frame 3t, one hit test.
Super armour: Cleave wind-up and blow cancel EntityKnockbackEvent; a poise break during it
waits until the blow is done.
Poise 70, regen after 80t at 1/t. Stagger 50t (crit sparks, guard down, x1.5 damage).
Rage at 40% HP: Ravager roar, soul-fire burst then soul-fire flames at the head every 5t,
SCALE 1.2. In rage the Cleave chains into a second cleave (own 16t wind-up; the shield stays
lowered = the branch tell); after it 40t WINDED (cloud breath, guard down).
Group: melee token. Without a token it circles the target at its own radius 4-6, or, with a
Scribe of its group within 16, stands 2 blocks from the Scribe toward the target.
Loot (vanilla drops replaced): 3-6 iron nuggets, 30% iron ingot, 30% Resonant Shard,
8% Custodian's Aegis.
```

Custodian's Aegis: a shield (vanilla `blocks_attacks`) with the same banner, rare rarity,
PDC `violetarchive:custodians_aegis`, plain `item_name` "Custodian's Aegis" and one lore line.
When the raised Aegis faces a melee attacker within 5 blocks that hits the player
(`EntityDamageByEntityEvent` MONITOR), the attacker is pushed back (`aegis-knockback` 0.9)
with a shield clang and white dust. Blocking itself stays vanilla.

### Enemy card as implemented: Archive Scribe

```
Base: Evoker, all vanilla goals removed, 24 HP, holds a book (it glints while a spell is written).
Spacing: keeps 8-12 blocks; closer than 8 it backs off at most 2 blocks (budget refills once
the target is 9+ away), then stands and casts; farther than 12 it walks in. Casts only with
line of sight, 20t rest between spells.
| Spell | Shape | Telegraph | Dmg | Shield | Window | Safe |
| Ink Bolt | glowing ink-sac orb (item display + 0.7 interaction hitbox), 0.35 b/t, turns <= 4 deg/tick toward the target's chest, stops on blocks, 100t life | 16t: casting pose, glinting book, high amethyst ring at start, purple dust at the hand every 2t; aim locks 6t before release (second ring); flash (purple dust + end rod + cast sound) at release | 4 + Slowness I 40t | yes (damage comes from the orb's position) | 20t | strafe / cover |
| Binding Script | one target, needs sight | 40t channel: purple dust line hand -> target every 2t, rising chime every 4t; any damage to the Scribe or lost sight breaks it (extinguish + smoke, book closes) | 5 unblockable + Slowness IV 30t | no | 40t EXHAUSTED (also after an interrupt) | break sight / hit it |
| Summon Pages | 2-3 Pages next to it, max 3 alive | 30t: summoning pose, paper scraps circle it, page-turn sounds every 6t | - | - | 30t | kill the Scribe |
Choice (ScribePicker): Summon when it has no Pages and the 400t cooldown passed; otherwise,
with the ranged token, Binding (200t cooldown, within 16 blocks, 50% or after two bolts) or
Ink Bolt. No spell a third time in a row while another is possible. No new bolt while its
own bolt still flies.
Reflect: a melee swing at the orb's hitbox (PrePlayerAttackEntityEvent, cancelled) or a
Watcher's Blade parry of the bolt's damage turns it round (white glow, shield + amethyst
sound, 0.5 b/t, 12 deg/tick); reaching its Scribe it staggers it and deals 4 credited to the
player. The ranged token is freed at the reflect.
Poise 25, regen after 80t at 0.5/t. Stagger 60t (x1.5 damage).
Death: its Pages crumble (poof, paper scraps, page sound), flying bolts fizzle.
Loot (vanilla drops replaced, no totem): 15% book (2/3 book and quill, 1/3 enchanted book
with one level-1 enchantment), 50% Resonant Shard.
```

### Page

```
Vex, invisible, 4 HP, all vanilla goals removed (no charge, no owner copy), PDC
violetarchive:bound_page = its Scribe's UUID; a paper item display rides it (transient).
Not persistent, limited lifetime 600t (vanilla then drains it), dissolves with its Scribe;
any Page that loads from disk is removed.
Hover: circles its Scribe's target at 3 blocks, 1.4 above, at 0.3 b/t (moves by velocity,
flies through blocks like a Vex).
| Flutter-dash | short dash 0.6 b/t for 6t along the locked line | 12t: stops, sheet flutters, white dust every 2t, click; aim locks 5t before (second click) | 2, blockable | yes | 15t | sidestep / block |
Melee token (shared with the Custodians). Any hit that does not kill it staggers it 20t.
No loot, no XP.
```

### Config keys (`bound`)

Top level: `leash-radius`, `reset-radius`, `reset-seconds`, `reset-heal-per-second`,
`aggro-range`, `drop-range`, `melee-tokens`, `telegraph-gap-ticks` (>= 10).
`custodian`: `health`, `scale`, `knockback-resistance`, `chase-speed`, `guard-arc`,
`guard-poise`, `poise`, `poise-regen-delay`, `poise-regen`, `stagger-ticks`, `stagger-multiplier`,
`rage-fraction`, `rage-scale-bonus`, `winded-ticks`, `circle-min`, `circle-max`,
`escort-distance`, `escort-range`, `aegis-knockback`;
`custodian.bash`: `windup-ticks` (>= 12), `lock-ticks` (>= 5), `recovery-ticks` (>= 15), `damage`,
`knockback`, `reach`, `width`; `custodian.sweep`: `windup-ticks`, `lock-ticks`, `recovery-ticks`,
`damage`, `radius`, `arc`; `custodian.cleave`: `windup-ticks` (>= 20), `lock-ticks`,
`recovery-ticks` (>= 30), `combo-windup-ticks`, `damage`, `length`, `width`;
`custodian.loot`: `nuggets-min`, `nuggets-max`, `ingot-chance`, `shard-chance`, `aegis-chance`.
`scribe`: `health`, `poise`, `poise-regen-delay`, `poise-regen`, `stagger-ticks`,
`stagger-multiplier`, `keep-min`, `keep-max`, `max-retreat`, `move-speed`, `rest-ticks`;
`scribe.ink-bolt`: `windup-ticks`, `lock-ticks`, `window-ticks`, `damage`, `speed` (<= 0.6),
`turn-degrees`, `slowness-ticks`, `life-ticks`, `reflect-speed`, `reflect-damage`;
`scribe.binding`: `channel-ticks`, `exhausted-ticks`, `damage`, `slowness-ticks`, `range`,
`cooldown-ticks`; `scribe.summon`: `windup-ticks`, `window-ticks`, `min`, `max`, `max-alive`,
`cooldown-ticks`; `scribe.loot`: `book-chance`, `shard-chance`.
`page`: `health`, `damage`, `windup-ticks` (>= 12), `lock-ticks`, `dash-ticks`, `dash-speed`,
`recovery-ticks`, `life-ticks`, `hover-radius`, `hover-speed`, `attack-range`, `stagger-ticks`.
Out-of-range values log a warning and use the default.

Lang: `entity.violetarchive.archive_custodian`, `entity.violetarchive.archive_scribe`,
`entity.violetarchive.page`, `item.violetarchive.custodians_aegis` (+ `.lore`), en and ru.

### Debug: `/violetarchive bound ...` (permission `violetarchive.debug`)

| Subcommand | Purpose |
|---|---|
| `spawn custodian` / `spawn scribe` | Player: a marked mob 4 blocks ahead, facing you (dressed by the spawn contract). Console: on a 5x5 end-stone pad at 9040 120 8 in the End. |
| `spawn group` | Two Custodians and a Scribe 6 blocks behind them, sharing a fresh `violetarchive:group`. |
| `inspect` | Counts, then the nearest Bound: state, attack, HP, poise, rage, guard, tokens (holders, ticks since the last telegraph), target, home. |
| `trigger <bash\|sweep\|cleave\|bolt\|binding\|summon>` | Nearest Custodian / Scribe starts that attack as soon as it has a target and a token (a player sender becomes the target if it has none). |
| `selftest` | Console-safe. Builds a pad at 9016 120 8 in the End and drives every brain tick by tick with a simulated clock against unaware Zombies: dressing (equipment, drop chances, attributes, no burn/pickup/baby, persistence, home, vanilla goals removed incl. the Evoker spells, one brain goal, idempotent re-dress, drowned conversion cancelled), guard front vs back and its poise cost, cleave wind-up/super armour/knockback cancel, facing tracking then lock, dodge by stepping aside, recovery window, cleave damage, sweep arc, token limit and gap, StaggerHub parry, x1.5 stagger damage, stagger length, poise break, rage + combo + winded, escort point, Ink Bolt telegraph/speed/hit/Slowness/token/turn cap/block collision/reflect stagger, Binding interrupt by hit and by lost sight and completion, Pages (count, invisible, sheet, life, no vanilla goals, max alive, token), Pages dissolve with the Scribe, no totem, leash return. Then restores the blocks and checks for orphans. |
| `selftest-report` | Repeats the last results and re-checks orphans, test entities and registries later. |
