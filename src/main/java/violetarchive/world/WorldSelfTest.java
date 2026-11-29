package violetarchive.world;

import com.destroystokyo.paper.entity.ai.GoalType;
import com.destroystokyo.paper.entity.ai.VanillaGoal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Endermite;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.ShulkerBullet;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import violetarchive.combat.StaggerHub;
import violetarchive.core.Transients;
import violetarchive.debug.DebugRoot;
import violetarchive.item.ArchiveItems;
import violetarchive.world.forest.ForestBiome;
import violetarchive.world.frost.FrostBiome;
import violetarchive.world.frost.FrostPopulator;
import violetarchive.world.sentry.SentryBrain;
import violetarchive.world.shardling.Shardling;
import violetarchive.world.shardling.ShardlingService;

/**
 * Console-runnable self-test far out in the End (x = {@value #TEST_X}). It
 * builds a small pad, paints it amethyst forest, checks a generated forest
 * chunk and a frozen island underside, exercises shard drops,
 * Shardlings and a Sentry by direct calls (no player needed; the sentry brain
 * is stepped with a simulated clock), then restores the blocks and biomes and
 * checks that nothing is left behind. {@link #report} repeats the results and
 * re-checks cleanup a few ticks later.
 */
final class WorldSelfTest {
    static final int TEST_X = 7014;
    static final int TEST_Y = 120;
    static final int TEST_Z = 8;
    private static final int PAD = 5;

    private static final List<String> LAST = new ArrayList<>();
    private static final Set<UUID> SPAWNED = new HashSet<>();
    /** Live phase left running after {@link #run} until {@link #report} (or an automatic finish). */
    private static Live live;

    private record Live(World end, List<BlockData> blocks, List<Biome> biomes, boolean wasForced,
                        long started, Shardling shardling, SentryBrain sentry, ArmorStand dummy,
                        org.bukkit.scheduler.BukkitTask autoFinish) {
    }

    private final List<String> lines = new ArrayList<>();
    private int pass;
    private int fail;

    private WorldSelfTest() {
    }

