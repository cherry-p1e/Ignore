package violetarchive.bound;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Spellcaster;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import violetarchive.combat.CombatDamage;
import violetarchive.combat.Poise;
import violetarchive.core.Ticks;
import violetarchive.fx.Signals;

/**
 * The Archive Scribe: a fragile caster on an Evoker whose vanilla spells are
 * gone. It keeps 8-12 blocks from its target (retreating at most a couple of
 * blocks), casts only with line of sight, and holds the shared ranged token
 * for its Ink Bolt and Binding Script, so a player faces one projectile at a
 * time from all the Bound.
 *
 * <p>States: IDLE / RETURN / POSITION → BOLT_WINDUP (16t, aim locks 6t
 * before release) → BOLT_WINDOW; CHANNEL (Binding, 40t, broken by any hit or
 * lost sight) → EXHAUSTED; SUMMON (30t) → SUMMON_WINDOW; STAGGER.
 */
final class ScribeBrain extends BoundBrain {
    enum State { IDLE, POSITION, BOLT_WINDUP, BOLT_WINDOW, CHANNEL, EXHAUSTED, SUMMON, SUMMON_WINDOW, STAGGER, RETURN }

    private static final int REPATH_TICKS = 5;

    private final Evoker evoker;
    private final BoundTuning.Scribe t;
    private final List<ScribeAttack> recent = new ArrayList<>(2);
    private State state = State.IDLE;
    private ScribeAttack forcedAttack;
    private LivingEntity castTarget;
    private Location lockedAim;
    private Location retreatAnchor;
    private double retreated;
    private boolean pendingStagger;
    private long lastCastEnd = Ticks.NEVER;
    private long lastBindingEnd = Ticks.NEVER;
    private long lastSummonEnd = Ticks.NEVER;
    private long lastPath = Ticks.NEVER;
    int bolts;
    int bindingsDone;
    int interrupts;
    int summons;
    int staggers;

    ScribeBrain(BoundService service, Evoker evoker) {
        super(service, evoker, new Poise(service.tuning().scribe().poise(),
                service.tuning().scribe().poiseRegenDelay(), service.tuning().scribe().poiseRegen()));
        this.evoker = evoker;
        this.t = tuning.scribe();
    }

    @Override
    String kind() {
        return BoundKeys.SCRIBE;
    }

    @Override
    String stateName() {
        return state.name();
    }

    State state() {
        return state;
    }

    Evoker evoker() {
        return evoker;
    }

    /** Debug: cast this spell next, skipping the picker and cooldowns. */
    void forceAttack(ScribeAttack attack) {
        forcedAttack = attack;
    }

    @Override
    boolean staggered() {
        return state == State.STAGGER;
    }

    // ---- step ----

    @Override
    void step(long now) {
        if (!evoker.isValid()) {
            return;
        }
        steps++;
        poise.tick();
        int age = (int) (now - stateStart);
        switch (state) {
            case BOLT_WINDUP -> boltWindup(now, age);
            case BOLT_WINDOW -> {
                hold();
                faceCastTarget();
                if (age >= t.boltWindow()) {
                    endCast(now);
                }
            }
            case CHANNEL -> channel(now, age);
            case EXHAUSTED -> {
                hold();
                if (age % 8 == 0) {
                    evoker.getWorld().spawnParticle(Particle.SMOKE, evoker.getEyeLocation(), 3, 0.2, 0.1, 0.2, 0.01);
                }
                if (age >= t.bindingExhausted()) {
                    endCast(now);
                }
            }
            case SUMMON -> summon(now, age);
            case SUMMON_WINDOW -> {
                hold();
                if (age >= t.summonWindow()) {
                    endCast(now);
                }
            }
            case STAGGER -> {
                hold();
                if (age % 10 == 0) {
                    evoker.getWorld().spawnParticle(Particle.CRIT, evoker.getEyeLocation(), 4, 0.3, 0.2, 0.3, 0.05);
                }
                if (age >= t.staggerTicks()) {
                    poise.reset();
                    enter(State.POSITION, now);
                }
            }
            default -> position(now);
        }
    }

