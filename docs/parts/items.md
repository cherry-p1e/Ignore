## Items and enchantments

### Resonant Shard

A Resonant Shard is a paper item that looks like a glinting amethyst shard (item model `minecraft:amethyst_shard`, enchantment glint, rarity uncommon). It is identified by the persistent byte `violetarchive:resonant_shard`, never by its name. Other modules drop it (the Purpur Watcher, Shardlings, amethyst clusters in the forest).

Its name and one lore line are rendered on the server: English "Resonant Shard" / "It still hums with the archivists' song.", Russian "Резонирующий осколок" / "В нём всё ещё звенит песнь архивариусов.". A new shard carries the English text. In a player's inventory it shows the player's language; when it leaves the player (dropped, put in a chest, moved by a hopper) it returns to exactly the English form. Locales other than Russian see English. Because the text comes from fixed string tables, two shards rendered for the same language are identical stacks, and shards on the ground or in chests always stack. After a pickup or a language change, split shard stacks in the player's main inventory are merged.

A shard cannot be used as paper:

- crafting-table and inventory recipes other than the two archive recipes give no result (book, map, firework rocket, and so on);
- a crafter does not craft them;
- anvil, smithing table, grindstone, cartography table, loom and stonecutter give no result while a shard is in the menu;
- a villager trade is refused (smoke + extinguish sound) while a shard is in a payment slot.

### Archive book recipes

Both are shapeless, in the recipe-book category MISC, and fit the 2x2 inventory grid.

| Recipe key | Ingredients | Result |
| --- | --- | --- |
| `violetarchive:ration_book` | book, 2 Resonant Shards, golden carrot | enchanted book storing Ration I |
| `violetarchive:anima_book` | book, 2 Resonant Shards, ender pearl | enchanted book storing Anima I |

The shard ingredient is an exact choice that lists one shard per shipped language (English and Russian), so a shard matches in any rendered state; plain or renamed paper never matches. A player learns both recipes (vanilla recipe-book toast) the first time they pick up a shard, click one in an inventory, put one in a crafting grid, or join while carrying one. Ration and Anima are applied with an anvil like any book.

### Watcher's Blade

A diamond sword marked `violetarchive:watchers_blade` with the `blocks_attacks` component: right click raises it and it blocks like a shield after `block-delay-seconds` (0.25 s): attacks from the front half (90 degrees either side) are fully blocked, the blade takes durability like a shield, shield block/break sounds, axes disable it like a shield, damage types in `#minecraft:bypasses_shield` go through. Lore: "Kept in the locked chest of the old library." and the hint "It answers a blow that meets it as it rises." (Russian versions in `ru_ru.json`). A blade made before this version (plain marked diamond sword) gains the component the next time its holder's inventory is refreshed (holding it, picking it up, clicking, joining).

Perfect parry: a hit from the front that lands at most `parry-window-ticks` (6) ticks after the blade was raised, while the blade is not cooling down. The window counts from raising, so it also covers the block delay. Eligible hits are any damage with a direct entity (melee by a living entity, a projectile, other direct entities) except shield-bypassing damage. On a parry:

