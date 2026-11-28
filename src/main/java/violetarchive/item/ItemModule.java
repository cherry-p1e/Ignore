package violetarchive.item;

import org.bukkit.Bukkit;
import violetarchive.VioletArchivePlugin;
import violetarchive.core.ArchiveModule;
import violetarchive.enchant.AnimaService;
import violetarchive.enchant.FloatingBook;
import violetarchive.enchant.RationService;
import violetarchive.enchant.VindictaListener;

/** Archive items (blade, key rendering) and the three enchantments. */
public final class ItemModule implements ArchiveModule {
    @Override
    public String id() {
        return "items";
    }

    @Override
    public void enable(VioletArchivePlugin plugin) {
        double follow = plugin.settings().section("anima").num("follow-distance", 4.5, 0.5, 64);
        RationService ration = new RationService(plugin);
        AnimaService anima = new AnimaService(follow);
        var events = plugin.getServer().getPluginManager();
        events.registerEvents(new MarkedItems(plugin, plugin.translations()), plugin);
        events.registerEvents(new VindictaListener(plugin), plugin);
        events.registerEvents(new FloatingBook(plugin), plugin);
        events.registerEvents(ration, plugin);
        events.registerEvents(anima, plugin);
        anima.catchUp();
        Bukkit.getScheduler().runTaskTimer(plugin, ration::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, anima::tick, 10L, 10L);
    }
}
