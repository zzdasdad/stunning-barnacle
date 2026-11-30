package fun.applecube.roulette.display;

import fun.applecube.roulette.game.Spot;
import fun.applecube.roulette.model.Layout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The parts of a table that are ordinary entities: the click box, the text above the wheel and the
 * chips lying on the felt. None of them is saved with the world; they are respawned with the table.
 * Chips all stand on the table's base point and are moved to their cell by the display transformation,
 * so every entity of a table lives in one chunk.
 */
public final class TableDisplays {

    private static final float CHIP_SIZE = 0.19f;          // blocks, about one printed cell
    private static final int MAX_STACK = 5;

    private final Location base;
    private final float yaw;
    private final float scale;
    private final Layout layout;
    private final Map<Spot, List<ItemDisplay>> chips = new HashMap<>();
    private Interaction hitbox;
    private TextDisplay hologram;

    public TableDisplays(Location base, float yaw, float scale, Layout layout) {
        this.base = base.clone();
        this.yaw = yaw;
        this.scale = scale;
        this.layout = layout;
    }

    public void spawn() {
        float width = (float) (layout.radius() * 2.0 * scale + 0.1);
        float height = (float) (layout.height() * scale + 0.1);
        hitbox = base.getWorld().spawn(base, Interaction.class, entity -> {
            entity.setPersistent(false);
            entity.setInteractionWidth(width);
            entity.setInteractionHeight(height);
            entity.setResponsive(true);
        });
        Location above = base.clone().add(0.0, layout.height() * scale + 0.3, 0.0);
        hologram = base.getWorld().spawn(above, TextDisplay.class, entity -> {
            entity.setPersistent(false);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setAlignment(TextDisplay.TextAlignment.CENTER);
            entity.setLineWidth(280);
            entity.setShadowed(true);
            entity.setDefaultBackground(false);
            entity.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setViewRange(0.7f);
        });
    }

    public void remove() {
        clearChips();
        if (hitbox != null) {
            hitbox.remove();
            hitbox = null;
        }
        if (hologram != null) {
            hologram.remove();
            hologram = null;
        }
    }

    public UUID hitboxId() {
        return hitbox == null ? null : hitbox.getUniqueId();
    }

    public void text(Component text) {
        if (hologram != null && hologram.isValid()) {
            hologram.text(text);
        }
    }

    /** Replaces the chips shown on a cell; one item per bettor, the first at the bottom. */
    public void chips(Spot spot, List<ItemStack> stack) {
        List<ItemDisplay> shown = chips.computeIfAbsent(spot, key -> new ArrayList<>());
        shown.forEach(ItemDisplay::remove);
        shown.clear();
        double[] cell = layout.cell(spot);
        double turn = Math.toRadians(yaw);
        float x = (float) ((cell[0] * Math.cos(turn) - cell[1] * Math.sin(turn)) * scale);
        float z = (float) ((cell[0] * Math.sin(turn) + cell[1] * Math.cos(turn)) * scale);
        float y = (float) (layout.topY() * scale) + 0.004f;
        float size = CHIP_SIZE * scale;
        for (int i = 0; i < Math.min(stack.size(), MAX_STACK); i++) {
            ItemStack item = stack.get(i);
            boolean flat = !item.getType().isBlock();
            // A flat item is a 1/16 thick sprite standing upright: lay it down. Blocks are squashed instead.
            float thickness = flat ? size / 16.0f : size * 0.22f;
            Transformation transformation = new Transformation(
                new Vector3f(x, y + thickness * (i + 0.5f), z),
                flat ? new Quaternionf().rotateX((float) -Math.PI / 2.0f) : new Quaternionf(),
                flat ? new Vector3f(size, size, size) : new Vector3f(size, thickness, size),
                new Quaternionf().rotateZ(flat ? i * 0.9f : 0.0f));
            shown.add(base.getWorld().spawn(base, ItemDisplay.class, entity -> {
                entity.setPersistent(false);
                entity.setItemStack(item);
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                entity.setTransformation(transformation);
                entity.setViewRange(0.5f);
            }));
        }
    }

    public void clearChips() {
        chips.values().forEach(list -> list.forEach(ItemDisplay::remove));
        chips.clear();
    }
}
