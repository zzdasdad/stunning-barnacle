package fun.applecube.roulette.pack;

import fun.applecube.roulette.config.Settings;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.inventory.ItemStack;

/** Turns a chip denomination into an item: the ItemsAdder chip when there is one, a vanilla block otherwise. */
public final class ChipItems {

    public static final String TABLE_ITEM = PackInstaller.NAMESPACE + ":table";
    private static final String BLANK_ITEM = PackInstaller.NAMESPACE + ":blank";

    private final ItemsAdderBridge itemsAdder;
    private final Map<String, ItemStack> cache = new HashMap<>();

    public ChipItems(ItemsAdderBridge itemsAdder) {
        this.itemsAdder = itemsAdder;
    }

    public ItemStack chip(Settings.Chip chip) {
        ItemStack custom = custom(chip.item());
        return custom != null ? custom : new ItemStack(chip.fallback());
    }

    /** The "Стол рулетки" item, null without ItemsAdder. */
    public ItemStack table() {
        return custom(TABLE_ITEM);
    }

    /** An invisible item for menu slots whose picture is painted on the menu background; null without ItemsAdder. */
    public ItemStack blank() {
        return custom(BLANK_ITEM);
    }

    public boolean isTable(ItemStack stack) {
        return TABLE_ITEM.equals(itemsAdder.idOf(stack));
    }

    /** ItemsAdder reloaded: its items may have changed. */
    public void invalidate() {
        cache.clear();
    }

    private ItemStack custom(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        ItemStack cached = cache.get(id);
        if (cached == null) {
            cached = itemsAdder.item(id);
            if (cached == null) {
                return null; // not cached: ItemsAdder may still be loading
            }
            cache.put(id, cached);
        }
        return cached.clone();
    }
}