    private void position(long now) {
        LivingEntity target = engage(now);
        if (returning) {
            setState(State.RETURN, now);
            return;
        }
        if (target == null) {
            setState(State.IDLE, now);
            return;
        }
        setState(State.POSITION, now);
        Location me = evoker.getLocation();
        double dist = horizontal(me, target.getLocation());
        if (dist > t.keepMin() + 1) {
            retreated = 0;
            retreatAnchor = null;
        }
        face(target);
        if (now - lastCastEnd >= t.restTicks() && tryCast(target, dist, now)) {
            return;
        }
        if (now - lastPath < REPATH_TICKS) {
            return;
        }
        lastPath = now;
        switch (KeepRange.decide(dist, t.keepMin(), t.keepMax(), retreated, t.maxRetreat())) {
            case RETREAT -> {
                if (retreatAnchor == null) {
                    retreatAnchor = me.clone();
                }
                retreated = horizontal(me, retreatAnchor);
                Vector away = me.toVector().subtract(target.getLocation().toVector()).setY(0);
                if (away.lengthSquared() < 1.0E-4) {
                    away = new Vector(1, 0, 0);
                }
                double step = Math.max(0.5, t.maxRetreat() - retreated);
                evoker.getPathfinder().moveTo(me.clone().add(away.normalize().multiply(step)), t.moveSpeed());
            }
            case APPROACH -> evoker.getPathfinder().moveTo(target, t.moveSpeed());
            case HOLD -> hold();
        }
    }

    private boolean tryCast(LivingEntity target, double dist, long now) {
        UUID tid = target.getUniqueId();
        UUID me = evoker.getUniqueId();
        boolean flying = service.hasBolt(this);
        boolean token = !flying && (service.ranged().holds(me) || service.ranged().available(tid, now));
        ScribeAttack pick = forcedAttack;
        if (pick == null) {
            pick = ScribePicker.pick(evoker.hasLineOfSight(target), dist, t.bindingRange(), service.pagesOf(this),
                    now - lastSummonEnd >= t.summonCooldown(), now - lastBindingEnd >= t.bindingCooldown(),
                    token, recent, ThreadLocalRandom.current().nextDouble());
        }
        if (pick == null) {
            return false;
        }
        if (pick == ScribeAttack.SUMMON) {
            forcedAttack = null;
            startSummon(target, now);
            return true;
        }
        if (flying || !service.ranged().tryAcquire(tid, me, now)) {
            return false;
        }
        forcedAttack = null;
        if (pick == ScribeAttack.BOLT) {
            startBolt(target, now);
        } else {
            startChannel(target, now);
        }
        return true;
    }

    // ---- ink bolt ----

    private void startBolt(LivingEntity target, long now) {
        castTarget = target;
        lockedAim = null;
        enter(State.BOLT_WINDUP, now);
        hold();
        evoker.setSpell(Spellcaster.Spell.FANGS);
        glowBook(true);
        Signals.projectileRing(evoker.getLocation());
    }

    private void boltWindup(long now, int age) {
        hold();
        LivingEntity target = castTarget;
        int lockAt = t.boltWindup() - t.boltLock();
        if (age < lockAt) {
            if (target != null && target.isValid()) {
                face(target);
            }
        } else if (lockedAim == null) {
            lockedAim = target != null && target.isValid() && target.getWorld() == evoker.getWorld()
                    ? aimPoint(target)
                    : hand().add(evoker.getLocation().getDirection().multiply(8));
            Signals.projectileRing(evoker.getLocation());
        }
        if (age % 2 == 0) {
            Signals.arcane(hand(), 3);
        }
        if (age >= t.boltWindup()) {
            release(now);
        }
    }

