package fun.applecube.roulette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import fun.applecube.roulette.economy.Currency;
import fun.applecube.roulette.game.Spot;
import fun.applecube.roulette.game.Stakes;
import fun.applecube.roulette.model.Layout;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RouletteRulesTest {

    @Test
    void wheelHasEighteenRedAndEighteenBlackPockets() {
        int red = 0;
        int black = 0;
        for (int n = 1; n < Spot.NUMBERS; n++) {
            if (Spot.isRed(n)) {
                red++;
            } else {
                black++;
            }
        }
        assertEquals(18, red);
        assertEquals(18, black);
        assertEquals("green", Spot.colour(0));
        assertEquals("red", Spot.colour(32));
        assertEquals("black", Spot.colour(26));
    }

    @Test
    void outsideBetsNeverWinOnZero() {
        for (Spot spot : Spot.OUTSIDE) {
            assertFalse(spot.covers(0), spot.id());
        }
        assertTrue(Spot.number(0).covers(0));
    }

    @Test
    void everyNumberIsCoveredByExactlyOneBetOfEachKind() {
        for (int n = 1; n < Spot.NUMBERS; n++) {
            int colour = 0;
            int parity = 0;
            int half = 0;
            int dozen = 0;
            for (Spot spot : Spot.OUTSIDE) {
                if (!spot.covers(n)) {
                    continue;
                }
                switch (spot.kind()) {
                    case COLOUR -> colour++;
                    case PARITY -> parity++;
                    case HALF -> half++;
                    case DOZEN -> dozen++;
                    default -> throw new AssertionError(spot.id());
                }
            }
            assertEquals(1, colour, "colour of " + n);
            assertEquals(1, parity, "parity of " + n);
            assertEquals(1, half, "half of " + n);
            assertEquals(1, dozen, "dozen of " + n);
        }
    }

    @Test
    void winningsUseThePayoutOfEachBetKind() {
        Stakes stakes = new Stakes(UUID.randomUUID(), "tester");
        stakes.add(Spot.number(17), Currency.COINS, 100);
        stakes.add(Spot.BLACK, Currency.COINS, 250);
        stakes.add(Spot.RED_SPOT, Currency.COINS, 400);
        stakes.add(Spot.DOZEN2, Currency.SAPPHIRES, 7);
        double[] won = stakes.winnings(17, kind -> switch (kind) {
            case NUMBER -> 36.0;
            case DOZEN -> 3.0;
            default -> 2.0;
        });
        // 17 is black and in the second dozen: 100 x 36 + 250 x 2 coins, 7 x 3 sapphires.
        assertEquals(4100.0, won[Currency.COINS.ordinal()]);
        assertEquals(21.0, won[Currency.SAPPHIRES.ordinal()]);
        assertEquals(750.0, stakes.total(Currency.COINS));
    }

    @Test
    void sapphirePrizesAreWholeNumbers() {
        Stakes stakes = new Stakes(UUID.randomUUID(), "tester");
        stakes.add(Spot.EVEN, Currency.SAPPHIRES, 3);
        double[] won = stakes.winnings(8, kind -> 2.5);
        assertEquals(7.0, won[Currency.SAPPHIRES.ordinal()]);
    }

    @Test
    void layoutMatchesTheRules() throws Exception {
        Layout layout;
        try (InputStream stream = getClass().getResourceAsStream("/layout.json")) {
            layout = Layout.load(stream);
        }
        JsonObject json;
        try (InputStream stream = getClass().getResourceAsStream("/layout.json")) {
            json = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), JsonObject.class);
        }
        Set<Integer> wheel = new HashSet<>();
        json.getAsJsonArray("wheel").forEach(n -> wheel.add(n.getAsInt()));
        assertEquals(Spot.NUMBERS, wheel.size(), "every number once on the wheel");
        json.getAsJsonArray("red").forEach(n -> assertTrue(Spot.isRed(n.getAsInt()), "red " + n));
        assertEquals(18, json.getAsJsonArray("red").size());

        assertTrue(layout.settleTick() < layout.spinTicks());
        Set<String> seen = new HashSet<>();
        for (Spot spot : Spot.all()) {
            double[] cell = layout.cell(spot);
            assertNotNull(cell);
            double reach = Math.hypot(cell[0], cell[1]);
            assertTrue(reach > 0.5 && reach < layout.radius(), spot.id() + " lies on the felt");
            assertTrue(seen.add(Math.round(cell[0] * 1000) + ":" + Math.round(cell[1] * 1000)), spot.id() + " has its own cell");
        }
        for (int n = 0; n < Spot.NUMBERS; n++) {
            assertTrue(layout.clicks(n).length > 10, "ticking sound of spin " + n);
        }
    }
}
