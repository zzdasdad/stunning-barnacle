package fun.applecube.roulette.pack;

import java.lang.reflect.Method;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * The few ItemsAdder calls the plugin needs, made reflectively: ItemsAdder publishes no Maven
 * artifact for its API, and the plugin has to keep working (with vanilla items) without it.
 */
public final class ItemsAdderBridge {

    private final Plugin plugin;
    private Method getInstance;
    private Method getItemStack;
    private Method byItemStack;
    private Method getNamespacedId;
    private Method areItemsLoaded;
    private boolean hooked;

    public ItemsAdderBridge(Plugin plugin) {
        this.plugin = plugin;
        if (Bukkit.getPluginManager().getPlugin("ItemsAdder") == null) {
            return;
        }
        try {
            Class<?> stack = Class.forName("dev.lone.itemsadder.api.CustomStack");
            getInstance = stack.getMethod("getInstance", String.class);
            getItemStack = stack.getMethod("getItemStack");
            byItemStack = stack.getMethod("byItemStack", ItemStack.class);
            getNamespacedId = stack.getMethod("getNamespacedID");
            areItemsLoaded = Class.forName("dev.lone.itemsadder.api.ItemsAdder").getMethod("areItemsLoaded");
            hooked = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "ItemsAdder is installed but its API is not what the plugin expects; using vanilla items", e);
        }
    }

    public boolean present() {
        return hooked && Bukkit.getPluginManager().isPluginEnabled("ItemsAdder");
    }

    /** True once ItemsAdder has read its item configs. */
    public boolean itemsLoaded() {
        if (!present()) {
            return false;
        }
        try {
            return (Boolean) areItemsLoaded.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** A fresh copy of the ItemsAdder item, or null when it does not exist (yet). */
    public ItemStack item(String namespacedId) {
        if (!present() || namespacedId == null || namespacedId.isBlank()) {
            return null;
        }
        try {
            Object custom = getInstance.invoke(null, namespacedId);
            ItemStack stack = custom == null ? null : (ItemStack) getItemStack.invoke(custom);
            return stack == null ? null : stack.clone();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** "namespace:id" of an ItemsAdder item, null for anything else. */
    public String idOf(ItemStack stack) {
        if (!present() || stack == null || stack.getType().isAir()) {
            return null;
        }
        try {
            Object custom = byItemStack.invoke(null, stack);
            return custom == null ? null : (String) getNamespacedId.invoke(custom);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Runs the task every time ItemsAdder (re)loads its items. */
    public void onItemsLoaded(Runnable task) {
        listen("ItemsAdderLoadDataEvent", task);
    }

    /** Runs the task every time ItemsAdder has finished building its resource pack. */
    public void onPackCompressed(Runnable task) {
        listen("ItemsAdderPackCompressedEvent", task);
    }

    private void listen(String event, Runnable task) {
        if (!hooked) {
            return;
        }
        try {
            Class<? extends Event> type = Class.forName("dev.lone.itemsadder.api.Events." + event).asSubclass(Event.class);
            Bukkit.getPluginManager().registerEvent(type, new Listener() { }, EventPriority.MONITOR,
                (listener, fired) -> task.run(), plugin);
        } catch (ReflectiveOperationException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Cannot listen for ItemsAdder's " + event, e);
        }
    }
}
