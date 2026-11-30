package fun.applecube.roulette.economy;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

/** Balances in both currencies. A currency whose plugin is missing is simply unavailable. */
public final class Wallet {

    private static final DecimalFormat FORMAT = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));

    private final Logger logger;
    private VaultBridge vault;
    private PointsBridge points;

    public Wallet(Logger logger) {
        this.logger = logger;
    }

    /** "12 500" style, the way the other APPLECUBE plugins print money. */
    public static String number(double amount) {
        return FORMAT.format(amount).replace(',', ' ');
    }

    public boolean available(Currency currency) {
        try {
            if (currency == Currency.COINS) {
                if (vault == null && Bukkit.getPluginManager().isPluginEnabled("Vault")) {
                    vault = VaultBridge.hook();
                }
                return vault != null;
            }
            if (points == null && Bukkit.getPluginManager().isPluginEnabled("PlayerPoints")) {
                points = PointsBridge.hook();
            }
            return points != null;
        } catch (LinkageError | RuntimeException e) {
            logger.log(Level.WARNING, "Cannot hook the " + currency.key() + " economy", e);
            return false;
        }
    }

    public double balance(OfflinePlayer player, Currency currency) {
        if (!available(currency)) {
            return 0.0;
        }
        return currency == Currency.COINS ? vault.balance(player) : points.balance(player.getUniqueId());
    }

    /** Withdraws the amount; false (and nothing taken) when the player cannot afford it. */
    public boolean take(OfflinePlayer player, Currency currency, double amount) {
        if (!available(currency) || amount <= 0.0 || balance(player, currency) + 1.0e-6 < amount) {
            return false;
        }
        return currency == Currency.COINS
            ? vault.take(player, amount)
            : points.take(player.getUniqueId(), (int) Math.round(amount));
    }

    /** Pays the amount, also to players who are offline. */
    public boolean give(UUID uuid, Currency currency, double amount) {
        if (amount <= 0.0) {
            return true;
        }
        if (!available(currency)) {
            return false;
        }
        return currency == Currency.COINS
            ? vault.give(Bukkit.getOfflinePlayer(uuid), amount)
            : points.give(uuid, (int) Math.floor(amount + 1.0e-6));
    }
}
