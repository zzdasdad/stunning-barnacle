package fun.applecube.roulette;

import fun.applecube.roulette.command.RouletteCommand;
import fun.applecube.roulette.config.Messages;
import fun.applecube.roulette.config.Settings;
import fun.applecube.roulette.economy.Currency;
import fun.applecube.roulette.economy.Wallet;
import fun.applecube.roulette.game.TableManager;
import fun.applecube.roulette.gui.MenuListener;
import fun.applecube.roulette.model.Layout;
import fun.applecube.roulette.model.ModelBridge;
import fun.applecube.roulette.pack.ChipItems;
import fun.applecube.roulette.pack.ItemsAdderBridge;
import fun.applecube.roulette.pack.PackInstaller;
import java.io.IOException;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/** Roulette with a 3D table: the wheel is a BetterModel model, chips and the table item come from ItemsAdder. */
public final class AppleRoulette extends JavaPlugin {

    private final PackInstaller pack = new PackInstaller(this);
    private Layout layout;
    private Settings settings;
    private Messages messages;
    private Wallet wallet;
    private ChipItems chips;
    private ModelBridge models;
    private TableManager tables;
    private RouletteCommand commands;

    @Override
    public void onLoad() {
        saveDefaultConfig();
        // ItemsAdder reads its contents folder while enabling, so the art has to be on disk before that.
        if (getConfig().getBoolean("resource-pack.install-itemsadder-content", true)) {
            pack.installContent();
        }
    }

    @Override
    public void onEnable() {
        try {
            layout = Layout.load(getResource("layout.json"));
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "layout.json in the plugin jar is unusable; disabling", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        loadConfiguration();
        wallet = new Wallet(getLogger());
        ItemsAdderBridge itemsAdder = new ItemsAdderBridge(this);
        chips = new ChipItems(itemsAdder);
        itemsAdder.onItemsLoaded(chips::invalidate);

        models = new ModelBridge(this);
        tables = new TableManager(this);
        // Lambdas, not method references: /rtable reload replaces the manager.
        models.register(() -> tables.modelsUnloaded(), () -> tables.modelsReady());
        tables.start();
        models.reloadIfMissing(ModelBridge.BUNDLED_MODEL, 100L);
        if (settings.autoIazip) {
            pack.zipWhenChanged(itemsAdder, () -> models.renderer(ModelBridge.BUNDLED_MODEL) != null);
        }

        commands = new RouletteCommand(this);
        PluginCommand command = getCommand("rtable");
        if (command != null) {
            command.setExecutor(commands);
            command.setTabCompleter(commands);
        }
        Bukkit.getPluginManager().registerEvents(new MenuListener(), this);
        // One tick later every plugin is enabled, including economy providers that load after this one.
        Bukkit.getScheduler().runTask(this, () -> getLogger().info("AppleRoulette enabled: " + tables.tables().size()
            + " table(s), coins " + (wallet.available(Currency.COINS) ? "on" : "off")
            + ", sapphires " + (wallet.available(Currency.SAPPHIRES) ? "on" : "off")));
    }

    @Override
    public void onDisable() {
        if (tables != null) {
            tables.stop();
        }
        if (models != null) {
            models.close();
        }
    }

    /** /rtable reload: rereads config.yml and messages.yml; running rounds are cancelled and refunded. */
    public void reload() {
        tables.stop();
        reloadConfig();
        loadConfiguration();
        chips.invalidate();
        tables = new TableManager(this);
        tables.start();
    }

    private void loadConfiguration() {
        settings = new Settings(getConfig(), getLogger());
        messages = new Messages(this);
    }

    public Layout layout() {
        return layout;
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public Wallet wallet() {
        return wallet;
    }

    public ChipItems chips() {
        return chips;
    }

    public ModelBridge models() {
        return models;
    }

    public TableManager tables() {
        return tables;
    }

    public RouletteCommand commands() {
        return commands;
    }
}