    private void release(long now) {
        Location from = hand();
        Location aim = lockedAim != null ? lockedAim : from.clone().add(evoker.getLocation().getDirection());
        Vector dir = aim.toVector().subtract(from.toVector());
        InkBolt bolt = service.launchBolt(this, from, dir, castTarget);
        Signals.arcane(from, 10);
        from.getWorld().spawnParticle(Particle.END_ROD, from, 4, 0.1, 0.1, 0.1, 0.02);
        evoker.getWorld().playSound(from, Sound.ENTITY_EVOKER_CAST_SPELL, SoundCategory.HOSTILE, 1f, 1.4f);
        evoker.setSpell(Spellcaster.Spell.NONE);
        glowBook(false);
        bolts++;
        remember(ScribeAttack.BOLT);
        if (bolt == null) {
            service.ranged().release(evoker.getUniqueId());
        }
        enter(State.BOLT_WINDOW, now);
    }

    static Location aimPoint(LivingEntity target) {
        return target.getLocation().add(0, target.getHeight() * 0.6, 0);
    }

    // ---- binding script ----

    private void startChannel(LivingEntity target, long now) {
        castTarget = target;
        enter(State.CHANNEL, now);
        hold();
        evoker.setSpell(Spellcaster.Spell.FANGS);
        glowBook(true);
        Signals.charge(evoker.getLocation(), 0);
    }

