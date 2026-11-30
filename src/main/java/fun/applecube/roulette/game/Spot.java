package fun.applecube.roulette.game;

import java.util.ArrayList;
import java.util.List;

/** A place on the layout a chip can be put on: a single number or one of the outside bets. */
public final class Spot {

    public enum Kind { NUMBER, COLOUR, PARITY, HALF, DOZEN }

    public static final int NUMBERS = 37;

    private static final int[] RED_NUMBERS = {1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36};
    private static final boolean[] RED = new boolean[NUMBERS];
    private static final Spot[] STRAIGHT = new Spot[NUMBERS];

    public static final Spot RED_SPOT;
    public static final Spot BLACK;
    public static final Spot EVEN;
    public static final Spot ODD;
    public static final Spot LOW;
    public static final Spot HIGH;
    public static final Spot DOZEN1;
    public static final Spot DOZEN2;
    public static final Spot DOZEN3;

    /** Outside bets in the order they are printed on the felt and shown in the menu. */
    public static final List<Spot> OUTSIDE;

    static {
        for (int n : RED_NUMBERS) {
            RED[n] = true;
        }
        for (int n = 0; n < NUMBERS; n++) {
            STRAIGHT[n] = new Spot("n" + n, Kind.NUMBER, n);
        }
        RED_SPOT = new Spot("red", Kind.COLOUR, -1);
        BLACK = new Spot("black", Kind.COLOUR, -1);
        EVEN = new Spot("even", Kind.PARITY, -1);
        ODD = new Spot("odd", Kind.PARITY, -1);
        LOW = new Spot("low", Kind.HALF, -1);
        HIGH = new Spot("high", Kind.HALF, -1);
        DOZEN1 = new Spot("dozen1", Kind.DOZEN, -1);
        DOZEN2 = new Spot("dozen2", Kind.DOZEN, -1);
        DOZEN3 = new Spot("dozen3", Kind.DOZEN, -1);
        OUTSIDE = List.of(LOW, EVEN, RED_SPOT, BLACK, ODD, HIGH, DOZEN1, DOZEN2, DOZEN3);
    }

    private final String id;
    private final Kind kind;
    private final int number;

    private Spot(String id, Kind kind, int number) {
        this.id = id;
        this.kind = kind;
        this.number = number;
    }

    public static Spot number(int number) {
        return STRAIGHT[number];
    }

    public static List<Spot> all() {
        List<Spot> spots = new ArrayList<>(List.of(STRAIGHT));
        spots.addAll(OUTSIDE);
        return spots;
    }

    public static boolean isRed(int number) {
        return number > 0 && number < NUMBERS && RED[number];
    }

    /** "red", "black" or "green": the colour of a pocket. */
    public static String colour(int number) {
        return number == 0 ? "green" : isRed(number) ? "red" : "black";
    }

    /** Layout key, also used in layout.json and messages.yml. */
    public String id() {
        return id;
    }

    public Kind kind() {
        return kind;
    }

    /** The number of a straight bet, -1 for outside bets. */
    public int number() {
        return number;
    }

    /** Whether a bet on this spot wins when the ball lands on the given number. Zero only wins straight. */
    public boolean covers(int result) {
        if (kind == Kind.NUMBER) {
            return result == number;
        }
        if (result <= 0 || result >= NUMBERS) {
            return false;
        }
        return switch (id) {
            case "red" -> RED[result];
            case "black" -> !RED[result];
            case "even" -> result % 2 == 0;
            case "odd" -> result % 2 == 1;
            case "low" -> result <= 18;
            case "high" -> result >= 19;
            case "dozen1" -> result <= 12;
            case "dozen2" -> result >= 13 && result <= 24;
            case "dozen3" -> result >= 25;
            default -> false;
        };
    }

    @Override
    public String toString() {
        return id;
    }
}
