package violetarchive.boss;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.util.Vector;
import violetarchive.combat.CombatDamage;
import violetarchive.combat.EncounterBar;
import violetarchive.combat.GroundMarker;
import violetarchive.combat.Poise;
import violetarchive.combat.StaggerHub;
import violetarchive.fx.Signals;

/**
 * The brain of one Purpur Watcher: a state machine ticked by the module's
 * shared timer while a player is near (see {@link WatcherState}). It owns the
 * watcher's poise, orbit shards, boss bar, lifted blocks and ground marker,
 * and guarantees every lifted block goes back when the fight ends in any way
 * (leash, death, unload, disable).
 */
final class Encounter {
    private final WatcherModule module;
    private final Shulker watcher;
    private final WatcherConfig cfg;
    private final Poise poise;
    private final Orbit orbit;
    private final EncounterBar bar;
    private final List<LiftedBlock> lifted = new ArrayList<>();
    private final List<LiftedBlock> volley = new ArrayList<>();
    private final Deque<AttackKind> recent = new ArrayDeque<>();
    private final List<AttackKind> history = new ArrayList<>();
    private final List<LivingEntity> testTargets = new ArrayList<>();
    private final Set<UUID> waveHit = new HashSet<>();
    private List<LivingEntity> targets = List.of();
    private WatcherState state = WatcherState.DORMANT;
    private AttackKind current;
    private int ticksInState;
    private long age;
    private int phase = 1;
    private int closeTicks;
    private int leashTicks;
    private int restTicks;
    private int recoveryTicks;
    private long lastRelease;
    private boolean autopilot = true;
    private GroundMarker marker;
    private double groundY;
    private double waveRadius;

    Encounter(WatcherModule module, Shulker watcher, WatcherConfig cfg) {
        this.module = module;
        this.watcher = watcher;
        this.cfg = cfg;
        this.poise = new Poise(cfg.poiseMax(), cfg.poiseRegenDelay(), cfg.poiseRegenPerTick());
        this.orbit = new Orbit(watcher, 4);
        this.bar = new EncounterBar(Component.translatable("entity.violetarchive.purpur_watcher", "Purpur Watcher"),
                BossBar.Color.PURPLE, BossBar.Overlay.NOTCHED_10, cfg.barRadius());
        this.phase = healthFraction() <= cfg.phaseTwoFraction() ? 2 : 1;
        if (phase == 2) {
            bar.bar().color(BossBar.Color.PINK);
        }
    }

    // ----------------------------------------------------------------- accessors

    Shulker watcher() {
        return watcher;
    }

    WatcherConfig config() {
        return cfg;
    }

    Orbit orbit() {
        return orbit;
    }

    WatcherState state() {
        return state;
    }

    int phase() {
        return phase;
    }

    double poiseFraction() {
        return poise.fraction();
    }

    List<LiftedBlock> lifted() {
        return lifted;
    }

    List<AttackKind> history() {
        return history;
    }

    EncounterBar bar() {
        return bar;
    }

    GroundMarker marker() {
        return marker;
    }

    boolean active() {
        return state != WatcherState.DORMANT;
    }

    /** Targets this tick: survival/adventure players in range, plus debug test targets. */
    List<LivingEntity> targets() {
        return targets;
    }

    void setAutopilot(boolean autopilot) {
        this.autopilot = autopilot;
    }

    /** Debug/selftest: non-player targets the brain treats like players. */
    void setTestTargets(Collection<? extends LivingEntity> entities) {
        testTargets.clear();
        testTargets.addAll(entities);
        refreshTargets();
    }

    boolean invulnerable() {
        return state == WatcherState.PHASE_SHIFT;
    }

    /** Damage multiplier for hits taken in the current state. */
    double damageMultiplier() {
        return switch (state) {
            case EXPOSED -> cfg.exposedMultiplier();
            case STAGGER -> cfg.staggerMultiplier();
            default -> 1.0;
        };
    }

    double healthFraction() {
        return watcher.getHealth() / maxHealth();
    }

    private double maxHealth() {
        var attr = watcher.getAttribute(Attribute.MAX_HEALTH);
        return attr == null ? 30 : attr.getValue();
    }

