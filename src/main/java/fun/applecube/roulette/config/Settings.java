package fun.applecube.roulette.config;

import fun.applecube.roulette.economy.Currency;
import fun.applecube.roulette.game.Spot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/** Typed, validated view of config.yml. */
public final class Settings {

    /** One chip denomination of a currency. */
    public record Chip(double value, String item, Material fallback) {
    }

    public record CurrencyRules(boolean enabled, double min, double max, double maxTotal, List<Chip> chips) {

        /** The chip that best represents a stake: the largest denomination not above it. */
        public Chip chipFor(double amount) {
            Chip best = chips.getFirst();
            for (Chip chip : chips) {
                if (chip.value() <= amount + 1.0e-6) {
                    best = chip;
                }
            }
            return best;
        }
    }

    public final String modelName;
    public final float scale;
    public final boolean idleRotation;
    public final double viewDistance;
    public final boolean collision;
    public final int bettingSeconds;
    public final int resultSeconds;
    public final int history;
    public final double announceRadius;
    public final boolean installContent;
    public final boolean autoIazip;
    public final boolean texturedMenu;

    private final Map<Spot.Kind, Double> payouts = new EnumMap<>(Spot.Kind.class);
    private final Map<Currency, CurrencyRules> currencies = new EnumMap<>(Currency.class);
    private final Map<String, Sound> sounds;

    public Settings(FileConfiguration config, Logger logger) {
        modelName = config.getString("model.name", "appleroulette_table").toLowerCase(Locale.ROOT);
        scale = (float) clamp(config.getDouble("model.scale", 1.0), 0.25, 4.0);
        idleRotation = config.getBoolean("model.idle-rotation", true);
        viewDistance = clamp(config.getDouble("model.view-distance", 48.0), 8.0, 160.0);
        collision = config.getBoolean("model.collision", true);
        bettingSeconds = (int) clamp(config.getInt("round.betting-seconds", 30), 5, 600);
        resultSeconds = (int) clamp(config.getInt("round.result-seconds", 7), 2, 120);
        history = (int) clamp(config.getInt("round.history", 10), 0, 20);
        announceRadius = clamp(config.getDouble("round.announce-radius", 24.0), 4.0, 128.0);
        installContent = config.getBoolean("resource-pack.install-itemsadder-content", true);
        autoIazip = config.getBoolean("resource-pack.auto-iazip", true);
        texturedMenu = config.getBoolean("menu.textured", true);

        payouts.put(Spot.Kind.NUMBER, payout(config, "number", 36.0));
        payouts.put(Spot.Kind.COLOUR, payout(config, "colour", 2.0));
        payouts.put(Spot.Kind.PARITY, payout(config, "parity", 2.0));
        payouts.put(Spot.Kind.HALF, payout(config, "half", 2.0));
        payouts.put(Spot.Kind.DOZEN, payout(config, "dozen", 3.0));

        for (Currency currency : Currency.values()) {
            currencies.put(currency, rules(config.getConfigurationSection("currencies." + currency.key()), currency, logger));
        }
        sounds = sounds(config.getConfigurationSection("sounds"), logger);
    }

    /** Total returned for a winning bet of 1, stake included. */
    public double payout(Spot.Kind kind) {
        return payouts.get(kind);
    }

    public CurrencyRules rules(Currency currency) {
        return currencies.get(currency);
    }

    /** Null when the sound is switched off. */
    public Sound sound(String name) {
        return sounds.get(name);
    }

    private static double payout(FileConfiguration config, String key, double def) {
        return clamp(config.getDouble("payouts." + key, def), 0.0, 1000.0);
    }

    private static CurrencyRules rules(ConfigurationSection section, Currency currency, Logger logger) {
        boolean coins = currency == Currency.COINS;
        if (section == null) {
            return new CurrencyRules(false, 1, 1, 1, List.of(new Chip(1, "", Material.WHITE_CONCRETE)));
        }
        double min = Math.max(coins ? 0.01 : 1, section.getDouble("min", coins ? 100 : 1));
        double max = Math.max(min, section.getDouble("max", coins ? 1_000_000 : 5_000));
        double maxTotal = Math.max(max, section.getDouble("max-total", max * 5));
        List<Chip> chips = new ArrayList<>();
        for (Map<?, ?> entry : section.getMapList("chips")) {
            if (!(entry.get("value") instanceof Number value) || value.doubleValue() <= 0) {
                logger.warning("config.yml: currencies." + currency.key() + ".chips has an entry without a positive value");
                continue;
            }
            Material fallback = entry.get("fallback") == null ? null : Material.matchMaterial(String.valueOf(entry.get("fallback")));
            if (fallback == null || !fallback.isItem()) {
                fallback = Material.WHITE_CONCRETE;
            }
            String item = entry.get("item") == null ? "" : String.valueOf(entry.get("item"));
            chips.add(new Chip(currency.round(value.doubleValue()), item, fallback));
        }
        chips.removeIf(chip -> chip.value() < min - 1.0e-6 || chip.value() > max + 1.0e-6);
        if (chips.isEmpty()) {
            chips.add(new Chip(min, "", Material.WHITE_CONCRETE));
        }
        chips.sort(Comparator.comparingDouble(Chip::value));
        return new CurrencyRules(section.getBoolean("enabled", true), min, max, maxTotal, List.copyOf(chips));
    }

    private static Map<String, Sound> sounds(ConfigurationSection section, Logger logger) {
        Map<String, Sound> out = new java.util.HashMap<>();
        if (section == null) {
            return out;
        }
        for (String name : section.getKeys(false)) {
            String[] parts = section.getString(name, "").split(",");
            if (parts[0].isBlank()) {
                continue;
            }
            try {
                float volume = parts.length > 1 ? Float.parseFloat(parts[1].trim()) : 1.0f;
                float pitch = parts.length > 2 ? Float.parseFloat(parts[2].trim()) : 1.0f;
                out.put(name, Sound.sound(Key.key(parts[0].trim().toLowerCase(Locale.ROOT)), Sound.Source.BLOCK, volume, pitch));
            } catch (RuntimeException e) {
                logger.warning("config.yml: sounds." + name + " is not \"key, volume, pitch\": " + section.getString(name));
            }
        }
        return out;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
