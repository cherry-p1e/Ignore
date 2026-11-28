package violetarchive.bound;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Spellcaster;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.ShieldMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * "Dresses" a template mob from the spawn contract: name, attributes,
 * vanilla behaviour switched off, and (only the first time) equipment and
 * full health. Safe to run again on an already dressed mob: base attribute
 * values are set, not stacked, and equipment is left alone.
 */
final class Dresser {
    static final Color VIOLET_CLOTH = Color.fromRGB(0x5B2A86);
    private static final EquipmentSlot[] SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
        EquipmentSlot.HAND, EquipmentSlot.OFF_HAND
    };

    private Dresser() {
    }

    /** Applies the contract; returns true if this was the first dress. */
    static boolean dress(Mob mob, String kind, BoundTuning tuning) {
        PersistentDataContainer pdc = mob.getPersistentDataContainer();
        boolean first = !pdc.has(BoundKeys.DRESSED, PersistentDataType.BYTE);
        if (!pdc.has(BoundKeys.HOME, PersistentDataType.INTEGER_ARRAY)) {
            Location at = mob.getLocation();
            pdc.set(BoundKeys.HOME, PersistentDataType.INTEGER_ARRAY,
                    new int[] {at.getBlockX(), at.getBlockY(), at.getBlockZ()});
        }
        mob.setRemoveWhenFarAway(false);
        mob.setPersistent(true);
        mob.setDespawnInPeacefulOverride(TriState.FALSE);
        mob.setCanPickupItems(false);
        mob.setCustomNameVisible(false);
        if (BoundKeys.CUSTODIAN.equals(kind) && mob instanceof Zombie zombie) {
            custodian(zombie, tuning.custodian(), first);
        } else if (BoundKeys.SCRIBE.equals(kind) && mob instanceof Evoker evoker) {
            scribe(evoker, tuning.scribe(), first);
        }
        EntityEquipment eq = mob.getEquipment();
        for (EquipmentSlot slot : SLOTS) {
            eq.setDropChance(slot, 0f);
        }
        stripGoals(mob);
        pdc.set(BoundKeys.DRESSED, PersistentDataType.BYTE, (byte) 1);
        return first;
    }

    /** Removes every vanilla goal (movement, looking, targeting, spells); the brain replaces them. */
    static void stripGoals(Mob mob) {
        Bukkit.getMobGoals().removeAllGoals(mob);
    }

    private static void custodian(Zombie zombie, BoundTuning.Custodian t, boolean first) {
        zombie.setShouldBurnInDay(false);
        zombie.setCanBreakDoors(false);
        zombie.setAdult();
        zombie.setConversionTime(-1);
        Entity vehicle = zombie.getVehicle();
        if (vehicle != null) {
            zombie.leaveVehicle();
            if (vehicle instanceof Chicken) {
                vehicle.remove();
            }
        }
        zombie.customName(Component.translatable("entity.violetarchive.archive_custodian", "Archive Custodian"));
        base(zombie, Attribute.MAX_HEALTH, t.health());
        base(zombie, Attribute.SCALE, t.scale());
        base(zombie, Attribute.SPAWN_REINFORCEMENTS, 0);
        base(zombie, Attribute.KNOCKBACK_RESISTANCE, t.knockbackResistance());
        base(zombie, Attribute.FOLLOW_RANGE, 32);
        if (first) {
            zombie.setHealth(t.health());
            EntityEquipment eq = zombie.getEquipment();
            eq.setHelmet(cloth(Material.LEATHER_HELMET));
            eq.setChestplate(cloth(Material.LEATHER_CHESTPLATE));
            eq.setLeggings(cloth(Material.LEATHER_LEGGINGS));
            eq.setBoots(cloth(Material.LEATHER_BOOTS));
            eq.setItemInMainHand(new ItemStack(Material.IRON_AXE));
            eq.setItemInOffHand(bannerShield());
        }
    }

    private static void scribe(Evoker evoker, BoundTuning.Scribe t, boolean first) {
        evoker.setCanJoinRaid(false);
        evoker.setPatrolLeader(false);
        evoker.setPatrolTarget(null);
        evoker.setSpell(Spellcaster.Spell.NONE);
        evoker.customName(Component.translatable("entity.violetarchive.archive_scribe", "Archive Scribe"));
        base(evoker, Attribute.MAX_HEALTH, t.health());
        base(evoker, Attribute.FOLLOW_RANGE, 32);
        if (first) {
            evoker.setHealth(t.health());
            EntityEquipment eq = evoker.getEquipment();
            eq.clear();
            eq.setItemInMainHand(new ItemStack(Material.BOOK));
        }
    }

    static void base(LivingEntity entity, Attribute attribute, double value) {
        AttributeInstance instance = entity.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    /** Violet leather with amethyst Sentry trim: the archive livery. */
    static ItemStack cloth(Material type) {
        ItemStack stack = new ItemStack(type);
        stack.editMeta(meta -> {
            if (meta instanceof LeatherArmorMeta leather) {
                leather.setColor(VIOLET_CLOTH);
            }
            if (meta instanceof ArmorMeta armor) {
                armor.setTrim(new ArmorTrim(TrimMaterial.AMETHYST, TrimPattern.SENTRY));
            }
        });
        return stack;
    }

    /** A purple shield with the archive's banner: magenta lozenge, white roundel, purple border. */
    static ItemStack bannerShield() {
        ItemStack stack = new ItemStack(Material.SHIELD);
        stack.editMeta(ShieldMeta.class, meta -> {
            meta.setBaseColor(DyeColor.PURPLE);
            meta.setPatterns(List.of(
                    new Pattern(DyeColor.MAGENTA, PatternType.RHOMBUS),
                    new Pattern(DyeColor.WHITE, PatternType.CIRCLE),
                    new Pattern(DyeColor.BLACK, PatternType.BORDER)));
        });
        return stack;
    }
}
