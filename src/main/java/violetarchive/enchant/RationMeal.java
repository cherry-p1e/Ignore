package violetarchive.enchant;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.FoodProperties;
import io.papermc.paper.datacomponent.item.UseRemainder;
import io.papermc.paper.datacomponent.item.consumable.ConsumeEffect;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;

/**
 * Reads what eating or drinking an item does (food values and the vanilla
 * {@code consumable} effects) and applies it to a living entity as if it
 * had eaten the item itself, with the matching sound and crumbs.
 */
public final class RationMeal {
    private RationMeal() {
    }

    /** The choice view of a food item, or null if it is not food. */
    public static RationChoice.Food food(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return null;
        }
        FoodProperties food = stack.getData(DataComponentTypes.FOOD);
        if (food == null) {
            return null;
        }
        boolean harmful = harmful(stack);
        double potency = harmful ? 0 : potency(stack);
        return new RationChoice.Food(food.nutrition(), food.saturation(), harmful, potency > 0, potency);
    }

    /**
     * True if eating can hurt: any chance of a harmful status effect, a random
     * teleport (chorus fruit), or a suspicious stew (its effects are hidden).
     */
    public static boolean harmful(ItemStack stack) {
        if (stack.getType() == Material.SUSPICIOUS_STEW) {
            return true;
        }
        Consumable consumable = stack.getData(DataComponentTypes.CONSUMABLE);
        if (consumable == null) {
            return false;
        }
        for (ConsumeEffect effect : consumable.consumeEffects()) {
            if (effect instanceof ConsumeEffect.TeleportRandomly) {
                return true;
            }
            if (effect instanceof ConsumeEffect.ApplyStatusEffects apply) {
                for (PotionEffect potion : apply.effects()) {
                    if (potion.getType().getCategory() == PotionEffectTypeCategory.HARMFUL) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Sum of granted effect strength (amplifier+1 x seconds x chance); 0 for ordinary food. */
    static double potency(ItemStack stack) {
        Consumable consumable = stack.getData(DataComponentTypes.CONSUMABLE);
        if (consumable == null) {
            return 0;
        }
        double total = 0;
        for (ConsumeEffect effect : consumable.consumeEffects()) {
            if (effect instanceof ConsumeEffect.ApplyStatusEffects apply) {
                for (PotionEffect potion : apply.effects()) {
                    double seconds = potion.isInfinite() ? 600 : Math.max(1, potion.getDuration()) / 20.0;
                    total += (potion.getAmplifier() + 1) * seconds * apply.probability();
                }
            }
        }
        return total;
    }

    /**
     * Applies the item to {@code eater}: hunger and saturation (players only)
     * and every consume effect (status effects with their chance, removed or
     * cleared effects, the item's own extra sound). Random teleport is never
     * applied; such food is filtered out before.
     */
    public static void apply(LivingEntity eater, ItemStack stack) {
        FoodProperties food = stack.getData(DataComponentTypes.FOOD);
        if (food != null && eater instanceof Player player) {
            int level = Math.min(RationChoice.FULL, Math.max(0, player.getFoodLevel() + food.nutrition()));
            float saturation = Math.min(level, Math.max(0, player.getSaturation() + food.saturation()));
            player.setFoodLevel(level);
            player.setSaturation(saturation);
        }
        Consumable consumable = stack.getData(DataComponentTypes.CONSUMABLE);
        if (consumable == null) {
            return;
        }
        for (ConsumeEffect effect : consumable.consumeEffects()) {
            if (effect instanceof ConsumeEffect.ApplyStatusEffects apply) {
                if (ThreadLocalRandom.current().nextFloat() < apply.probability()) {
                    eater.addPotionEffects(apply.effects());
                }
            } else if (effect instanceof ConsumeEffect.RemoveStatusEffects remove) {
                for (PotionEffectType type : remove.removeEffects().resolve(Registry.MOB_EFFECT)) {
                    eater.removePotionEffect(type);
                }
            } else if (effect instanceof ConsumeEffect.ClearAllStatusEffects) {
                eater.clearActivePotionEffects();
            } else if (effect instanceof ConsumeEffect.PlaySound sound) {
                play(eater, sound.sound(), 1f);
            }
        }
    }

    /** What is left in the hand after using the item (bowl, bottle, bucket), or null. */
    public static ItemStack remainder(ItemStack stack) {
        UseRemainder use = stack.getData(DataComponentTypes.USE_REMAINDER);
        if (use != null && use.transformInto() != null && !use.transformInto().getType().isAir()) {
            return use.transformInto().clone();
        }
        return switch (stack.getType()) {
            case POTION -> new ItemStack(Material.GLASS_BOTTLE);
            case MILK_BUCKET -> new ItemStack(Material.BUCKET);
            default -> null;
        };
    }

    /**
     * The eat or drink sound of the item, crumbs of it at the mouth, and a
     * quiet shulker-lid sound: the box fed you.
     */
    public static void feedback(LivingEntity eater, ItemStack stack) {
        Consumable consumable = stack.getData(DataComponentTypes.CONSUMABLE);
        if (consumable != null && consumable.sound() != null) {
            play(eater, consumable.sound(), 0.8f);
        } else {
            eater.getWorld().playSound(eater.getLocation(), Sound.ENTITY_GENERIC_EAT, SoundCategory.PLAYERS, 0.8f, 1f);
        }
        Location eyes = eater.getEyeLocation();
        Location mouth = eyes.clone().add(eyes.getDirection().multiply(0.35)).add(0, -0.15, 0);
        ItemStack crumb = stack.asOne();
        eater.getWorld().spawnParticle(Particle.ITEM, mouth, 8, 0.08, 0.08, 0.08, 0.05, crumb);
        eater.getWorld().playSound(eater.getLocation(), Sound.BLOCK_SHULKER_BOX_OPEN, SoundCategory.PLAYERS, 0.25f, 1.4f);
    }

    private static void play(LivingEntity at, Key key, float volume) {
        Location location = at.getLocation();
        at.getWorld().playSound(net.kyori.adventure.sound.Sound.sound(key, net.kyori.adventure.sound.Sound.Source.PLAYER,
                volume, 1f), location.getX(), location.getY(), location.getZ());
    }
}
