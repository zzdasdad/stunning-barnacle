package fun.applecube.roulette.economy;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

/** Only loaded when Vault is installed, so its classes never leak into the rest of the plugin. */
final class VaultBridge {

    private final Economy economy;

    private VaultBridge(Economy economy) {
        this.economy = economy;
    }

    static VaultBridge hook() {
        RegisteredServiceProvider<Economy> provider = Bukkit.getServicesManager().getRegistration(Economy.class);
        return provider == null ? null : new VaultBridge(provider.getProvider());
    }

    double balance(OfflinePlayer player) {
        return economy.getBalance(player);
    }

    boolean take(OfflinePlayer player, double amount) {
        return economy.withdrawPlayer(player, amount).transactionSuccess();
    }

    boolean give(OfflinePlayer player, double amount) {
        return economy.depositPlayer(player, amount).transactionSuccess();
    }
}
