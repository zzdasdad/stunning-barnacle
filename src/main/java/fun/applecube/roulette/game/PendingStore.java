package fun.applecube.roulette.game;

import fun.applecube.roulette.economy.Currency;
import fun.applecube.roulette.economy.Wallet;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Stakes that are on a table but not settled yet, mirrored to pending.yml. Bets are withdrawn the moment
 * they are placed, so after a crash this file is the only record of money that has to go back.
 */
public final class PendingStore {

    private record Debt(UUID player, Currency currency, double amount) {

        Map<String, Object> toMap() {
            return Map.of("player", player.toString(), "currency", currency.key(), "amount", amount);
        }
    }

    private final File file;
    private final Logger logger;
    /** Left over from a previous run and not paid back yet. */
    private final List<Debt> leftovers = new ArrayList<>();

    public PendingStore(File dataFolder, Logger logger) {
        this.file = new File(dataFolder, "pending.yml");
        this.logger = logger;
        if (!file.exists()) {
            return;
        }
        for (Map<?, ?> entry : YamlConfiguration.loadConfiguration(file).getMapList("stakes")) {
            try {
                Currency currency = Currency.SAPPHIRES.key().equals(entry.get("currency")) ? Currency.SAPPHIRES : Currency.COINS;
                leftovers.add(new Debt(UUID.fromString(String.valueOf(entry.get("player"))), currency,
                    ((Number) entry.get("amount")).doubleValue()));
            } catch (RuntimeException e) {
                logger.warning("pending.yml: skipping a broken entry " + entry);
            }
        }
    }

    /** Rewrites the file with the unsettled stakes of every table. */
    public void save(Collection<RouletteTable> tables) {
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Debt debt : leftovers) {
            entries.add(debt.toMap());
        }
        for (RouletteTable table : tables) {
            if (!table.hasUnsettledStakes()) {
                continue;
            }
            for (Stakes stakes : table.stakes()) {
                for (Currency currency : Currency.values()) {
                    double total = stakes.total(currency);
                    if (total > 0.0) {
                        entries.add(new Debt(stakes.player(), currency, total).toMap());
                    }
                }
            }
        }
        if (entries.isEmpty()) {
            if (file.exists() && !file.delete()) {
                logger.warning("Could not delete " + file);
            }
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("stakes", entries);
        try {
            yaml.save(file);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not save " + file, e);
        }
    }

    /**
     * Pays back what an unclean shutdown left on the tables. Whatever cannot be paid now (the economy
     * plugin is missing) stays in the file for the next start. Returns the number of refunds made.
     */
    public int refundLeftovers(Wallet wallet) {
        int refunded = 0;
        for (Iterator<Debt> debts = leftovers.iterator(); debts.hasNext();) {
            Debt debt = debts.next();
            if (wallet.give(debt.player(), debt.currency(), debt.amount())) {
                debts.remove();
                refunded++;
            }
        }
        return refunded;
    }
}
