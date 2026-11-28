package violetarchive.bound;

import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vex;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import violetarchive.combat.StaggerHub;
import violetarchive.combat.TokenCoordinator;
import violetarchive.core.Transients;

/**
 * Owns every live Bound: dressing marked mobs (spawn contract), installing
 * brains, the shared melee and ranged token coordinators, Ink Bolts in
 * flight, Pages, the leash mend timer, loot and cleanup on death, unload
 * and disable.
 */
final class BoundService implements Listener {
    private static final int MEND_PERIOD = 20;

    private final Plugin plugin;
    private final BoundTuning tuning;
    private final TokenCoordinator melee;
    private final TokenCoordinator ranged;
    private final Map<UUID, BoundBrain> brains = new HashMap<>();
    private final Map<UUID, PageBrain> pages = new HashMap<>();
    private final List<InkBolt> bolts = new ArrayList<>();
    private BukkitTask ticker;
    private BukkitTask mender;
    /** Simulated clock for the self test; null = server ticks. */
    private Long clock;

    BoundService(Plugin plugin, BoundTuning tuning) {
        this.plugin = plugin;
        this.tuning = tuning;
        this.melee = new TokenCoordinator(tuning.meleeTokens(), tuning.telegraphGapTicks(), TokenCoordinator.SHARED_MELEE);
        this.ranged = new TokenCoordinator(1, tuning.telegraphGapTicks(), TokenCoordinator.SHARED_RANGED);
    }

    Plugin plugin() {
        return plugin;
    }

    BoundTuning tuning() {
        return tuning;
    }

    /** Melee tokens shared by every Custodian and Page. */
    TokenCoordinator melee() {
        return melee;
    }

    /** Ranged tokens shared by every Scribe: one bolt or binding per player. */
    TokenCoordinator ranged() {
        return ranged;
    }

    long now() {
        return clock != null ? clock : Bukkit.getCurrentTick();
    }

    /** Self test: brains driven by hand pass their own clock; effects that ask for "now" get it here. */
    void useClock(Long simulated) {
        clock = simulated;
    }

