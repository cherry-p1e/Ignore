package violetarchive.structure;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import violetarchive.fx.Signals;

/** The seal's feedback, built from the shared {@link Signals} glossary. */
final class SealFx {
    private SealFx() {
    }

    /** Idle shimmer while a player is near: a faint purple (archive magic) mote. */
    static void glow(Location top) {
        Signals.arcane(top, 2);
    }

    /** Mining or wrong key: the seal holds. Refusal plus a dull amethyst knock. */
    static void holds(Location at) {
        Signals.refuse(at);
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_HIT, SoundCategory.BLOCKS, 0.9f, 0.7f);
    }

    /** The seal shatters for good: amethyst cluster break, success chime, end-rod burst. */
    static void shatter(Location at) {
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.BLOCKS, 1.2f, 0.9f);
        Signals.success(at);
        Signals.success(at.clone().add(0, 0.3, 0));
        Signals.arcane(at, 16);
    }

    /** A key arrives back at its seal: purple teleport motes and a soft portal whoosh. */
    static void keyReturns(Location at) {
        at.getWorld().playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.BLOCKS, 0.7f, 1.3f);
        Signals.arcane(at, 16);
    }
}
