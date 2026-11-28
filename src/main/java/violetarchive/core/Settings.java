package violetarchive.core;

import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/**
 * Typed, forgiving config reads. A missing key, a wrong type, or a value out
 * of range logs one warning naming the key and returns the default, so a bad
 * config never stops the plugin.
 */
public final class Settings {
    private final ConfigurationSection root;
    private final Logger logger;
    private final String prefix;

    public Settings(FileConfiguration config, Logger logger) {
        this(config, logger, "");
    }

    private Settings(ConfigurationSection root, Logger logger, String prefix) {
        this.root = root;
        this.logger = logger;
        this.prefix = prefix;
    }

    /** A view whose keys are relative to {@code section} (e.g. "watcher"). */
    public Settings section(String section) {
        return new Settings(root, logger, prefix + section + ".");
    }

    public double num(String key, double def, double min, double max) {
        String path = prefix + key;
        if (!root.contains(path)) {
            return def;
        }
        Object raw = root.get(path);
        if (!(raw instanceof Number number)) {
            logger.warning(path + " is not a number; using " + def);
            return def;
        }
        double value = number.doubleValue();
        if (Double.isNaN(value) || value < min || value > max) {
            logger.warning(path + " is outside " + min + ".." + max + "; using " + def);
            return def;
        }
        return value;
    }

    public int integer(String key, int def, int min, int max) {
        return (int) Math.round(num(key, def, min, max));
    }

    public boolean flag(String key, boolean def) {
        String path = prefix + key;
        if (!root.contains(path)) {
            return def;
        }
        Object raw = root.get(path);
        if (raw instanceof Boolean value) {
            return value;
        }
        logger.warning(path + " is not true/false; using " + def);
        return def;
    }

    /** A probability 0..1. */
    public double chance(String key, double def) {
        return num(key, def, 0, 1);
    }
}