    private void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            lines.add("PASS " + name);
        } else {
            fail++;
            lines.add("FAIL " + name + (detail == null || detail.isEmpty() ? "" : ": " + detail));
        }
    }

    /** Console spawn spot: an end-stone pad at the test location (built if missing). */
    static Location consolePad(WorldModule module) {
        World end = WorldDebug.end();
        if (end == null) {
            return null;
        }
        end.getChunkAt(TEST_X >> 4, TEST_Z >> 4);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Block b = end.getBlockAt(TEST_X + dx, TEST_Y - 1, TEST_Z + dz);
                if (b.getType().isAir()) {
                    b.setType(Material.END_STONE, false);
                }
            }
        }
        return new Location(end, TEST_X + 0.5, TEST_Y, TEST_Z + 0.5);
    }

    static void run(WorldModule module, CommandSender sender) {
        if (live != null) {
            finishLive(module);
        }
        WorldSelfTest test = new WorldSelfTest();
        test.execute(module);
        LAST.clear();
        LAST.addAll(test.lines);
        LAST.add("RESULT " + (test.fail == 0 ? "PASS" : "FAIL") + " " + test.pass + " passed, " + test.fail + " failed");
        for (String line : LAST) {
            DebugRoot.say(sender, line);
        }
    }

    static void report(WorldModule module, CommandSender sender) {
        if (LAST.isEmpty()) {
            DebugRoot.say(sender, "no selftest has run");
            return;
        }
        WorldSelfTest late = new WorldSelfTest();
        if (live != null) {
            late.liveChecks();
            finishLive(module);
        }
        World end = WorldDebug.end();
        if (end != null) {
            late.cleanupChecks(module, end, "later");
        }
        DebugRoot.say(sender, LAST.getLast());
        for (String line : late.lines) {
            DebugRoot.say(sender, line);
        }
    }

    private void execute(WorldModule module) {
        World end = WorldDebug.end();
        if (end == null) {
            check("end world", false, "no End world loaded");
            return;
        }
        SPAWNED.clear();
        int chunkX = TEST_X >> 4;
        int chunkZ = TEST_Z >> 4;
        boolean wasForced = end.isChunkForceLoaded(chunkX, chunkZ);
        end.getChunkAt(chunkX, chunkZ);
        end.setChunkForceLoaded(chunkX, chunkZ, true);
        end.addPluginChunkTicket(chunkX, chunkZ, module.plugin());
        List<BlockData> blocks = new ArrayList<>();
        List<Biome> biomes = new ArrayList<>();
        snapshot(end, blocks, biomes);
        boolean liveStarted = false;
        try {
            buildPad(end);
            forest(module, end);
            populator(end);
            frost(module, end);
            shardlings(module, end);
            sentry(module, end);
            removeSpawned(module, end);
            cleanupChecks(module, end, "now");
            liveStarted = startLive(module, end, blocks, biomes, wasForced);
        } finally {
            if (!liveStarted) {
                removeSpawned(module, end);
                restore(end, blocks, biomes);
                if (!wasForced) {
                    end.setChunkForceLoaded(chunkX, chunkZ, false);
                }
                end.removePluginChunkTicket(chunkX, chunkZ, module.plugin());
            }
        }
    }

    private static void removeSpawned(WorldModule module, World end) {
        for (UUID id : SPAWNED) {
            Entity e = Bukkit.getEntity(id);
            if (e != null && e.isValid()) {
                if (e instanceof Shulker) {
                    module.sentries().uninstall(e);
                }
                Shardling s = module.shardlings().get(e);
                if (s != null) {
                    module.shardlings().despawn(s);
                }
                e.remove();
            }
        }
        for (Item item : end.getNearbyEntitiesByType(Item.class, center(end), PAD + 3)) {
            item.remove();
        }
    }

    // ---- live phase: real ticks, no simulated clock ----

    private boolean startLive(WorldModule module, World end, List<BlockData> blocks, List<Biome> biomes,
                              boolean wasForced) {
        ArmorStand dummy = end.spawn(new Location(end, TEST_X + 0.5, TEST_Y, TEST_Z + 2.5), ArmorStand.class, a -> {
            a.setPersistent(false);
            a.setInvulnerable(true);
        });
        SPAWNED.add(dummy.getUniqueId());
        Shardling s = module.shardlings().spawn(new Location(end, TEST_X + 0.5, TEST_Y, TEST_Z - 0.5), null);
        if (s != null) {
            SPAWNED.add(s.mite().getUniqueId());
            SPAWNED.add(s.shard().getUniqueId());
            s.forceTarget(dummy);
        }
        Shulker shulker = WorldDebug.spawnSentryAt(new Location(end, TEST_X + 3, TEST_Y, TEST_Z - 3));
        shulker.setPersistent(false);
        SPAWNED.add(shulker.getUniqueId());
        SentryBrain brain = module.sentries().install(shulker);
        brain.forceTarget(dummy);
        var task = Bukkit.getScheduler().runTaskLater(module.plugin(), () -> finishLive(module), 600L);
        live = new Live(end, blocks, biomes, wasForced, Bukkit.getCurrentTick(), s, brain, dummy, task);
        lines.add("LIVE started at tick " + live.started() + ": run selftest-report after a few seconds");
        return true;
    }

    private void liveChecks() {
        long elapsed = Bukkit.getCurrentTick() - live.started();
        lines.add("LIVE elapsed " + elapsed + " ticks");
        Shardling s = live.shardling();
        if (s == null) {
            check("live shardling spawned", false, "");
        } else if (!s.mite().isTicking()) {
            // Without a player nearby the test chunk is only BORDER-loaded (even force-loaded), so mob AI never runs.
            lines.add("SKIP live shardling AI: chunk " + s.mite().getChunk().getLoadLevel()
                    + ", entity not ticking without a nearby player");
        } else {
            check("live shardling brain ticks", s.steps() > 0, "steps " + s.steps());
            check("live shardling lunged at target", s.windups() > 0,
                    "windups " + s.windups() + " state " + s.state() + " steps " + s.steps());
        }
        SentryBrain b = live.sentry();
        check("live sentry fired after telegraph", b.shots() >= 1, b.describe(Bukkit.getCurrentTick()));
    }

    private static void finishLive(WorldModule module) {
        Live run = live;
        if (run == null) {
            return;
        }
        live = null;
        run.autoFinish().cancel();
        removeSpawned(module, run.end());
        for (ShulkerBullet bullet : run.end().getNearbyEntitiesByType(ShulkerBullet.class, center(run.end()), 24)) {
            bullet.remove();
        }
        restore(run.end(), run.blocks(), run.biomes());
        if (!run.wasForced()) {
            run.end().setChunkForceLoaded(TEST_X >> 4, TEST_Z >> 4, false);
        }
        run.end().removePluginChunkTicket(TEST_X >> 4, TEST_Z >> 4, module.plugin());
    }

    private static Location center(World end) {
        return new Location(end, TEST_X + 0.5, TEST_Y, TEST_Z + 0.5);
    }

    // ---- pad ----

    private static void snapshot(World end, List<BlockData> blocks, List<Biome> biomes) {
        forBox((x, y, z) -> {
            blocks.add(end.getBlockAt(x, y, z).getBlockData());
            biomes.add(end.getBiome(x, y, z));
        });
    }

    private static void restore(World end, List<BlockData> blocks, List<Biome> biomes) {
        int[] i = {0};
        forBox((x, y, z) -> {
            end.getBlockAt(x, y, z).setBlockData(blocks.get(i[0]), false);
            end.setBiome(x, y, z, biomes.get(i[0]));
            i[0]++;
        });
    }

    private interface XYZ {
        void at(int x, int y, int z);
    }

    private static void forBox(XYZ action) {
        for (int x = TEST_X - PAD; x <= TEST_X + PAD; x++) {
            for (int y = TEST_Y - 1; y <= TEST_Y + 4; y++) {
                for (int z = TEST_Z - PAD; z <= TEST_Z + PAD; z++) {
                    action.at(x, y, z);
                }
            }
        }
    }

    private static void buildPad(World end) {
        Biome forest = ForestBiome.biome();
        forBox((x, y, z) -> {
            end.getBlockAt(x, y, z).setType(y == TEST_Y - 1 ? Material.END_STONE : Material.AIR, false);
            if (forest != null) {
                end.setBiome(x, y, z, forest);
            }
        });
    }

    // ---- forest ----

    private void forest(WorldModule module, World end) {
        check("forest biome registered", ForestBiome.biome() != null, "datapack biome missing");
        Block cluster = end.getBlockAt(TEST_X - 3, TEST_Y, TEST_Z - 3);
        cluster.setBlockData(Material.AMETHYST_CLUSTER.createBlockData(d -> {
            if (d instanceof Directional dir) {
                dir.setFacing(BlockFace.UP);
            }
        }), false);
        check("forest biome read at block", ForestBiome.contains(cluster), "biome " + cluster.getBiome());
        check("vanilla biome rejected", !ForestBiome.is(Biome.END_HIGHLANDS) && !ForestBiome.is(Biome.THE_END), "");

        int count = module.harvest().dropShards(cluster, true, new ItemStack(Material.DIAMOND_PICKAXE));
        int found = 0;
        for (Item item : end.getNearbyEntitiesByType(Item.class, cluster.getLocation().add(0.5, 0.5, 0.5), 3)) {
            if (ArchiveItems.isResonantShard(item.getItemStack())) {
                found += item.getItemStack().getAmount();
                item.remove();
            }
        }
        boolean always = module.harvest().roll().clusterChance() >= 1.0;
        check("cluster drops resonant shard", always ? count >= 1 && found == count : found == count,
                "rolled " + count + " found " + found);

        ItemStack silk = new ItemStack(Material.DIAMOND_PICKAXE);
        silk.addEnchantment(Enchantment.SILK_TOUCH, 1);
        check("silk touch gives no shard", module.harvest().dropShards(cluster, true, silk) == 0, "");

        ItemStack fortune = new ItemStack(Material.DIAMOND_PICKAXE);
        fortune.addEnchantment(Enchantment.FORTUNE, 3);
        int max = 0;
        for (int i = 0; i < 40; i++) {
            max = Math.max(max, module.harvest().dropShards(cluster, true, fortune));
        }
        check("fortune can add shards", !always || module.harvest().roll().fortuneExtraChance() <= 0 || max > 1,
                "max " + max);
        for (Item item : end.getNearbyEntitiesByType(Item.class, cluster.getLocation(), 3)) {
            item.remove();
        }
        cluster.setType(Material.AIR, false);
    }

    /** Generates (or loads) a forest chunk far out and checks its biome was painted at every height. */
    private void populator(World end) {
        List<int[]> chunks = WorldDebug.forestChunks(end.getSeed(), 20000, 20000);
        if (chunks.isEmpty()) {
            check("populator paints forest chunk", false, "no forest chunk near 20000,20000");
            return;
        }
        int[] c = chunks.getFirst();
        end.getChunkAt(c[0], c[1]);
        int x = (c[0] << 4) + 5;
        int z = (c[1] << 4) + 9;
        int painted = 0;
        int total = 0;
        for (int y = end.getMinHeight(); y < end.getMaxHeight(); y += 16) {
            total++;
            // The frozen underside may repaint the cells under an island's belly.
            Biome biome = end.getBiome(x, y, z);
            if (ForestBiome.is(biome) || FrostBiome.is(biome)) {
                painted++;
            }
        }
        check("populator paints forest chunk", painted == total
                        && ForestBiome.is(end.getBiome(x, end.getMaxHeight() - 1, z)),
                "chunk " + c[0] + " " + c[1] + " painted " + painted + "/" + total + " (an End city chunk is skipped)");
    }

    // ---- frozen underside ----

    /**
     * Generates (or loads) frozen chunks far out until one has an island, then
     * checks the belly: frost biome under it, the top's own biome above, and
     * a frost crust on the underside.
     */
    private void frost(WorldModule module, World end) {
        check("frost biome registered", FrostBiome.biome() != null, "datapack biome missing");
        FrostPopulator populator = module.frost();
        if (populator == null || !populator.tuning().enabled()) {
            check("frost populator", true, "");
            lines.add("SKIP frozen underside disabled in config");
            return;
        }
        List<int[]> chunks = WorldDebug.frostChunks(populator.noise(end.getSeed()), -70000, 70000);
        int minY = end.getMinHeight();
        for (int tried = 0; tried < Math.min(12, chunks.size()); tried++) {
            int[] c = chunks.get(tried);
            end.getChunkAt(c[0], c[1]);
            int frozen = 0;
            int crust = 0;
            int columns = 0;
            int topFrost = 0;
            String detail = "";
            for (int dx = 2; dx < 16; dx += 4) {
                for (int dz = 2; dz < 16; dz += 4) {
                    int x = (c[0] << 4) + dx;
                    int z = (c[1] << 4) + dz;
                    int bottom = minY;
                    while (bottom < 160 && end.getBlockAt(x, bottom, z).getType().isAir()) {
                        bottom++;
                    }
                    if (bottom >= 160) {
                        continue;
                    }
                    int top = end.getHighestBlockYAt(x, z, org.bukkit.HeightMap.MOTION_BLOCKING);
                    if (top - bottom < 16) {
                        continue; // thin rims keep their own biome right under the top
                    }
                    columns++;
                    if (FrostBiome.is(end.getBiome(x, Math.max(minY, bottom - 6), z))) {
                        frozen++;
                    }
                    if (FrostBiome.is(end.getBiome(x, top, z))) {
                        topFrost++;
                    }
                    Material under = end.getBlockAt(x, bottom, z).getType();
                    if (under == Material.SNOW_BLOCK || under == Material.PACKED_ICE || under == Material.BLUE_ICE
                            || under == Material.CALCITE) {
                        crust++;
                    }
                    detail = "chunk " + c[0] + " " + c[1] + " column " + x + " " + z + " underside " + bottom
                            + " top " + top;
                }
            }
            if (columns < 4) {
                continue;
            }
            check("frost biome under the belly", frozen == columns, frozen + "/" + columns + " " + detail);
            check("island top keeps its biome", topFrost == 0, topFrost + "/" + columns + " " + detail);
            check("frost crust on the underside", crust > 0, crust + "/" + columns + " " + detail);
            return;
        }
        check("frost chunk with an island", false, "none of the nearest frozen chunks near -70000 70000 had a thick island");
    }

    // ---- shardlings ----

    private void shardlings(WorldModule module, World end) {
        ShardlingService service = module.shardlings();
        List<Shardling> made = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Shardling s = service.spawn(new Location(end, TEST_X - 2 + i * 1.5, TEST_Y, TEST_Z + 3), null);
            if (s != null) {
                made.add(s);
                SPAWNED.add(s.mite().getUniqueId());
                SPAWNED.add(s.shard().getUniqueId());
            }
        }
        check("shardlings spawn", made.size() == 3, "spawned " + made.size() + "/3 (difficulty " + end.getDifficulty() + ")");
        if (made.isEmpty()) {
            return;
        }
        Shardling first = made.getFirst();
        Endermite mite = first.mite();
        List<Entity> riders = mite.getPassengers();
        boolean display = riders.size() == 1 && riders.getFirst() instanceof BlockDisplay bd
                && bd.getBlock().getMaterial() == Material.AMETHYST_CLUSTER && Transients.isTransient(bd)
                && !bd.isPersistent();
        check("shardling wears transient crystal display", display, "passengers " + riders);
        check("shardling tagged", ShardlingService.isShardling(mite), "");
        check("shardling health", Math.abs(mite.getHealth() - service.tuning().health()) < 0.01, "hp " + mite.getHealth());
        check("shardling not persistent", !mite.isPersistent(), "");
        var goals = Bukkit.getMobGoals();
        check("shardling brain installed", goals.hasGoal(mite, Shardling.KEY), "");
        StringBuilder moveKeys = new StringBuilder();
        int foreign = 0;
        for (var g : goals.getAllGoals(mite, GoalType.MOVE)) {
            moveKeys.append(g.getKey().getNamespacedKey().getKey()).append(' ');
            // Purpur's ridable "has_rider" goal cannot be removed and runs only for a riding player.
            if (!g.getKey().equals(Shardling.KEY) && !"has_rider".equals(g.getKey().getNamespacedKey().getKey())) {
                foreign++;
            }
        }
        check("vanilla move goals removed", foreign == 0, "move goals " + moveKeys);
        check("shardling in stagger hub", StaggerHub.isRegistered(mite), "");
        StaggerHub.parried(mite, null);
        check("parry staggers shardling", first.state() == Shardling.State.STAGGER, "state " + first.state());

        BlockDisplay shard = first.shard();
        service.shatter(first, null);
        check("shatter kills and removes crystal", mite.isDead() && !shard.isValid() && service.get(mite) == null,
                "dead " + mite.isDead() + " display " + shard.isValid());
        for (Shardling s : made.subList(1, made.size())) {
            BlockDisplay d = s.shard();
            service.despawn(s);
            check("despawn removes shardling and crystal", !s.mite().isValid() && !d.isValid(), "");
        }
    }

    // ---- sentry ----

    private void sentry(WorldModule module, World end) {
        var service = module.sentries();
        Location post = new Location(end, TEST_X + 2, TEST_Y, TEST_Z - 3);
        Shulker shulker = WorldDebug.spawnSentryAt(post);
        SPAWNED.add(shulker.getUniqueId());
        SentryBrain brain = service.install(shulker);
        int[] home = shulker.getPersistentDataContainer().get(WorldKeys.HOME, PersistentDataType.INTEGER_ARRAY);
        check("sentry home stored", home != null && home.length == 3 && home[0] == post.getBlockX()
                && home[1] == post.getBlockY() && home[2] == post.getBlockZ(), "");
        var goals = Bukkit.getMobGoals();
        check("vanilla shulker attack goal removed", !goals.hasGoal(shulker, VanillaGoal.SHULKER_ATTACK)
                && !goals.hasGoal(shulker, VanillaGoal.SHULKER_PEEK), "");
        check("sentry in stagger hub", StaggerHub.isRegistered(shulker), "");

        ArmorStand dummy = end.spawn(new Location(end, TEST_X + 2.5, TEST_Y, TEST_Z + 3.5), ArmorStand.class, a -> {
            a.setPersistent(false);
            a.setGravity(false);
        });
        SPAWNED.add(dummy.getUniqueId());

        ShulkerBullet vanilla = shulker.launchProjectile(ShulkerBullet.class);
        check("vanilla sentry bullet cancelled", !vanilla.isValid(), "");

        brain.forceTarget(dummy);
        long t0 = Bukkit.getCurrentTick() + 100;
        brain.requestShot(t0);
        brain.tick(t0);
        check("telegraph starts, shell opens", brain.state() == SentryBrain.State.TELEGRAPH && shulker.getPeek() > 0.9f,
                "state " + brain.state() + " peek " + shulker.getPeek());
        check("one ranged token held", service.tokens().holderCount(dummy.getUniqueId()) == 1, "");
        boolean early = false;
        for (int t = 1; t < service.tuning().telegraphTicks(); t++) {
            brain.tick(t0 + t);
            early |= brain.bullet() != null;
        }
        check("no bullet before telegraph ends", !early && brain.state() == SentryBrain.State.TELEGRAPH, "");
        brain.tick(t0 + service.tuning().telegraphTicks());
        ShulkerBullet bolt = brain.bullet();
        check("telegraphed bolt fired", bolt != null && bolt.isValid()
                && bolt.getPersistentDataContainer().has(WorldKeys.SENTRY_BOLT, PersistentDataType.BYTE)
                && dummy.equals(bolt.getTarget()) && brain.state() == SentryBrain.State.WINDOW,
                "state " + brain.state() + " bolt " + bolt);
        if (bolt != null) {
            SPAWNED.add(bolt.getUniqueId());
        }
        for (int t = 1; t <= 120; t++) {
            brain.tick(t0 + service.tuning().telegraphTicks() + t);
        }
        check("max one bolt in the air", brain.shots() == 1, "shots " + brain.shots());
        if (bolt == null) {
            return;
        }

        ShulkerBullet back = service.reflect(bolt, dummy);
        if (back != null) {
            SPAWNED.add(back.getUniqueId());
        }
        check("reflect replaces bolt", back != null && back.isValid() && !bolt.isValid()
                && back.getPersistentDataContainer().has(WorldKeys.REFLECTED, PersistentDataType.BYTE)
                && dummy.equals(back.getShooter()) && shulker.equals(back.getTarget()), "");
        if (back == null) {
            return;
        }
        double before = brain.poise().fraction();
        service.reflectedHit(brain, back);
        double expected = before - service.tuning().reflectPoise() / service.tuning().poise();
        check("reflected hit costs poise", Math.abs(brain.poise().fraction() - expected) < 0.02,
                "poise " + brain.poise().fraction() + " expected " + expected);
        check("reflected hit forces shell open", brain.state() == SentryBrain.State.EXPOSED && shulker.getPeek() > 0.9f
                && !back.isValid(), "state " + brain.state());

        shulker.setNoDamageTicks(0);
        double hp = shulker.getHealth();
        shulker.damage(2.0);
        double lost = hp - shulker.getHealth();
        check("exposed takes extra damage", Math.abs(lost - 2.0 * service.tuning().exposedMultiplier()) < 0.05,
                "lost " + lost);

        brain.reflectedHit(Bukkit.getCurrentTick());
        check("second reflect breaks poise", brain.state() == SentryBrain.State.STAGGER, "state " + brain.state());

        Location from = shulker.getLocation();
        EntityTeleportEvent far = new EntityTeleportEvent(shulker, from, from.clone().add(15, 0, 0));
        Bukkit.getPluginManager().callEvent(far);
        check("teleport beyond home radius cancelled", far.isCancelled(), "");
        EntityTeleportEvent near = new EntityTeleportEvent(shulker, from, from.clone().add(3, 0, 2));
        Bukkit.getPluginManager().callEvent(near);
        check("teleport near home allowed", !near.isCancelled(), "");

        Shulker plain = end.spawn(new Location(end, TEST_X - 3, TEST_Y, TEST_Z + 0), Shulker.class);
        SPAWNED.add(plain.getUniqueId());
        ShulkerBullet free = plain.launchProjectile(ShulkerBullet.class);
        check("ordinary shulker stays vanilla", free.isValid() && service.brain(plain) == null
                && goals.hasGoal(plain, VanillaGoal.SHULKER_ATTACK), "");
        if (free.isValid()) {
            free.remove();
        }
    }

    // ---- cleanup ----

    private void cleanupChecks(WorldModule module, World end, String when) {
        int orphans = 0;
        int mobs = 0;
        for (Entity e : end.getNearbyEntities(center(end), PAD + 8, 8, PAD + 8)) {
            if (!e.isValid()) {
                continue;
            }
            if (Transients.isTransient(e)) {
                orphans++;
            }
            if (SPAWNED.contains(e.getUniqueId())) {
                mobs++;
            }
        }
        check("no orphan transients (" + when + ")", orphans == 0, orphans + " left");
        check("test entities removed (" + when + ")", mobs == 0, mobs + " left");
        boolean tracked = false;
        for (UUID id : SPAWNED) {
            Entity e = Bukkit.getEntity(id);
            tracked |= module.shardlings().live().stream().anyMatch(s -> s.mite().getUniqueId().equals(id))
                    || module.sentries().brains().stream().anyMatch(b -> b.shulker().getUniqueId().equals(id));
            if (e != null && StaggerHub.isRegistered(e)) {
                tracked = true;
            }
        }
        check("registries released (" + when + ")", !tracked, "");
    }
}
