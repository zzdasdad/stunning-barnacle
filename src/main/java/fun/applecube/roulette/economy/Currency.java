package fun.applecube.roulette.economy;

/** What a bet is paid in: coins live in Vault, sapphires in PlayerPoints. */
public enum Currency {
    COINS("coins"),
    SAPPHIRES("sapphires");

    private final String key;

    Currency(String key) {
        this.key = key;
    }

    /** Key used in config.yml and messages.yml. */
    public String key() {
        return key;
    }

    /** Sapphires are whole numbers, coins keep two decimals. */
    public double round(double amount) {
        return this == SAPPHIRES ? Math.floor(amount + 1.0e-6) : Math.floor(amount * 100.0 + 1.0e-6) / 100.0;
    }
}
