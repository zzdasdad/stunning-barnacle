package fun.applecube.roulette.game;

import fun.applecube.roulette.economy.Currency;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Everything one player has on the table in the current round. */
public final class Stakes {

    private static final int CURRENCIES = Currency.values().length;

    private final UUID player;
    private final String name;
    private final Map<Spot, double[]> spots = new LinkedHashMap<>();

    public Stakes(UUID player, String name) {
        this.player = player;
        this.name = name;
    }

    public UUID player() {
        return player;
    }

    public String name() {
        return name;
    }

    public void add(Spot spot, Currency currency, double amount) {
        spots.computeIfAbsent(spot, key -> new double[CURRENCIES])[currency.ordinal()] += amount;
    }

    public double on(Spot spot, Currency currency) {
        double[] amounts = spots.get(spot);
        return amounts == null ? 0.0 : amounts[currency.ordinal()];
    }

    public double total(Currency currency) {
        double sum = 0.0;
        for (double[] amounts : spots.values()) {
            sum += amounts[currency.ordinal()];
        }
        return sum;
    }

    /** Takes the stake off a spot; amounts are indexed by currency ordinal, null when there was none. */
    public double[] take(Spot spot) {
        return spots.remove(spot);
    }

    public Map<Spot, double[]> spots() {
        return Collections.unmodifiableMap(spots);
    }

    public boolean isEmpty() {
        return spots.isEmpty();
    }

    /** What the stakes return if the ball lands on the given number, per currency ordinal. */
    public double[] winnings(int result, java.util.function.ToDoubleFunction<Spot.Kind> payout) {
        double[] won = new double[CURRENCIES];
        for (Map.Entry<Spot, double[]> entry : spots.entrySet()) {
            if (!entry.getKey().covers(result)) {
                continue;
            }
            double factor = payout.applyAsDouble(entry.getKey().kind());
            for (Currency currency : Currency.values()) {
                won[currency.ordinal()] += currency.round(entry.getValue()[currency.ordinal()] * factor);
            }
        }
        return won;
    }
}