    void start() {
        for (World world : Bukkit.getWorlds()) {
            for (Mob mob : world.getEntitiesByClass(Mob.class)) {
                if (isPage(mob)) {
                    mob.remove();
                } else if (kindOf(mob) != null) {
                    dress(mob);
                }
            }
        }
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::stepBolts, 1L, 1L);
        mender = Bukkit.getScheduler().runTaskTimer(plugin, () -> mend(Bukkit.getCurrentTick()), MEND_PERIOD, MEND_PERIOD);
    }

    // ---- spawn contract ----

    /** "custodian", "scribe" or null. Only mobs of the right base type count. */
    static String kindOf(Entity entity) {
        if (!(entity instanceof Mob mob)) {
            return null;
        }
        String kind = mob.getPersistentDataContainer().get(BoundKeys.ENEMY, PersistentDataType.STRING);
        if (BoundKeys.CUSTODIAN.equals(kind) && mob instanceof Zombie) {
            return kind;
        }
        if (BoundKeys.SCRIBE.equals(kind) && mob instanceof Evoker) {
            return kind;
        }
        return null;
    }

    static boolean isPage(Entity entity) {
        return entity instanceof Vex && entity.getPersistentDataContainer().has(BoundKeys.PAGE, PersistentDataType.STRING);
    }

    /** Dress (if needed) and (re)install the brain. Returns null if the mob is not marked. */
    BoundBrain dress(Mob mob) {
        String kind = kindOf(mob);
        if (kind == null || mob.isDead()) {
            return null;
        }
        Dresser.dress(mob, kind, tuning);
        return install(mob, kind);
    }

    /** Dress a marked mob unless it already has a live brain. */
    BoundBrain ensure(Mob mob) {
        BoundBrain existing = brains.get(mob.getUniqueId());
        return existing != null ? existing : dress(mob);
    }

    private BoundBrain install(Mob mob, String kind) {
        BoundBrain old = brains.remove(mob.getUniqueId());
        if (old != null) {
            old.forget();
        }
        MobGoals goals = Bukkit.getMobGoals();
        goals.removeGoal(mob, BoundBrain.KEY);
        BoundBrain brain = BoundKeys.CUSTODIAN.equals(kind)
                ? new CustodianBrain(this, (Zombie) mob)
                : new ScribeBrain(this, (Evoker) mob);
        goals.addGoal(mob, 1, brain);
        brains.put(mob.getUniqueId(), brain);
        StaggerHub.register(mob, (by, amount) -> {
            if (brain instanceof ScribeBrain scribe && InkBolt.applying != null
                    && InkBolt.applying.owner() == scribe && amount.isInfinite()) {
                // A Watcher's Blade parry of the bolt's damage: the bolt flies back instead.
                InkBolt.applying.reflect(by);
                return;
            }
            brain.poiseHit(amount, now());
        });
        return brain;
    }

    @EventHandler
    public void onLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (isPage(entity)) {
                entity.remove();
            } else if (entity instanceof Mob mob && kindOf(mob) != null) {
                ensureLater(mob);
            }
        }
    }

    @EventHandler
    public void onAdd(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof Mob mob && kindOf(mob) != null && !brains.containsKey(mob.getUniqueId())) {
            ensureLater(mob);
        }
    }

    /**
     * Dressing changes size (adult, SCALE) and position, which the server refuses
     * while the entity's chunk section is still being added. Wait one tick.
     */
    private void ensureLater(Mob mob) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (mob.isValid() && !brains.containsKey(mob.getUniqueId())) {
                ensure(mob);
            }
        });
    }

    /** Catch-all: unload, despawn, /kill, plugin removal. Brains come back when the mob loads again. */
    @EventHandler
    public void onRemove(EntityRemoveFromWorldEvent event) {
        Entity e = event.getEntity();
        if (brains.containsKey(e.getUniqueId())) {
            forget(e, false);
        }
        PageBrain page = pages.get(e.getUniqueId());
        if (page != null) {
            dissolvePage(page, false);
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        BoundBrain brain = brains.get(dead.getUniqueId());
        if (brain != null || kindOf(dead) != null) {
            String kind = kindOf(dead);
            if (BoundKeys.CUSTODIAN.equals(kind)) {
                BoundLoot.custodian(event.getDrops(), tuning.custodian(), ThreadLocalRandom.current());
            } else if (BoundKeys.SCRIBE.equals(kind)) {
                BoundLoot.scribe(event.getDrops(), tuning.scribe(), ThreadLocalRandom.current());
            }
            forget(dead, true);
            return;
        }
        PageBrain page = pages.get(dead.getUniqueId());
        if (page != null || isPage(dead)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            if (page != null) {
                dissolvePage(page, true);
            }
        }
    }

    /** Bound never become drowned (or anything else). */
    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent event) {
        if (kindOf(event.getEntity()) != null || isPage(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        melee.forgetTarget(event.getPlayer().getUniqueId());
        ranged.forgetTarget(event.getPlayer().getUniqueId());
    }

    /** Hitting an Ink Bolt (its interaction hitbox) sends it back. */
    @EventHandler(ignoreCancelled = true)
    public void onSwing(PrePlayerAttackEntityEvent event) {
        InkBolt bolt = boltOf(event.getAttacked());
        if (bolt != null) {
            event.setCancelled(true);
            bolt.reflect(event.getPlayer());
        }
    }

    // ---- lookup ----

    BoundBrain brain(Entity entity) {
        return entity == null ? null : brains.get(entity.getUniqueId());
    }

    PageBrain page(Entity entity) {
        return entity == null ? null : pages.get(entity.getUniqueId());
    }

    Collection<BoundBrain> brains() {
        return Collections.unmodifiableCollection(brains.values());
    }

    Collection<PageBrain> pages() {
        return Collections.unmodifiableCollection(pages.values());
    }

    List<InkBolt> bolts() {
        return Collections.unmodifiableList(bolts);
    }

    InkBolt boltOf(Entity entity) {
        for (InkBolt bolt : bolts) {
            if (bolt.owns(entity)) {
                return bolt;
            }
        }
        return null;
    }

    /**
     * A Scribe of the same group within the escort range, for a Custodian to
     * shield. Same group: equal {@code violetarchive:group} strings, or both
     * without one.
     */
    ScribeBrain escortFor(CustodianBrain custodian) {
        Location at = custodian.mob().getLocation();
        String group = custodian.group();
        ScribeBrain best = null;
        double bestDist = Double.MAX_VALUE;
        double range = tuning.custodian().escortRange();
        for (BoundBrain brain : brains.values()) {
            if (!(brain instanceof ScribeBrain scribe) || !scribe.mob().isValid()
                    || scribe.mob().getWorld() != at.getWorld()) {
                continue;
            }
            String other = scribe.group();
            if (group == null ? other != null : !group.equals(other)) {
                continue;
            }
            double d = scribe.mob().getLocation().distanceSquared(at);
            if (d <= range * range && d < bestDist) {
                bestDist = d;
                best = scribe;
            }
        }
        return best;
    }

    // ---- ink bolts ----

    InkBolt launchBolt(ScribeBrain owner, Location from, Vector dir, LivingEntity target) {
        InkBolt bolt = new InkBolt(this, owner, from, dir, target);
        bolts.add(bolt);
        return bolt;
    }

    boolean hasBolt(ScribeBrain owner) {
        for (InkBolt bolt : bolts) {
            if (bolt.owner() == owner && !bolt.done() && !bolt.reflected()) {
                return true;
            }
        }
        return false;
    }

    /** Called by a bolt when it ends: frees the Scribe's ranged token. */
    void boltFinished(InkBolt bolt) {
        bolts.remove(bolt);
        if (!bolt.reflected()) {
            ranged.release(bolt.owner().evoker().getUniqueId());
        }
    }

    void stepBolts() {
        for (InkBolt bolt : new ArrayList<>(bolts)) {
            bolt.step();
        }
    }

    // ---- pages ----

    int pagesOf(ScribeBrain owner) {
        int n = 0;
        for (PageBrain page : pages.values()) {
            if (page.owner() == owner && page.vex().isValid()) {
                n++;
            }
        }
        return n;
    }

    PageBrain spawnPage(ScribeBrain owner, Location at) {
        BoundTuning.Page t = tuning.page();
        World world = at.getWorld();
        Vex vex = world.spawn(at, Vex.class, v -> {
            v.getPersistentDataContainer().set(BoundKeys.PAGE, PersistentDataType.STRING,
                    owner.mob().getUniqueId().toString());
            v.setPersistent(false);
            v.setRemoveWhenFarAway(true);
            v.setInvisible(true);
            v.setCanPickupItems(false);
            v.getEquipment().clear();
            v.customName(net.kyori.adventure.text.Component.translatable("entity.violetarchive.page", "Page"));
            v.setCustomNameVisible(false);
            v.setLimitedLifetime(true);
            v.setLimitedLifetimeTicks(t.lifeTicks());
            AttributeInstance max = v.getAttribute(Attribute.MAX_HEALTH);
            if (max != null) {
                max.setBaseValue(t.health());
            }
            v.setHealth(t.health());
        });
        if (!vex.isValid()) {
            return null;
        }
        vex.setSummoner(owner.mob());
        ItemDisplay paper = world.spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.PAPER));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setTransformation(PageBrain.pose(0));
            Transients.tag(d);
        });
        vex.addPassenger(paper);
        Bukkit.getMobGoals().removeAllGoals(vex);
        PageBrain brain = new PageBrain(this, vex, paper, owner);
        Bukkit.getMobGoals().addGoal(vex, 1, brain);
        pages.put(vex.getUniqueId(), brain);
        StaggerHub.register(vex, (by, amount) -> brain.stagger(now()));
        world.spawnParticle(Particle.ITEM, at, 6, 0.2, 0.2, 0.2, 0.05, new ItemStack(Material.PAPER));
        return brain;
    }

    /** The Page crumbles: poof and paper scraps (fx), its sheet and body removed. */
    void dissolvePage(PageBrain page, boolean fx) {
        pages.remove(page.id());
        Vex vex = page.vex();
        StaggerHub.unregister(vex);
        melee.release(vex.getUniqueId());
        Transients.remove(page.paper());
        for (Entity rider : vex.getPassengers()) {
            if (Transients.isTransient(rider)) {
                Transients.remove(rider);
            }
        }
        if (fx && vex.getWorld() != null) {
            Location at = vex.getLocation().add(0, 0.4, 0);
            vex.getWorld().spawnParticle(Particle.POOF, at, 6, 0.15, 0.15, 0.15, 0.02);
            vex.getWorld().spawnParticle(Particle.ITEM, at, 10, 0.2, 0.2, 0.2, 0.08, new ItemStack(Material.PAPER));
            vex.getWorld().playSound(at, Sound.ITEM_BOOK_PAGE_TURN, SoundCategory.HOSTILE, 0.8f, 1.6f);
        }
        if (vex.isValid()) {
            vex.remove();
        }
    }

    private void dissolvePagesOf(ScribeBrain owner, boolean fx) {
        for (PageBrain page : new ArrayList<>(pages.values())) {
            if (page.owner() == owner) {
                dissolvePage(page, fx);
            }
        }
    }

    // ---- forgetting ----

    /** Stop managing a Bound: tokens, hub, bolts and Pages go with it. */
    void forget(Entity entity, boolean fx) {
        BoundBrain brain = brains.remove(entity.getUniqueId());
        StaggerHub.unregister(entity);
        melee.release(entity.getUniqueId());
        if (brain != null) {
            brain.forget();
            if (brain instanceof ScribeBrain scribe) {
                for (InkBolt bolt : new ArrayList<>(bolts)) {
                    if (bolt.owner() == scribe) {
                        bolt.fizzle("owner");
                    }
                }
                dissolvePagesOf(scribe, fx);
            }
        }
        ranged.release(entity.getUniqueId());
    }

    // ---- leash mend ----

    /** No player within the reset radius for the reset time: health slowly refills, rage ends when full. */
    void mend(long now) {
        double perStep = tuning.resetHealPerSecond() * MEND_PERIOD / 20.0;
        for (BoundBrain brain : new ArrayList<>(brains.values())) {
            Mob mob = brain.mob();
            if (!mob.isValid()) {
                continue;
            }
            boolean near = false;
            for (Player p : mob.getLocation().getNearbyPlayers(tuning.resetRadius())) {
                if (BoundBrain.eligible(p)) {
                    near = true;
                    break;
                }
            }
            if (near) {
                brain.lastPlayerNear = now;
                continue;
            }
            if (!Leash.shouldMend(now - brain.lastPlayerNear, tuning.resetTicks())) {
                continue;
            }
            AttributeInstance max = mob.getAttribute(Attribute.MAX_HEALTH);
            if (max == null) {
                continue;
            }
            if (mob.getHealth() < max.getValue()) {
                mob.setHealth(Math.min(max.getValue(), mob.getHealth() + perStep));
            } else if (brain instanceof CustodianBrain custodian) {
                custodian.calm();
            }
            brain.poise().reset();
        }
    }

    // ---- shutdown ----

    void shutdown() {
        if (ticker != null) {
            ticker.cancel();
        }
        if (mender != null) {
            mender.cancel();
        }
        for (InkBolt bolt : new ArrayList<>(bolts)) {
            bolt.remove();
        }
        bolts.clear();
        for (PageBrain page : new ArrayList<>(pages.values())) {
            dissolvePage(page, false);
        }
        MobGoals goals = Bukkit.getMobGoals();
        for (BoundBrain brain : new ArrayList<>(brains.values())) {
            Mob mob = brain.mob();
            brain.forget();
            StaggerHub.unregister(mob);
            if (mob.isValid()) {
                goals.removeGoal(mob, BoundBrain.KEY);
            }
        }
        brains.clear();
        melee.clear();
        ranged.clear();
    }
}
