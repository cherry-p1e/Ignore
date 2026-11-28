package violetarchive.world.forest;

import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import violetarchive.core.Settings;
import violetarchive.fx.Signals;
import violetarchive.item.ArchiveItems;
import violetarchive.world.shardling.ShardlingService;

/**
 * Breaking crystals in the amethyst forest. A cluster (or, less often, a
 * large bud) also drops a Resonant Shard; Fortune can add more; Silk Touch
 * keeps the crystal whole and gives none. Breaking a cluster or a budding
 * amethyst may wake the grove (see {@link ShardlingService#maybeWake}).
 * Runs at MONITOR with ignoreCancelled, so protection plugins decide first.
 */
public final class ForestHarvest implements Listener {
    private final ShardRoll roll;
    private final ShardlingService shardlings;

    public ForestHarvest(ShardRoll roll, ShardlingService shardlings) {
        this.roll = roll;
        this.shardlings = shardlings;
    }

    public static ShardRoll rollFrom(Settings forest) {
        return new ShardRoll(
                forest.chance("cluster-shard-chance", 1.0),
                forest.chance("large-bud-shard-chance", 0.35),
                forest.chance("fortune-extra-chance", 0.33),
                forest.integer("max-fortune", 3, 0, 10));
    }

    public ShardRoll roll() {
        return roll;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Material type = block.getType();
        boolean cluster = type == Material.AMETHYST_CLUSTER;
        boolean largeBud = type == Material.LARGE_AMETHYST_BUD;
        boolean budding = type == Material.BUDDING_AMETHYST;
        if (!cluster && !largeBud && !budding) {
            return;
        }
        Player player = event.getPlayer();
        GameMode mode = player.getGameMode();
        if (mode == GameMode.SPECTATOR || !ForestBiome.contains(block)) {
            return;
        }
        if ((cluster || largeBud) && event.isDropItems() && mode != GameMode.CREATIVE) {
            dropShards(block, cluster, player.getInventory().getItemInMainHand());
        }
        if ((cluster || budding) && mode != GameMode.CREATIVE) {
            shardlings.maybeWake(block, player);
        }
    }

    /**
     * Rolls and drops shards for one crystal broken with {@code tool}.
     * Public so the debug self-test can exercise it without a player.
     * @return the number of shards dropped
     */
    public int dropShards(Block block, boolean cluster, ItemStack tool) {
        int fortune = tool == null ? 0 : tool.getEnchantmentLevel(Enchantment.FORTUNE);
        boolean silk = tool != null && tool.getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int count = roll.roll(cluster, fortune, silk, random::nextDouble);
        if (count <= 0) {
            return 0;
        }
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        block.getWorld().dropItemNaturally(center, ArchiveItems.resonantShard(count));
        Signals.success(center);
        return count;
    }
}
