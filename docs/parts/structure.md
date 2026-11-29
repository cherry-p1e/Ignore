## Archives: seals, keys and loot (structure module)

### Arming
Libraries and towers are armed while they generate. The vault chest (library)
and the roof chest (tower) get a seal: a `violetarchive:lock_id` UUID plus the
vanilla lock component. The guard shulker gets `violetarchive:watcher` or
`violetarchive:sentry`, the same `lock_id`, its home block
(`violetarchive:home`, `[x, y, z]`), a purple shell, a name ("Purpur Watcher" /
"Archive Sentry"), persistence and its health (`watcher-health` 80,
`sentry-health` 40). Chest and guard can generate in different chunks; both
derive the same lock id from the building's placement cell, so no polling is
needed. Buildings from older versions are repaired when their chunks load:
an unsealed archive chest is paired with the nearest guard (library: within
36 blocks, the Watcher sits ~29 from the vault; tower: within 8).
Template Bound mobs (`violetarchive:enemy` = `custodian` / `scribe`) are left
to the enemy module; the entity transformer only puts them back to the
template contract after vanilla spawn finalisation (adult, empty hands,
persistent). Layouts: `docs/parts/buildings.md`. The templates are
45 x 30 x 33 (library) and 13 x 31 x 13 (tower); the chest, guard and Bound
positions are fixed template coordinates that `StructureNbtTest` and the
generator's own checks pin down. `/violetarchive structure repair` runs the same
pass over loaded chunks.

### Seals
A sealed chest cannot be mined (smoke + dull amethyst knock), survives
explosions, cannot be changed by mobs and cannot be emptied by hoppers or
hopper minecarts. While a player is within `seal-glow-range` (8) blocks it
shows a faint purple shimmer. Opening it with the matching Archive Key in
either hand breaks the seal for good: the lock and `lock_id` are removed, one
key is spent, the seal shatters (amethyst break, chime, end-rod burst) and the
chest opens normally. Without the key the vanilla "locked" message stays;
holding a key for a different seal adds a small refusal.

### Archive Keys
A guard's death drops its key plus Resonant Shards (watcher 2-3,
sentry 1). A key on the ground never despawns and is immune to fire, lava,
cactus, explosions and lightning. If it falls below the world (or is destroyed
anyway) it reappears on top of its chest with a purple flash; if the chest is
unknown, at the guard's death spot on the surface. While a player holds a key
it chimes quietly every 40 ticks within 48 blocks of its seal, higher the
closer they are.

### Loot
- Vault chest: amethyst shards, 2-4 ender pearls, 2-4 shulker shells,
  1-2 diamonds, experience bottles, one randomly enchanted book (levels 25-35)
  and plain books; plus always the Watcher's Blade and one archive book
  (Ration 40 %, Anima 40 %, Vindicta 20 %).
- Tower chest: shards, 1-3 ender pearls, 1-2 shulker shells, chorus fruit /
  gold / crying obsidian, 50 % one diamond, one enchanted book (levels 15-25),
  plain books; plus a 25 % Vindicta book.
- Vanilla End City treasure: 6 % chance of a Ration or Anima book.

The three library lectern books ("The Ledger", "The Vault", "The Watcher")
hint at the shards from the violet groves, the seal and its singing key, the
Watcher's thrown stones and its open shell after the slam, and the blade that
answers a blow.

### Config (`structure:` in config.yml)
| key | default | meaning |
|---|---|---|
| `watcher-health` / `sentry-health` | 80 / 40 | guard max health |
| `watcher-shards-min` / `-max` | 2 / 3 | Resonant Shards from the Watcher |
| `sentry-shards` | 1 | Resonant Shards from the Sentry |
| `vault-book-weights.ration/anima/vindicta` | 40 / 40 / 20 | vault archive book weights |
| `tower-vindicta-chance` | 0.25 | Vindicta book in the tower chest |
| `end-city-book-chance` | 0.06 | Ration/Anima book in End City treasure |
| `seal-glow-range` | 8 | shimmer distance |
| `key-song-range` / `key-song-interval` | 48 / 40 | key chime range (blocks) and period (ticks) |

### Debug (`/violetarchive structure ...`, permission `violetarchive.debug`)
- `locate library|tower`, `tp library|tower` (player): nearest building in the End.
- `give key` (player): places a sealed test chest in front of you and gives its key.
- `loot <table> [count]` (player): chests with `swords`, `bows`, `armor`, `tools`,
  `depths`, `mending`, `curses`, `supplies`, `vault`, `tower` or `end_city` loot.
- `inspect`: the looked-at block's seal state, lock id, archive kind and records
  (player); index statistics (console).
- `repair`: re-arms unarmed archives in loaded chunks.
- `selftest` (console): seal, key, guard, repair and loot checks at x=z=5000 in
  the End, PASS/FAIL per check, cleans up. `selftest gen` generates a fresh
  library and tower far away and checks they were armed during generation,
  that each carries 2 Custodians (Zombie) + 1 Scribe (Evoker) with their
  `violetarchive:enemy` id, and reports how many foundation columns stand on
  terrain.
  `selftest-report` prints checks that need game ticks (real hopper).