- the damage is cancelled;
- a crack and crits at the blade (`Signals.stagger`), the shield block sound and a high-pitched anvil;
- the attacker (the shooter, for a projectile) receives `StaggerHub.parried`; an ordinary mob is pushed back by `parry-knockback` (0.6) with a small hop;
- a shulker bullet is removed and a new one flies back at its shooter, owned by the player and marked `violetarchive:reflected_bullet`; when it hits an archive enemy it also deals `reflect-poise` (40) poise through `StaggerHub.poiseHit`;
- the blade cools down for `parry-cooldown-ticks` (30), shown by the vanilla cooldown overlay (the cooldown group is the diamond sword's).

A later hit while the blade is up is an ordinary vanilla block.

### Ration

Ration goes on shulker boxes. Every `interval-ticks` (20) each player carrying a Ration box is checked; at most one item is used per check. Creative, spectator and dead players are skipped, and so is a player with a shulker box open.

1. At or below `low-health-fraction` (40 %) of max health, or with a harmful effect: drink one drinkable potion that has no harmful effect (healing only at low health; another beneficial potion only when that effect is missing). Splash and lingering potions are left alone.
2. With a harmful effect and no such potion: drink a milk bucket.
3. Food, chosen as follows. Harmful food is never eaten: any item whose consume effects include a harmful status effect (any chance) or a random teleport, and suspicious stew (rotten flesh, spider eye, poisonous potato, pufferfish, raw chicken, chorus fruit, suspicious stew). Food that grants status effects (golden apple, enchanted golden apple) is kept for low health: then the weaker one is eaten even at full hunger, otherwise never. Ordinary food is eaten only when the missing hunger is at least its nutrition (no waste); the largest such food wins, ties go to more saturation. At or below `starving-food-level` (6) the food with the least overflow is eaten if nothing fits.

Eating applies the vanilla food values and every consume effect of the item (status effects with their chance, removed or cleared effects, extra sounds). The remainder (bowl, bottle, bucket) takes the freed slot or goes into the box; if the box is full it drops at the player's feet. Feedback: the item's own eat or drink sound, item crumbs at the mouth, and a quiet shulker-lid sound.

### Anima

Anima goes on shulker boxes. A placed Anima box remembers who placed it (`violetarchive:anima_owner` in the block). Every `step-interval-ticks` (10), if the owner is online in the same world and the distance from the owner's eyes to the box centre is at most `follow-distance` (8) and more than `min-distance` (2.5), the box steps one block toward the owner: along the axis where the owner is farther away, trying level ground, then one block up (only with free space above the box), then one block down; if that axis is blocked and the owner is at least half a block off on the other axis, it tries that axis too. The destination must be air or cave air with a solid block below. The box never moves while anyone has it open, and refuses when leaving would strand something: a non-full or falling block on top (torch, carpet, sand...) or a block hanging on a side (wall torch, sign, ladder, button, vines). The lid turns a quarter turn per step.

Contents, custom name, lock, loot table and block data move with the box. Each step plays a soft shulker open/close sound and a few end-rod particles. A blocked box shows smoke and an extinguish sound at most once per `refuse-interval-ticks` (60).

The enchantment lives on the item, so it is put back whenever the block becomes an item: a player breaking it (the drop is re-enchanted), any explosion (the box is taken out of the blast and dropped whole with its contents and Anima), and pistons (a push or pull that would destroy an Anima box is cancelled, with the refusal signal). Removal by other plugins, commands, or the dragon is not covered.

### Vindicta

Vindicta goes on chestplates and elytra. When a living entity hurts the wearer in melee, or with a projectile it shot, there is a `chance` (20 %) to fire a marked shulker bullet back at it, at most once per `cooldown-ticks` (40) per wearer. Launch: purple dust and a high amethyst ring at the wearer's chest. A hit deals `bullet-damage` (6), applies Levitation for `levitation-ticks` (60) without particles and nudges the target 0.12 away. Other shulker bullets stay vanilla. A perfect parry cancels the hit, so it never triggers Vindicta.

### Floating archive books

A dropped enchanted book storing Vindicta, Ration or Anima drifts upward for `float-ticks` (60), unless there is no solid ground within 32 blocks below it (over the void it falls normally so it can be caught). One shared ticker moves all floating books and stops when none is left.

### Configuration

All keys are under `items:` in `config.yml`. A missing key uses the default silently; a non-numeric or out-of-range value logs a warning and uses the default.

| Key | Default | Range |
| --- | --- | --- |
| `items.blade.block-delay-seconds` | 0.25 | 0-2 |
| `items.blade.parry-window-ticks` | 6 | 0-40 |
| `items.blade.parry-cooldown-ticks` | 30 | 0-400 |
| `items.blade.parry-knockback` | 0.6 | 0-3 |
| `items.blade.reflect-poise` | 40 | 0-1000 |
| `items.ration.interval-ticks` | 20 | 1-1200 |
| `items.ration.low-health-fraction` | 0.4 | 0-1 |
| `items.ration.starving-food-level` | 6 | 0-20 |
| `items.anima.follow-distance` | 8 | 0.5-64 |
| `items.anima.min-distance` | 2.5 | 0-64 |
| `items.anima.step-interval-ticks` | 10 | 1-200 |
| `items.anima.refuse-interval-ticks` | 60 | 1-6000 |
| `items.vindicta.chance` | 0.2 | 0-1 |
| `items.vindicta.cooldown-ticks` | 40 | 0-6000 |
| `items.vindicta.bullet-damage` | 6 | 0-100 |
| `items.vindicta.levitation-ticks` | 60 | 0-1200 |
| `items.books.float-ticks` | 60 | 0-1200 |

The old key `anima.follow-distance` is still honoured: if the config file sets it and does not set `items.anima.follow-distance`, its value is used. A fresh config file contains both, and then the new key wins. The block delay applies to blades created or upgraded after a restart. Values are read on enable; there is no reload.

### Debug subcommands

`/violetarchive items ...` (permission `violetarchive.debug`, op by default). Everything except `selftest` must be run by a player.

| Command | Effect |
| --- | --- |
| `give blade` | Watcher's Blade, rendered for the player. |
| `give shard [n]` | n Resonant Shards (default 2, 1-64), and unlocks both recipes. |
| `give ration` / `give anima` / `give vindicta` | Enchanted book storing that enchantment. |
| `give chestplate` / `give elytra` | Diamond chestplate / elytra with Vindicta. |
| `give ration-box` | Shulker box with Ration holding bread, cookies, steak, rotten flesh, spider eyes, a golden apple, mushroom stew, a healing potion, a splash healing potion and milk. |
| `give anima-box` | Purple shulker box with Anima. |
| `trigger ration` | One Ration check now; prints what was used, food and health before/after, box contents. |
| `trigger anima` | One Anima step pass now; prints Anima boxes near the player before/after. |
| `trigger vindicta` | Fires a Vindicta bullet at the nearest mob within 16 blocks (needs a Vindicta chestplate). |
| `inspect` | Locale, recipe discovery, tracked carriers/boxes/books, settings, the held item (name, lore, components, data, enchantments, box contents), raised-blade state, enchantment applicability. |
| `selftest` | Console-safe checks with PASS/FAIL lines: factories and text, recipe matching for every rendered state, the shard guard, Ration food classification and choice, box remainders, consume effects on a mob, parry decisions, bullet reflection, Vindicta attacker resolution, Anima move/strand/climb/edge/piston/explosion on a temporary platform at x=z=8000 in the End, and the floating-book ticker. Everything it places or spawns is removed. |
