package fun.applecube.roulette.game;

import fun.applecube.roulette.economy.Currency;
import java.util.EnumMap;
import java.util.Map;

/** What a player last picked in the bet menu: the currency and the chip for each currency. */
public final class Selection {

    private Currency currency = Currency.COINS;
    private final Map<Currency, Integer> chip = new EnumMap<>(Currency.class);

    public Currency currency() {
        return currency;
    }

    public void currency(Currency currency) {
        this.currency = currency;
    }

    /** Index into the currency's chip list, kept inside the list. */
    public int chipIndex(Currency currency, int count) {
        return Math.max(0, Math.min(count - 1, chip.getOrDefault(currency, 0)));
    }

    public void selectChip(Currency currency, int index) {
        chip.put(currency, index);
    }
}
