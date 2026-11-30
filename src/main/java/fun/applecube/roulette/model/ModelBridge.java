package fun.applecube.roulette.model;

import java.io.IOException;
import java.io.InputStream;
import java.util.logging.Level;
import kr.toxicity.model.api.BetterModel;
import kr.toxicity.model.api.BetterModelEventBus;
import kr.toxicity.model.api.data.ModelAsset;
import kr.toxicity.model.api.data.renderer.ModelRenderer;
import kr.toxicity.model.api.event.ModelAssetsEvent;
import kr.toxicity.model.api.event.ModelEventApplication;
import kr.toxicity.model.api.event.PluginEndReloadEvent;
import kr.toxicity.model.api.event.PluginStartReloadEvent;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/**
 * Hands the bundled table model to BetterModel and tells the plugin when models come and go.
 * BetterModel loads models once the server has started and again on every /bettermodel reload;
 * trackers created before a reload keep a stale renderer, so they are rebuilt each time.
 */
public final class ModelBridge {

    /** Name of the model inside the jar: bettermodel/&lt;name&gt;.bbmodel. */
    public static final String BUNDLED_MODEL = "appleroulette_table";

    private final Plugin plugin;
    private volatile boolean active = true;

    public ModelBridge(Plugin plugin) {
        this.plugin = plugin;
    }

    /** onUnload runs when BetterModel starts reloading, onReady when its models are available again. */
    public void register(Runnable onUnload, Runnable onReady) {
        ModelEventApplication application = () -> active && plugin.isEnabled();
        BetterModelEventBus bus = BetterModel.eventBus();
        bus.subscribe(application, ModelAssetsEvent.class, this::addBundledModel);
        bus.subscribe(application, PluginStartReloadEvent.class, event -> sync(onUnload));
        bus.subscribe(application, PluginEndReloadEvent.class, event -> sync(onReady));
    }

    public void close() {
        active = false;
    }

    public ModelRenderer renderer(String name) {
        return BetterModel.modelOrNull(name);
    }

    /**
     * When the plugin is loaded into a running server BetterModel has already built its models,
     * so it is asked to reload once to pick the table up.
     */
    public void reloadIfMissing(String name, long delayTicks) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (BetterModel.modelOrNull(name) != null) {
                return;
            }
            plugin.getLogger().info("Model '" + name + "' is not in BetterModel yet, requesting a BetterModel reload.");
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    BetterModel.platform().reload();
                } catch (RuntimeException e) {
                    plugin.getLogger().log(Level.WARNING, "BetterModel reload failed", e);
                }
            });
        }, delayTicks);
    }

    private void addBundledModel(ModelAssetsEvent event) {
        // BetterModel silently drops a subscriber that throws, so nothing may escape from here.
        try {
            if (event.type() != ModelRenderer.Type.GENERAL) {
                return;
            }
            for (ModelAsset asset : event.assets()) {
                if (asset.name().equals(BUNDLED_MODEL)) {
                    return; // a file with the same name in plugins/BetterModel/models replaces the bundled one
                }
            }
            event.addAsset(ModelAsset.of(BUNDLED_MODEL, this::openBundledModel));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Cannot hand the table model to BetterModel", e);
        }
    }

    private InputStream openBundledModel() throws IOException {
        InputStream stream = plugin.getResource("bettermodel/" + BUNDLED_MODEL + ".bbmodel");
        if (stream == null) {
            throw new IOException(BUNDLED_MODEL + ".bbmodel is missing from the plugin jar");
        }
        return stream;
    }

    private void sync(Runnable task) {
        try {
            if (active && plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, task);
            }
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Cannot react to a BetterModel reload", e);
        }
    }
}