    private Location core() {
        return watcher.getLocation().add(0, 0.5, 0);
    }

    // ----------------------------------------------------------------- lifecycle

    /** Wakes the watcher: orbit appears, first attack after a short delay. */
    void activate() {
        if (state != WatcherState.DORMANT) {
            return;
        }
        refreshTargets();
        orbit.spawn();
        setState(WatcherState.IDLE);
        restTicks = cfg.firstAttackDelay();
        leashTicks = 0;
        module.markActive(this);
    }

    /** Back to sleep: nothing ticks, orbit removed, bar hidden. */
    void deactivate() {
        interrupt();
        restoreAll();
        orbit.remove();
        bar.hideAll();
        watcher.setPeek(0);
        state = WatcherState.DORMANT;
        ticksInState = 0;
        module.markInactive(this);
    }

    /** Unload / disable: put everything back, remove visuals, leave the hub. */
    void cleanup() {
        interrupt();
        restoreAll();
        orbit.remove();
        bar.hideAll();
        StaggerHub.unregister(watcher);
        state = WatcherState.DORMANT;
    }

    /** Death: shards collapse into the shell, burst, sound; then cleanup. */
    void die() {
        interrupt();
        restoreAll();
        bar.hideAll();
        StaggerHub.unregister(watcher);
        Location at = core();
        World w = at.getWorld();
        w.spawnParticle(Particle.END_ROD, at, 40, 0.3, 0.4, 0.3, 0.12);
        w.spawnParticle(Particle.BLOCK, at, 40, 0.4, 0.4, 0.4, 0.1, Material.AMETHYST_BLOCK.createBlockData());
        Signals.arcane(at, 20);
        w.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_BREAK, SoundCategory.HOSTILE, 1.5f, 0.6f);
        w.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.HOSTILE, 1.5f, 0.5f);
        if (orbit.spawned()) {
            orbit.collapse();
            module.later(8, () -> {
                Location end = at.clone();
                end.getWorld().spawnParticle(Particle.END_ROD, end, 24, 0.2, 0.2, 0.2, 0.2);
                end.getWorld().playSound(end, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.HOSTILE, 1.2f, 1.4f);
                orbit.remove();
            });
        }
        state = WatcherState.DORMANT;
    }

    /** Leash: full heal, phase one, blocks back, bar hidden, shards regrow. */
    void reset() {
        interrupt();
        restoreAll();
        watcher.setHealth(maxHealth());
        phase = 1;
        poise.reset();
        orbit.regrow();
        bar.bar().color(BossBar.Color.PURPLE);
        bar.hideAll();
        recent.clear();
        closeTicks = 0;
        leashTicks = 0;
        Signals.mend(core(), 12);
        watcher.getWorld().playSound(core(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.HOSTILE, 1f, 1.2f);
        if (state != WatcherState.DORMANT) {
            setState(WatcherState.IDLE);
            restTicks = cfg.firstAttackDelay();
        }
    }

    // ----------------------------------------------------------------- tick

    void tick() {
        if (!watcher.isValid()) {
            module.forget(this, false);
            return;
        }
        age++;
        ticksInState++;
        refreshTargets();
        leashTicks = anyoneWithin(cfg.leashRadius()) ? 0 : leashTicks + 1;
        if (leashTicks >= cfg.leashTicks()) {
            reset();
            deactivate();
            return;
        }
        if (targets.isEmpty() && pristine()) {
            deactivate();
            return;
        }
        poise.tick();
        tickLifted();
        orbit.tick(age);
        if (age % 10 == 0) {
            bar.update(watcher);
        }
        closeTicks = nearestDistance() <= cfg.slam().triggerRadius() ? closeTicks + 1 : 0;
        if (phase == 1 && state != WatcherState.PHASE_SHIFT && healthFraction() <= cfg.phaseTwoFraction()) {
            startPhaseShift();
        }
        switch (state) {
            case IDLE -> tickIdle();
            case WINDUP -> tickWindup();
            case ACTIVE -> tickActive();
            case RECOVERY -> {
                if (ticksInState >= recoveryTicks) {
                    toIdle(cfg.restTicks());
                }
            }
            case EXPOSED -> {
                if (ticksInState % 5 == 0) {
                    watcher.getWorld().spawnParticle(Particle.ENCHANT, core(), 6, 0.3, 0.3, 0.3, 0.4);
                }
                if (ticksInState >= cfg.slam().exposedTicks()) {
                    toIdle(cfg.restTicks());
                }
            }
            case STAGGER -> {
                if (ticksInState % 5 == 0) {
                    watcher.getWorld().spawnParticle(Particle.CRIT, core(), 6, 0.3, 0.4, 0.3, 0.1);
                }
                if (ticksInState >= cfg.staggerTicks()) {
                    poise.reset();
                    toIdle(cfg.restTicks());
                }
            }
            case PHASE_SHIFT -> tickPhaseShift();
            case DORMANT -> {
            }
        }
    }

    private boolean pristine() {
        return phase == 1 && watcher.getHealth() >= maxHealth() - 0.01 && lifted.isEmpty()
                && marker == null && (state == WatcherState.IDLE || state == WatcherState.DORMANT);
    }

    private void refreshTargets() {
        List<LivingEntity> out = new ArrayList<>();
        Location at = watcher.getLocation();
        double r = cfg.activationRadius();
        for (Player p : at.getNearbyPlayers(r)) {
            if (fighter(p)) {
                out.add(p);
            }
        }
        testTargets.removeIf(e -> !e.isValid());
        for (LivingEntity e : testTargets) {
            if (e.getWorld().equals(at.getWorld()) && e.getLocation().distanceSquared(at) <= r * r) {
                out.add(e);
            }
        }
        targets = out;
    }

    /** A living survival/adventure player: only they wake the Watcher or hold its leash. */
    private static boolean fighter(Player p) {
        return !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    /** Spectators and creative players do not hold the leash (they could never end the fight). */
    private boolean anyoneWithin(double radius) {
        Location at = watcher.getLocation();
        for (Player p : at.getNearbyPlayers(radius)) {
            if (fighter(p)) {
                return true;
            }
        }
        for (LivingEntity e : testTargets) {
            if (e.isValid() && e.getWorld().equals(at.getWorld()) && e.getLocation().distanceSquared(at) <= radius * radius) {
                return true;
            }
        }
        return false;
    }

    LivingEntity nearestTarget(Location from, double maxDistance) {
        LivingEntity best = null;
        double bestD = maxDistance * maxDistance;
        for (LivingEntity t : targets) {
            if (!t.isValid() || !t.getWorld().equals(from.getWorld())) {
                continue;
            }
            double d = t.getLocation().distanceSquared(from);
            if (d <= bestD) {
                bestD = d;
                best = t;
            }
        }
        return best;
    }

    private double nearestDistance() {
        LivingEntity t = nearestTarget(watcher.getLocation(), 1000);
        return t == null ? Double.MAX_VALUE : t.getLocation().distance(watcher.getLocation());
    }

    private void setState(WatcherState next) {
        state = next;
        ticksInState = 0;
        float peek = switch (next) {
            case IDLE -> 0.25f;
            case WINDUP, PHASE_SHIFT -> 0f;
            case ACTIVE -> current == AttackKind.HURL ? 0.3f : 0f;
            case RECOVERY -> 0.5f;
            case EXPOSED, STAGGER -> 1f;
            case DORMANT -> 0f;
        };
        watcher.setPeek(peek);
    }

    private void toIdle(int rest) {
        current = null;
        restTicks = rest;
        setState(WatcherState.IDLE);
    }

    // ----------------------------------------------------------------- choosing

    private void tickIdle() {
        if (!autopilot || ticksInState < restTicks || targets.isEmpty()) {
            return;
        }
        double dist = nearestDistance();
        boolean canLift = module.liftables().any(watcher, cfg.hurl().liftRadius(), cfg.hurl().minLiftDistance(), holes());
        AttackPicker.Rules rules = new AttackPicker.Rules(cfg.hurl().targetRange(), cfg.slam().triggerRadius(),
                cfg.slam().triggerTicks(), cfg.wave().maxRadius(), cfg.wave().chance());
        AttackKind kind = AttackPicker.pick(new AttackPicker.Situation(phase, dist, closeTicks, canLift,
                List.copyOf(recent)), rules, ThreadLocalRandom.current().nextDouble());
        if (kind == null) {
            recent.clear();
            Signals.arcane(core(), 6);
            toIdle(cfg.restTicks() * 2);
            return;
        }
        start(kind);
    }

    private List<Block> holes() {
        List<Block> out = new ArrayList<>();
        for (LiftedBlock lb : lifted) {
            out.add(lb.hole());
        }
        return out;
    }

    /** Debug: start an attack now, whatever the brain would choose. */
    boolean force(AttackKind kind) {
        activate();
        if (state == WatcherState.PHASE_SHIFT) {
            return false;
        }
        interrupt();
        if (state != WatcherState.IDLE) {
            toIdle(cfg.restTicks());
        }
        return start(kind);
    }

    /** Debug: drop to the phase-two threshold and play the transition. */
    void forcePhaseShift() {
        activate();
        double threshold = maxHealth() * cfg.phaseTwoFraction();
        if (watcher.getHealth() > threshold) {
            watcher.setHealth(Math.max(1, threshold - 0.5));
        }
        if (phase == 1) {
            startPhaseShift();
        }
    }

    private boolean start(AttackKind kind) {
        current = kind;
        groundY = findGroundY();
        switch (kind) {
            case HURL -> {
                int count = phase >= 2 ? cfg.hurl().maxBlocksPhaseTwo() : 1;
                List<Block> picks = module.liftables().pick(watcher, cfg.hurl().liftRadius(),
                        cfg.hurl().minLiftDistance(), count, holes());
                if (picks.isEmpty()) {
                    toIdle(cfg.restTicks());
                    return false;
                }
                volley.clear();
                for (int i = 0; i < picks.size(); i++) {
                    long release = age + cfg.hurl().windupTicks() + (long) i * cfg.hurl().volleyGapTicks();
                    LiftedBlock lb = LiftedBlock.lift(picks.get(i), age, release, cfg.hurl().aimLockTicks());
                    lifted.add(lb);
                    volley.add(lb);
                    orbit.bind(lb);
                    lastRelease = release;
                }
                Signals.arcane(core(), 10);
            }
            case SLAM -> {
                marker = GroundMarker.grow(module.plugin(), groundCenter(), cfg.slam().radius(),
                        Material.RED_STAINED_GLASS, cfg.slam().windupTicks());
                Signals.heavyHum(core());
            }
            case WAVE -> {
                orbit.setAligned(true);
                Signals.arcane(core(), 10);
            }
        }
        recent.addFirst(kind);
        while (recent.size() > 2) {
            recent.removeLast();
        }
        history.add(kind);
        setState(WatcherState.WINDUP);
        return true;
    }

    private double findGroundY() {
        Block cur = watcher.getLocation().getBlock();
        for (int i = 0; i < 5; i++) {
            if (cur.getRelative(BlockFace.DOWN).getType().isSolid()) {
                return cur.getY();
            }
            cur = cur.getRelative(BlockFace.DOWN);
        }
        return watcher.getLocation().getBlockY();
    }

    private Location groundCenter() {
        Location at = watcher.getLocation();
        return new Location(at.getWorld(), at.getX(), groundY, at.getZ());
    }

    // ----------------------------------------------------------------- attacks

    private void tickWindup() {
        switch (current) {
            case HURL -> {
                if (volley.stream().allMatch(LiftedBlock::finished)) {
                    recover(cfg.hurl().recoveryTicks());
                } else if (volley.stream().anyMatch(LiftedBlock::released)) {
                    setState(WatcherState.ACTIVE);
                }
            }
            case SLAM -> {
                Location c = groundCenter().add(0, 0.1, 0);
                if (ticksInState % 5 == 0) {
                    Signals.ring(c, cfg.slam().radius(), Signals.DANGER, 36);
                    Signals.unblockable(core(), 6);
                }
                if (ticksInState == cfg.slam().windupTicks() / 2) {
                    Signals.heavyHum(core());
                }
                if (ticksInState >= cfg.slam().windupTicks()) {
                    slamHit();
                    setState(WatcherState.ACTIVE);
                }
            }
            case WAVE -> {
                Location c = groundCenter().add(0, 0.1, 0);
                if (ticksInState % 3 == 0) {
                    Signals.charge(core(), ticksInState / (float) cfg.wave().windupTicks());
                    Signals.ring(c, 1.0, Signals.VIOLET, 16);
                    Signals.arcane(c, 4);
                }
                if (ticksInState >= cfg.wave().windupTicks()) {
                    orbit.setAligned(false);
                    waveRadius = 0.5;
                    waveHit.clear();
                    watcher.getWorld().playSound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.HOSTILE, 1.5f, 0.7f);
                    setState(WatcherState.ACTIVE);
                }
            }
        }
    }

    private void tickActive() {
        switch (current) {
            case HURL -> {
                if (age >= lastRelease || volley.stream().allMatch(LiftedBlock::finished)) {
                    recover(cfg.hurl().recoveryTicks());
                }
            }
            case SLAM -> {
                if (ticksInState >= 2) {
                    current = AttackKind.SLAM;
                    setState(WatcherState.EXPOSED);
                }
            }
            case WAVE -> tickWave();
        }
    }

    private void recover(int ticks) {
        recoveryTicks = ticks;
        setState(WatcherState.RECOVERY);
    }

    private void slamHit() {
        Location c = groundCenter();
        double r = cfg.slam().radius();
        for (LivingEntity t : targets) {
            Location f = t.getLocation();
            double dx = f.getX() - c.getX();
            double dz = f.getZ() - c.getZ();
            double dy = f.getY() - groundY;
            if (dx * dx + dz * dz <= r * r && dy >= -1 && dy <= 2.5) {
                CombatDamage.hitFrom(watcher, c, t, cfg.slam().damage(), false);
                CombatDamage.pushAway(t, c, cfg.slam().knockback());
            }
        }
        if (marker != null) {
            marker.remove();
            marker = null;
        }
        World w = c.getWorld();
        var ground = c.clone().subtract(0, 0.5, 0).getBlock().getBlockData();
        for (double ring = 1; ring <= r; ring += 1) {
            for (int i = 0; i < 8 + ring * 4; i++) {
                double a = Math.PI * 2 * i / (8 + ring * 4);
                Signals.groundCrack(c.clone().add(Math.cos(a) * ring, 0.1, Math.sin(a) * ring), ground, 3);
            }
        }
        w.playSound(c, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 1.5f, 0.6f);
        w.playSound(c, Sound.BLOCK_AMETHYST_BLOCK_BREAK, SoundCategory.HOSTILE, 1.5f, 0.5f);
    }

    private void tickWave() {
        double prev = waveRadius;
        waveRadius = Math.min(cfg.wave().maxRadius(), waveRadius + cfg.wave().speed());
        Location c = groundCenter();
        int points = Math.max(24, (int) (waveRadius * 12));
        Signals.ring(c.clone().add(0, 0.15, 0), waveRadius, Signals.VIOLET, points);
        if (ticksInState % 2 == 0) {
            Signals.ring(c.clone().add(0, cfg.wave().height(), 0), waveRadius, Signals.PALE, points / 2);
        }
        if (ticksInState % 4 == 0) {
            watcher.getWorld().playSound(c, Sound.BLOCK_AMETHYST_CLUSTER_STEP, SoundCategory.HOSTILE, 1f, 1.2f);
        }
        double half = cfg.wave().bandWidth() / 2;
        for (LivingEntity t : targets) {
            if (waveHit.contains(t.getUniqueId())) {
                continue;
            }
            Location f = t.getLocation();
            double dist = Math.hypot(f.getX() - c.getX(), f.getZ() - c.getZ());
            if (RingBand.hits(prev, waveRadius, half, dist, f.getY(), groundY, cfg.wave().height(), t.isOnGround())) {
                waveHit.add(t.getUniqueId());
                CombatDamage.hitFrom(watcher, c, t, cfg.wave().damage(), false);
            }
        }
        if (waveRadius >= cfg.wave().maxRadius()) {
            recover(cfg.wave().recoveryTicks());
        }
    }

    // ----------------------------------------------------------------- phase two

    private void startPhaseShift() {
        interrupt();
        current = null;
        setState(WatcherState.PHASE_SHIFT);
        bar.bar().color(BossBar.Color.PINK);
        Location at = core();
        for (LivingEntity t : targets) {
            if (t.getLocation().distanceSquared(at) <= cfg.phaseShiftPushRadius() * cfg.phaseShiftPushRadius()) {
                CombatDamage.pushAway(t, at, cfg.phaseShiftPush());
            }
        }
        Signals.ring(groundCenter().add(0, 0.2, 0), 2.0, Signals.VIOLET, 32);
        Signals.heavyHum(at);
        watcher.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.HOSTILE, 2f, 0.5f);
    }

    private void tickPhaseShift() {
        int half = cfg.phaseShiftTicks() / 2;
        Location at = core();
        if (ticksInState < half && ticksInState % 4 == 0) {
            Signals.arcane(at, 8);
            Signals.charge(at, ticksInState / (float) half);
        }
        if (ticksInState == half) {
            watcher.setPeek(1f);
            World w = at.getWorld();
            w.spawnParticle(Particle.BLOCK, at, 50, 0.6, 0.6, 0.6, 0.2, Material.AMETHYST_BLOCK.createBlockData());
            w.spawnParticle(Particle.END_ROD, at, 30, 0.4, 0.5, 0.4, 0.15);
            w.playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.HOSTILE, 2f, 0.6f);
            w.playSound(at, Sound.ENTITY_SHULKER_AMBIENT, SoundCategory.HOSTILE, 2f, 0.5f);
            for (LivingEntity t : targets) {
                if (t.getLocation().distanceSquared(at) <= cfg.phaseShiftPushRadius() * cfg.phaseShiftPushRadius()) {
                    CombatDamage.pushAway(t, at, cfg.phaseShiftPush() * 0.6);
                }
            }
        }
        if (ticksInState >= cfg.phaseShiftTicks()) {
            phase = 2;
            toIdle(cfg.restTicks());
        }
    }

    // ----------------------------------------------------------------- poise

    /** Poise damage from any source; {@code Double.POSITIVE_INFINITY} = guaranteed stagger. */
    void poiseHit(Player by, double amount) {
        activate();
        if (state == WatcherState.PHASE_SHIFT || state == WatcherState.STAGGER) {
            return;
        }
        boolean broke = Double.isInfinite(amount) || poise.damage(amount);
        if (broke) {
            stagger();
        }
    }

    private void stagger() {
        interrupt();
        current = null;
        poise.reset();
        setState(WatcherState.STAGGER);
        orbit.knockDown();
        Signals.stagger(core());
    }

    /** A lifted block was hit (melee on its hitbox or an arrow through it). */
    void shatter(LiftedBlock block, Player by) {
        if (block.finished() || !lifted.contains(block)) {
            return;
        }
        Location at = block.location();
        block.finish(true);
        orbit.release(block);
        Signals.success(at);
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 1.2f, 1.3f);
        poiseHit(by, cfg.shatterPoise());
    }

    /** Lifted block owning this interaction hitbox, or null. */
    LiftedBlock byHitbox(UUID hitbox) {
        for (LiftedBlock lb : lifted) {
            if (lb.hitbox() != null && lb.hitbox().getUniqueId().equals(hitbox)) {
                return lb;
            }
        }
        return null;
    }

    private void tickLifted() {
        if (lifted.isEmpty()) {
            return;
        }
        for (LiftedBlock lb : List.copyOf(lifted)) {
            if (!lb.finished()) {
                checkArrows(lb);
            }
            if (lb.finished() || lb.tick(this, age)) {
                lifted.remove(lb);
                orbit.release(lb);
            }
        }
    }

    private void checkArrows(LiftedBlock lb) {
        Location at = lb.location();
        Vector c = lb.center();
        double reach = cfg.hurl().arrowShatterDistance();
        for (AbstractArrow arrow : at.getWorld().getNearbyEntitiesByType(AbstractArrow.class, at, 5)) {
            if (arrow.isInBlock() || arrow.getShooter() == watcher) {
                continue;
            }
            Vector p = arrow.getLocation().toVector();
            Vector v = arrow.getVelocity();
            if (StraightFlight.distanceToSegment(c, p.clone().subtract(v), p.clone().add(v)) <= reach) {
                ProjectileSource shooter = arrow.getShooter();
                shatter(lb, shooter instanceof Player p2 ? p2 : null);
                return;
            }
        }
    }

    /** Cancels the attack in progress: unreleased blocks go back, marker removed. In-flight blocks keep flying. */
    void interrupt() {
        for (LiftedBlock lb : List.copyOf(lifted)) {
            if (!lb.released()) {
                lb.finish(true);
                lifted.remove(lb);
                orbit.release(lb);
            }
        }
        volley.clear();
        if (marker != null) {
            marker.remove();
            marker = null;
        }
        orbit.setAligned(false);
    }

    /** Every lifted block back in its hole now. */
    void restoreAll() {
        for (LiftedBlock lb : List.copyOf(lifted)) {
            lb.finish(true);
            orbit.release(lb);
        }
        lifted.clear();
        volley.clear();
    }

    /** Restores lifted blocks whose hole is in this chunk (the chunk is unloading). */
    void restoreInChunk(int chunkX, int chunkZ, World world) {
        for (LiftedBlock lb : List.copyOf(lifted)) {
            Block h = lb.hole();
            if (h.getWorld().equals(world) && (h.getX() >> 4) == chunkX && (h.getZ() >> 4) == chunkZ) {
                lb.finish(false);
                lifted.remove(lb);
                volley.remove(lb);
                orbit.release(lb);
            }
        }
    }

    /** Debug crash simulation: lifted entities vanish without restoring (journal remains). */
    void abandonLifted() {
        for (LiftedBlock lb : lifted) {
            lb.abandon();
            orbit.release(lb);
        }
        lifted.clear();
        volley.clear();
    }

    /** Debug: let the next idle tick choose an attack immediately. */
    void skipRest() {
        restTicks = 0;
    }

    /** Debug: drop any attack, put blocks back, stand idle. */
    void calm() {
        interrupt();
        restoreAll();
        if (state != WatcherState.DORMANT) {
            toIdle(cfg.restTicks());
        }
    }

    /** Debug: advance the brain one tick right now (selftest drives it synchronously). */
    void step() {
        tick();
    }

    /** Journaled lifts in the 3x3 loaded chunks around the watcher. */
    int journalNearby() {
        int n = 0;
        int cx = watcher.getLocation().getBlockX() >> 4;
        int cz = watcher.getLocation().getBlockZ() >> 4;
        World w = watcher.getWorld();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (w.isChunkLoaded(cx + dx, cz + dz)) {
                    n += BlockJournal.size(w.getChunkAt(cx + dx, cz + dz));
                }
            }
        }
        return n;
    }

    String describe() {
        StringBuilder s = new StringBuilder();
        Location at = watcher.getLocation();
        s.append("watcher ").append(at.getWorld().getName()).append(' ')
                .append(at.getBlockX()).append(' ').append(at.getBlockY()).append(' ').append(at.getBlockZ())
                .append(" state ").append(state).append(current == null ? "" : "(" + current + ")")
                .append(" t=").append(ticksInState)
                .append(" phase ").append(phase)
                .append(" health ").append(String.format("%.1f/%.1f", watcher.getHealth(), maxHealth()))
                .append(" poise ").append(String.format("%.0f%%", poise.fraction() * 100))
                .append(" lifted ").append(lifted.size())
                .append(" journal ").append(journalNearby())
                .append(" recent ").append(recent)
                .append(" close ").append(closeTicks)
                .append(" leash ").append(leashTicks).append('/').append(cfg.leashTicks())
                .append(" fallen-shards ").append(orbit.fallen())
                .append(" targets ").append(targets.size())
                .append(" autopilot ").append(autopilot);
        return s.toString();
    }
}
