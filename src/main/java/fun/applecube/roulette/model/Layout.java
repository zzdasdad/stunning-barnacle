package fun.applecube.roulette.model;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import fun.applecube.roulette.game.Spot;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Numbers shared with the model generator (layout.json): where each bet cell is printed on the felt
 * and how the spin animations are timed. Coordinates are Blockbench model units, 16 per block.
 */
public final class Layout {

    public static final double UNITS_PER_BLOCK = 16.0;

    private final double topY;
    private final double height;
    private final double radius;
    private final String spinPrefix;
    private final double spinLength;
    private final double spinSettle;
    private final double[] bounces;
    private final String turnName;
    private final Map<String, double[]> cells = new HashMap<>();
    private final Map<Integer, double[]> clicks = new HashMap<>();

    private Layout(JsonObject json) {
        Gson gson = new Gson();
        topY = json.get("top_y").getAsDouble();
        height = json.get("height").getAsDouble();
        radius = json.get("radius").getAsDouble();
        JsonObject spin = json.getAsJsonObject("spin");
        spinPrefix = spin.get("prefix").getAsString();
        spinLength = spin.get("length").getAsDouble();
        spinSettle = spin.get("settle").getAsDouble();
        bounces = gson.fromJson(spin.get("bounces"), double[].class);
        turnName = json.getAsJsonObject("turn").get("name").getAsString();
        for (var entry : json.getAsJsonObject("cells").entrySet()) {
            cells.put(entry.getKey(), gson.fromJson(entry.getValue(), double[].class));
        }
        for (var entry : spin.getAsJsonObject("clicks").entrySet()) {
            clicks.put(Integer.parseInt(entry.getKey()), gson.fromJson(entry.getValue(), double[].class));
        }
        for (Spot spot : Spot.all()) {
            if (!cells.containsKey(spot.id())) {
                throw new IllegalStateException("layout.json has no cell for " + spot.id());
            }
        }
    }

    public static Layout load(InputStream stream) throws IOException {
        if (stream == null) {
            throw new IOException("layout.json is missing from the plugin jar");
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return new Layout(new Gson().fromJson(reader, JsonObject.class));
        }
    }

    /** Height of the felt above the floor, in blocks at scale 1. */
    public double topY() {
        return topY / UNITS_PER_BLOCK;
    }

    /** Height of the whole table in blocks at scale 1. */
    public double height() {
        return height / UNITS_PER_BLOCK;
    }

    /** Radius of the table in blocks at scale 1. */
    public double radius() {
        return radius / UNITS_PER_BLOCK;
    }

    public String spinAnimation(int number) {
        return spinPrefix + number;
    }

    public String turnAnimation() {
        return turnName;
    }

    public int spinTicks() {
        return (int) Math.round(spinLength * 20.0);
    }

    /** Tick of the spin at which the ball is locked in its pocket. */
    public int settleTick() {
        return (int) Math.round(spinSettle * 20.0);
    }

    public double[] bounces() {
        return bounces;
    }

    /** Seconds into the spin at which the ball passes a quarter of the track. */
    public double[] clicks(int number) {
        return clicks.getOrDefault(number, new double[0]);
    }

    /**
     * Offset of a bet cell from the table's base point in blocks, for a table at scale 1 and yaw 0.
     * BetterModel shows a model turned half a circle around the vertical axis, hence the two sign flips.
     */
    public double[] cell(Spot spot) {
        double[] cell = cells.get(spot.id());
        return new double[] {-cell[0] / UNITS_PER_BLOCK, -cell[1] / UNITS_PER_BLOCK};
    }
}