    private void channel(long now, int age) {
        hold();
        LivingEntity target = castTarget;
        if (target == null || !target.isValid() || target.isDead() || target.getWorld() != evoker.getWorld()) {
            interrupt(now);
            return;
        }
        if (!evoker.hasLineOfSight(target)) {
            interrupt(now);
            return;
        }
        face(target);
        if (age % 2 == 0) {
            Signals.line(hand(), aimPoint(target), Signals.VIOLET, 0.4);
        }
        if (age % 4 == 0) {
            Signals.charge(evoker.getLocation(), age / (float) t.bindingChannel());
        }
        if (age >= t.bindingChannel()) {
            CombatDamage.hit(evoker, evoker, target, t.bindingDamage(), false);
            if (t.bindingSlownessTicks() > 0) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, t.bindingSlownessTicks(), 3));
            }
            Signals.arcane(aimPoint(target), 14);
            evoker.getWorld().playSound(target.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE,
                    SoundCategory.HOSTILE, 1f, 0.6f);
            bindingsDone++;
            remember(ScribeAttack.BINDING);
            finishChannel(now);
        }
    }

    /** Any hit on the Scribe or lost sight breaks the Binding Script; the Scribe is exhausted. */
    void interrupt(long now) {
        if (state != State.CHANNEL) {
            return;
        }
        interrupts++;
        Signals.refuse(hand());
        evoker.getWorld().playSound(evoker.getLocation(), Sound.ITEM_BOOK_PUT, SoundCategory.HOSTILE, 1f, 0.7f);
        remember(ScribeAttack.BINDING);
        finishChannel(now);
    }

    private void finishChannel(long now) {
        service.ranged().release(evoker.getUniqueId());
        lastBindingEnd = now;
        evoker.setSpell(Spellcaster.Spell.NONE);
        glowBook(false);
        enter(State.EXHAUSTED, now);
    }

    // ---- summon ----

    private void startSummon(LivingEntity target, long now) {
        castTarget = target;
        enter(State.SUMMON, now);
        hold();
        evoker.setSpell(Spellcaster.Spell.SUMMON_VEX);
        evoker.getWorld().playSound(evoker.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, SoundCategory.HOSTILE, 1f, 0.8f);
    }

    private void summon(long now, int age) {
        hold();
        if (age % 2 == 0) {
            Location center = evoker.getLocation().add(0, 1.1, 0);
            ItemStack paper = new ItemStack(Material.PAPER);
            for (int i = 0; i < 3; i++) {
                double a = age * 0.35 + i * Math.PI * 2 / 3;
                Location p = center.clone().add(Math.cos(a) * 1.2, Math.sin(age * 0.2 + i) * 0.3, Math.sin(a) * 1.2);
                evoker.getWorld().spawnParticle(Particle.ITEM, p, 1, 0, 0, 0, 0, paper);
            }
        }
        if (age % 6 == 0) {
            evoker.getWorld().playSound(evoker.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, SoundCategory.HOSTILE, 0.9f,
                    0.8f + age / (float) t.summonWindup());
        }
        if (age >= t.summonWindup()) {
            int alive = service.pagesOf(this);
            int roll = t.summonMin() + ThreadLocalRandom.current().nextInt(t.summonMax() - t.summonMin() + 1);
            int count = Math.max(0, Math.min(roll, t.summonMaxAlive() - alive));
            for (int i = 0; i < count; i++) {
                double a = Math.PI * 2 * i / Math.max(1, count);
                service.spawnPage(this, evoker.getLocation().add(Math.cos(a) * 1.2, 1.4, Math.sin(a) * 1.2));
            }
            summons++;
            lastSummonEnd = now;
            remember(ScribeAttack.SUMMON);
            evoker.setSpell(Spellcaster.Spell.NONE);
            enter(State.SUMMON_WINDOW, now);
        }
    }

    // ---- common ----

    private void endCast(long now) {
        lastCastEnd = now;
        evoker.setSpell(Spellcaster.Spell.NONE);
        glowBook(false);
        castTarget = null;
        if (pendingStagger) {
            pendingStagger = false;
            stagger(now);
            return;
        }
        enter(State.POSITION, now);
    }

    private void remember(ScribeAttack attack) {
        recent.addFirst(attack);
        while (recent.size() > 2) {
            recent.removeLast();
        }
    }

    @Override
    void onDamaged(double healthAfter, long now) {
        interrupt(now);
    }

    @Override
    void stagger(long now) {
        if (state == State.CHANNEL) {
            interrupt(now);
        }
        if (!service.hasBolt(this)) {
            service.ranged().release(evoker.getUniqueId());
        }
        evoker.setSpell(Spellcaster.Spell.NONE);
        glowBook(false);
        castTarget = null;
        pendingStagger = false;
        staggers++;
        enter(State.STAGGER, now);
        hold();
        Signals.stagger(evoker.getLocation().add(0, 1.2, 0));
    }

    @Override
    void forget() {
        if (!service.hasBolt(this)) {
            service.ranged().release(evoker.getUniqueId());
        }
        if (evoker.isValid()) {
            evoker.setSpell(Spellcaster.Spell.NONE);
            glowBook(false);
        }
    }

    /** Where spells leave the Scribe: in front of its chest. */
    Location hand() {
        Location at = evoker.getLocation();
        return at.clone().add(CustodianBrain.forward(at.getYaw()).multiply(0.5)).add(0, 1.35, 0);
    }

    private void faceCastTarget() {
        if (castTarget != null && castTarget.isValid() && castTarget.getWorld() == evoker.getWorld()) {
            face(castTarget);
        }
    }

    /** The book glints while a spell is being written. */
    private void glowBook(boolean glow) {
        ItemStack book = new ItemStack(Material.BOOK);
        if (glow) {
            book.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        evoker.getEquipment().setItemInMainHand(book);
    }

    private void enter(State next, long now) {
        state = next;
        stateStart = now;
    }

    private void setState(State next, long now) {
        if (state != next) {
            enter(next, now);
        }
    }

    @Override
    String describe(long now) {
        AttributeInstance max = evoker.getAttribute(Attribute.MAX_HEALTH);
        LivingEntity target = currentTarget();
        var ranged = service.ranged();
        return "scribe " + state
                + " hp " + Math.round(evoker.getHealth()) + "/" + (max == null ? "?" : Math.round(max.getValue()))
                + " poise " + Math.round(poise.fraction() * 100) + "%"
                + " pages " + service.pagesOf(this)
                + " bolt-flying " + service.hasBolt(this)
                + " ranged-token " + ranged.holds(evoker.getUniqueId())
                + (target == null ? "" : " ranged-holders " + ranged.holderCount(target.getUniqueId()) + "/"
                + ranged.maxHolders())
                + " target " + targetName()
                + " home " + home[0] + " " + home[1] + " " + home[2]
                + (returning ? " returning" : "")
                + " at " + pos(evoker.getLocation());
    }
}
