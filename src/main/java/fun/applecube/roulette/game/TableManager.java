package fun.applecube.roulette.game;

import fun.applecube.roulette.AppleRoulette;
import fun.applecube.roulette.pack.ChipItems;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.scheduler.BukkitTask;

/** All tables of the server: where they are stored, what ticks them and how players reach them. */
public final class TableManager implements Listener {

    private static final String USE = "appleroulette.use";
    private static final String ADMIN = "appleroulette.admin";

    private final AppleRoulette plugin;
    private final File file;
    private final PendingStore pending;
    private final Map<String, RouletteTable> tables = new LinkedHashMap<>();
    private final Map<UUID, Selection> selections = new HashMap<>();
    private BukkitTask ticker;
    private int tick;

    public TableManager(AppleRoulette plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "tables.yml");
        this.pending = new PendingStore(plugin.getDataFolder(), plugin.getLogger());
    }

    public void start() {
        load();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        // Economy plugins may enable after this one, so leftovers are paid on the first tick.
        Bukkit.getScheduler().runTask(plugin, () -> {
            int refunded = pending.refundLeftovers(plugin.wallet());
            if (refunded > 0) {
                plugin.getLogger().info("Returned " + refunded + " stake(s) left on the tables by an unclean shutdown.");
            }
            savePending();
        });
    }

    public void stop() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        HandlerList.unregisterAll(this);
        tables.values().forEach(RouletteTable::deactivate);
        savePending();
        tables.clear();
    }

    public Collection<RouletteTable> tables() {
        return Collections.unmodifiableCollection(tables.values());
    }

    public RouletteTable table(String id) {
        return tables.get(id.toLowerCase(Locale.ROOT));
    }

    public Selection selection(Player player) {
        return selections.computeIfAbsent(player.getUniqueId(), key -> new Selection());
    }

    public void savePending() {
        pending.save(tables.values());
    }

    /** A free name for a new table: table1, table2, ... */
    public String freeId() {
        for (int i = 1; ; i++) {
            if (!tables.containsKey("table" + i)) {
                return "table" + i;
            }
        }
    }

    /** Puts a new table on the block column the location is in. Null when the name is taken. */
    public RouletteTable create(String id, Location at, float yaw) {
        String key = id.toLowerCase(Locale.ROOT);
        if (tables.containsKey(key)) {
            return null;
        }
        double y = Math.round(at.getY() * 16.0) / 16.0;
        RouletteTable table = new RouletteTable(plugin, key, at.getWorld().getName(),
            Math.floor(at.getX()) + 0.5, y, Math.floor(at.getZ()) + 0.5, yaw);
        tables.put(key, table);
        if (plugin.settings().collision) {
            table.placeBarriers();
        }
        table.activate();
        save();
        return table;
    }

    public boolean remove(String id) {
        RouletteTable table = tables.remove(id.toLowerCase(Locale.ROOT));
        if (table == null) {
            return false;
        }
        table.deactivate();
        table.removeBarriers();
        save();
        savePending();
        return true;
    }

    /** The closest active table within the given distance, or null. */
    public RouletteTable nearest(Location from, double distance) {
        RouletteTable best = null;
        double bestSquared = distance * distance;
        for (RouletteTable table : tables.values()) {
            Location at = table.location();
            if (table.active() && at.getWorld().equals(from.getWorld()) && at.distanceSquared(from) <= bestSquared) {
                best = table;
                bestSquared = at.distanceSquared(from);
            }
        }
        return best;
    }

    /** BetterModel is about to drop its models. */
    public void modelsUnloaded() {
        tables.values().forEach(RouletteTable::detachModel);
    }

    /** BetterModel finished (re)loading. */
    public void modelsReady() {
        tables.values().forEach(RouletteTable::attachModel);
        updateViewers();
    }

    private void tick() {
        for (RouletteTable table : tables.values()) {
            try {
                table.tick();
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, "Table " + table.id() + " failed to tick; its bets are returned", e);
                table.refundAll();
            }
        }
        if (++tick % 10 == 0) {
            updateViewers();
        }
    }

    private void updateViewers() {
        for (RouletteTable table : tables.values()) {
            if (table.active()) {
                table.updateViewers(table.location().getWorld().getPlayers());
            }
        }
    }

    // --- storage ----------------------------------------------------------------------------------

    private void load() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = yaml.getConfigurationSection("tables");
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null || entry.getString("world") == null) {
                continue;
            }
            RouletteTable table = new RouletteTable(plugin, id.toLowerCase(Locale.ROOT), entry.getString("world"),
                entry.getDouble("x"), entry.getDouble("y"), entry.getDouble("z"), (float) entry.getDouble("yaw"));
            for (String barrier : entry.getStringList("barriers")) {
                String[] parts = barrier.split(",");
                try {
                    table.barriers().add(new int[] {Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()),
                        Integer.parseInt(parts[2].trim())});
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("tables.yml: bad barrier '" + barrier + "' of table " + id);
                }
            }
            tables.put(table.id(), table);
            if (!table.activate()) {
                plugin.getLogger().warning("tables.yml: world '" + table.worldName() + "' of table " + id
                    + " is not loaded; the table appears when the world does");
            }
        }
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (RouletteTable table : tables.values()) {
            String path = "tables." + table.id() + ".";
            yaml.set(path + "world", table.worldName());
            yaml.set(path + "x", table.x());
            yaml.set(path + "y", table.y());
            yaml.set(path + "z", table.z());
            yaml.set(path + "yaw", (double) table.yaw());
            List<String> barriers = new ArrayList<>();
            for (int[] barrier : table.barriers()) {
                barriers.add(barrier[0] + "," + barrier[1] + "," + barrier[2]);
            }
            yaml.set(path + "barriers", barriers);
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not save tables.yml", e);
        }
    }

    // --- events -----------------------------------------------------------------------------------

    // Region plugins cancel clicks on entities they do not know; the table's own click box still opens the menu.
    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        RouletteTable table = byHitbox(event.getRightClicked());
        if (table != null) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) {
                open(event.getPlayer(), table);
            }
        }
    }

    @EventHandler
    public void onAttackEntity(PrePlayerAttackEntityEvent event) {
        RouletteTable table = byHitbox(event.getAttacked());
        if (table != null) {
            event.setCancelled(true);
            open(event.getPlayer(), table);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractBlock(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getClickedBlock() == null) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block.getType() == Material.BARRIER) {
            for (RouletteTable table : tables.values()) {
                if (table.ownsBarrier(block)) {
                    event.setCancelled(true);
                    open(event.getPlayer(), table);
                    return;
                }
            }
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.useItemInHand() == org.bukkit.event.Event.Result.DENY) {
            return;
        }
        ChipItems chips = plugin.chips();
        Player player = event.getPlayer();
        if (event.getItem() == null || !chips.isTable(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        if (!player.hasPermission(ADMIN)) {
            plugin.messages().send(player, "errors.no-permission");
            return;
        }
        Block target = block.getRelative(event.getBlockFace() == BlockFace.DOWN ? BlockFace.UP : event.getBlockFace());
        if (event.getBlockFace() == BlockFace.UP || !target.getType().isAir()) {
            target = block.getRelative(BlockFace.UP);
        }
        RouletteTable table = create(freeId(), target.getLocation(), 0.0f);
        plugin.commands().announceCreated(player, table);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        tables.values().forEach(table -> table.forget(event.getPlayer()));
        selections.remove(event.getPlayer().getUniqueId());
    }

    // The client throws its entities away when it changes world or respawns: show the tables again.
    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        tables.values().forEach(table -> table.forget(event.getPlayer()));
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        tables.values().forEach(table -> table.forget(event.getPlayer()));
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        for (RouletteTable table : tables.values()) {
            if (table.worldName().equals(event.getWorld().getName())) {
                table.activate();
            }
        }
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        for (RouletteTable table : tables.values()) {
            if (table.worldName().equals(event.getWorld().getName())) {
                table.deactivate();
            }
        }
        savePending();
    }

    private RouletteTable byHitbox(Entity entity) {
        for (RouletteTable table : tables.values()) {
            if (entity.getUniqueId().equals(table.hitboxId())) {
                return table;
            }
        }
        return null;
    }

    private void open(Player player, RouletteTable table) {
        if (!player.hasPermission(USE)) {
            plugin.messages().send(player, "errors.no-permission");
            return;
        }
        table.openMenu(player);
    }
}
