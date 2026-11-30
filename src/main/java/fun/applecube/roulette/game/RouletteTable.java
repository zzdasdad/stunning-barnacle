package fun.applecube.roulette.game;

import fun.applecube.roulette.AppleRoulette;
import fun.applecube.roulette.config.Messages;
import fun.applecube.roulette.config.Settings;
import fun.applecube.roulette.display.TableDisplays;
import fun.applecube.roulette.economy.Currency;
import fun.applecube.roulette.economy.Wallet;
import fun.applecube.roulette.gui.BetMenu;
import fun.applecube.roulette.model.Layout;
import fun.applecube.roulette.model.TableView;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import kr.toxicity.model.api.data.renderer.ModelRenderer;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * One roulette table: where it stands, the round being played on it and everything that shows it.
 * A round starts with the first bet, runs a betting countdown, spins (the model animation decides how
 * long) and pays out when the ball has dropped into its pocket.
 */
public final class RouletteTable {

    public enum Phase { WAITING, BETTING, SPINNING, RESULT }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppleRoulette plugin;
    private final String id;
    private final String worldName;
    private final double x;
    private final double y;
    private final double z;
    private final float yaw;
    private final List<int[]> barriers = new ArrayList<>();

    private final Map<UUID, Stakes> stakes = new LinkedHashMap<>();
    private final Deque<Integer> history = new ArrayDeque<>();
    private final Set<BetMenu> menus = new HashSet<>();

    private Location base;
    private TableDisplays displays;
    private TableView view;
    private boolean active;

    private Phase phase = Phase.WAITING;
    private int ticksLeft;
    private int result = -1;
    private boolean preview;
    private long spinStarted;
    private int nextClick;
    private int nextBounce;
    private double[] clicks = new double[0];

    public RouletteTable(AppleRoulette plugin, String id, String worldName, double x, double y, double z, float yaw) {
        this.plugin = plugin;
        this.id = id;
        this.worldName = worldName;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
    }

    // --- placement ------------------------------------------------------------------------------

    public String id() {
        return id;
    }

    public String worldName() {
        return worldName;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public float yaw() {
        return yaw;
    }

    public List<int[]> barriers() {
        return barriers;
    }

    public boolean active() {
        return active;
    }

    public boolean hasModel() {
        return view != null;
    }

    /** The base point of the table, null while its world is not loaded. */
    public Location location() {
        return base == null ? null : base.clone();
    }

    public UUID hitboxId() {
        return displays == null ? null : displays.hitboxId();
    }

    public boolean ownsBarrier(Block block) {
        if (!active || !block.getWorld().getName().equals(worldName)) {
            return false;
        }
        for (int[] barrier : barriers) {
            if (barrier[0] == block.getX() && barrier[1] == block.getY() && barrier[2] == block.getZ()) {
                return true;
            }
        }
        return false;
    }

    /** Spawns the table once its world is there. Returns whether the table is active afterwards. */
    public boolean activate() {
        World world = Bukkit.getWorld(worldName);
        if (active || world == null) {
            return active;
        }
        base = new Location(world, x, y, z);
        base.getChunk().addPluginChunkTicket(plugin);
        displays = new TableDisplays(base, yaw, plugin.settings().scale, plugin.layout());
        displays.spawn();
        active = true;
        attachModel();
        refresh();
        return true;
    }

    /** Takes the table out of the world. Running bets are paid back first. */
    public void deactivate() {
        if (!active) {
            return;
        }
        refundAll();
        for (BetMenu menu : List.copyOf(menus)) {
            menu.close();
        }
        menus.clear();
        detachModel();
        displays.remove();
        displays = null;
        if (base.getWorld() != null && base.isChunkLoaded()) {
            base.getChunk().removePluginChunkTicket(plugin);
        }
        phase = Phase.WAITING;
        active = false;
    }

    /** (Re)creates the BetterModel tracker; BetterModel drops its models on every reload. */
    public void attachModel() {
        if (!active) {
            return;
        }
        detachModel();
        Settings settings = plugin.settings();
        ModelRenderer renderer = plugin.models().renderer(settings.modelName);
        if (renderer == null) {
            return;
        }
        try {
            view = new TableView(renderer, base, yaw, settings.scale, plugin.layout(), settings.idleRotation);
            if (result >= 0 && (phase == Phase.SPINNING || phase == Phase.RESULT)) {
                view.spin(result); // a reload in the middle of a round: at least end on the right pocket
            }
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Cannot show the model of table " + id, e);
        }
    }

    public void detachModel() {
        if (view != null) {
            view.close();
            view = null;
        }
    }

    public void updateViewers(Collection<? extends Player> players) {
        if (view != null) {
            view.updateViewers(players, plugin.settings().viewDistance);
        }
    }

    public void forget(Player player) {
        if (view != null) {
            view.forget(player);
        }
    }

    /** Puts invisible barriers where the table stands, without touching blocks that are already there. */
    public void placeBarriers() {
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return;
        }
        double reach = plugin.layout().radius() * plugin.settings().scale - 0.35;
        int steps = (int) Math.ceil(reach);
        int by = (int) Math.floor(y + 0.01);
        for (int dx = -steps; dx <= steps; dx++) {
            for (int dz = -steps; dz <= steps; dz++) {
                if (Math.hypot(dx, dz) > reach) {
                    continue;
                }
                Block block = world.getBlockAt((int) Math.floor(x) + dx, by, (int) Math.floor(z) + dz);
                if (block.getType().isAir()) {
                    block.setType(Material.BARRIER, false);
                    barriers.add(new int[] {block.getX(), block.getY(), block.getZ()});
                }
            }
        }
    }

    public void removeBarriers() {
        World world = Bukkit.getWorld(worldName);
        if (world != null) {
            for (int[] barrier : barriers) {
                Block block = world.getBlockAt(barrier[0], barrier[1], barrier[2]);
                if (block.getType() == Material.BARRIER) {
                    block.setType(Material.AIR, false);
                }
            }
        }
        barriers.clear();
    }

    // --- round ----------------------------------------------------------------------------------

    public Phase phase() {
        return phase;
    }

    public int secondsLeft() {
        return (ticksLeft + 19) / 20;
    }

    /** The number of the running or last spin, -1 before the first one. */
    public int result() {
        return result;
    }

    public Collection<Stakes> stakes() {
        return stakes.values();
    }

    public Stakes stakes(UUID player) {
        return stakes.get(player);
    }

    /** True while there is money on the table that has not been paid out or returned. */
    public boolean hasUnsettledStakes() {
        return !stakes.isEmpty() && phase != Phase.RESULT;
    }

    public boolean acceptsBets() {
        return active && !preview && (phase == Phase.WAITING || phase == Phase.BETTING);
    }

    public void tick() {
        if (!active) {
            return;
        }
        switch (phase) {
            case WAITING -> { }
            case BETTING -> {
                if (--ticksLeft <= 0) {
                    startSpin();
                } else if (ticksLeft % 20 == 0) {
                    refresh();
                }
            }
            case SPINNING -> tickSpin();
            case RESULT -> {
                if (--ticksLeft <= 0) {
                    reset();
                }
            }
        }
    }

    public boolean placeBet(Player player, Spot spot, Currency currency, double amount) {
        Messages messages = plugin.messages();
        Wallet wallet = plugin.wallet();
        Settings.CurrencyRules rules = plugin.settings().rules(currency);
        if (!acceptsBets()) {
            messages.send(player, "errors.bets-closed");
            return false;
        }
        if (!rules.enabled() || !wallet.available(currency)) {
            messages.send(player, "errors.no-currency");
            return false;
        }
        Stakes mine = stakes.get(player.getUniqueId());
        double onSpot = mine == null ? 0.0 : mine.on(spot, currency);
        double total = mine == null ? 0.0 : mine.total(currency);
        if (amount + 1.0e-6 < rules.min()) {
            messages.send(player, "errors.bet-min", Placeholder.component("min", messages.money(currency, rules.min())));
            return false;
        }
        if (onSpot + amount > rules.max() + 1.0e-6) {
            messages.send(player, "errors.bet-max", Placeholder.component("max", messages.money(currency, rules.max())));
            return false;
        }
        if (total + amount > rules.maxTotal() + 1.0e-6) {
            messages.send(player, "errors.bet-total", Placeholder.component("max", messages.money(currency, rules.maxTotal())));
            return false;
        }
        if (!wallet.take(player, currency, amount)) {
            messages.send(player, "errors.no-money", Placeholder.component("bet", messages.money(currency, amount)));
            return false;
        }
        if (mine == null) {
            mine = new Stakes(player.getUniqueId(), player.getName());
            stakes.put(player.getUniqueId(), mine);
        }
        mine.add(spot, currency, amount);
        plugin.tables().savePending();
        if (phase == Phase.WAITING) {
            phase = Phase.BETTING;
            ticksLeft = plugin.settings().bettingSeconds * 20;
        }
        showChips(spot);
        play("bet");
        messages.send(player, "bets.placed", Placeholder.component("bet", messages.money(currency, amount)),
            Placeholder.component("spot", messages.spot(spot)));
        refresh();
        return true;
    }

    /** Takes a player's stake off one spot and gives it back. */
    public boolean removeBet(Player player, Spot spot) {
        Messages messages = plugin.messages();
        if (!acceptsBets()) {
            messages.send(player, "errors.bets-closed");
            return false;
        }
        Stakes mine = stakes.get(player.getUniqueId());
        double[] amounts = mine == null ? null : mine.take(spot);
        if (amounts == null) {
            messages.send(player, "errors.no-bet");
            return false;
        }
        for (Currency currency : Currency.values()) {
            double amount = amounts[currency.ordinal()];
            if (amount > 0.0) {
                plugin.wallet().give(player.getUniqueId(), currency, amount);
                messages.send(player, "bets.removed", Placeholder.component("bet", messages.money(currency, amount)),
                    Placeholder.component("spot", messages.spot(spot)));
            }
        }
        afterStakesRemoved(mine);
        showChips(spot);
        refresh();
        return true;
    }

    /** Gives back everything a player has on the table. */
    public boolean clearBets(Player player) {
        Messages messages = plugin.messages();
        if (!acceptsBets()) {
            messages.send(player, "errors.bets-closed");
            return false;
        }
        Stakes mine = stakes.get(player.getUniqueId());
        if (mine == null || mine.isEmpty()) {
            messages.send(player, "errors.no-bet");
            return false;
        }
        List<Spot> spots = new ArrayList<>(mine.spots().keySet());
        for (Currency currency : Currency.values()) {
            double total = mine.total(currency);
            if (total > 0.0) {
                plugin.wallet().give(player.getUniqueId(), currency, total);
                messages.send(player, "bets.cleared", Placeholder.component("bet", messages.money(currency, total)));
            }
        }
        spots.forEach(mine::take);
        afterStakesRemoved(mine);
        spots.forEach(this::showChips);
        refresh();
        return true;
    }

    /** Ends the betting countdown now. False when nobody has bet. */
    public boolean forceSpin() {
        if (phase != Phase.BETTING) {
            return false;
        }
        ticksLeft = 1;
        return true;
    }

    /** Plays a spin that ends on the given number without any money involved. */
    public boolean preview(int number) {
        if (!active || phase != Phase.WAITING || !stakes.isEmpty()) {
            return false;
        }
        beginSpin(number, true);
        return true;
    }

    public void openMenu(Player player) {
        BetMenu menu = new BetMenu(plugin, this, player, plugin.tables().selection(player));
        menus.add(menu);
        menu.open();
    }

    public void menuClosed(BetMenu menu) {
        menus.remove(menu);
    }

    /** Pays every stake back, e.g. when the table is removed or the plugin stops. */
    public void refundAll() {
        if (stakes.isEmpty() || phase == Phase.RESULT) {
            stakes.clear();
            return;
        }
        Messages messages = plugin.messages();
        for (Stakes mine : stakes.values()) {
            Player player = Bukkit.getPlayer(mine.player());
            for (Currency currency : Currency.values()) {
                double total = mine.total(currency);
                if (total <= 0.0) {
                    continue;
                }
                if (!plugin.wallet().give(mine.player(), currency, total)) {
                    plugin.getLogger().warning("Could not refund " + total + " " + currency.key() + " to " + mine.name());
                } else if (player != null) {
                    messages.send(player, "bets.refund", Placeholder.component("bet", messages.money(currency, total)));
                }
            }
        }
        stakes.clear();
        if (displays != null) {
            displays.clearChips();
        }
        plugin.tables().savePending();
    }

    private void afterStakesRemoved(Stakes mine) {
        if (mine.isEmpty()) {
            stakes.remove(mine.player());
        }
        if (stakes.isEmpty()) {
            phase = Phase.WAITING; // nobody is in the round any more: stop the countdown
        }
        plugin.tables().savePending();
    }

    private void startSpin() {
        if (stakes.isEmpty()) {
            phase = Phase.WAITING;
            refresh();
            return;
        }
        beginSpin(RANDOM.nextInt(Spot.NUMBERS), false);
        Component notice = plugin.messages().text("round.no-more-bets");
        audience().forEach(player -> player.sendMessage(notice));
        play("no-more-bets");
    }

    private void beginSpin(int number, boolean isPreview) {
        result = number;
        preview = isPreview;
        phase = Phase.SPINNING;
        spinStarted = System.nanoTime();
        clicks = plugin.layout().clicks(number);
        nextClick = 0;
        nextBounce = 0;
        if (view != null) {
            view.spin(number);
        }
        refresh();
    }

    private void tickSpin() {
        // Wall-clock time: the animation runs on BetterModel's own clock, not on server ticks.
        double seconds = (System.nanoTime() - spinStarted) / 1.0e9;
        Layout layout = plugin.layout();
        boolean ticked = false;
        while (nextClick < clicks.length && clicks[nextClick] <= seconds) {
            nextClick++;
            ticked = true;
        }
        if (ticked) {
            play("tick");
        }
        double[] bounces = layout.bounces();
        while (nextBounce < bounces.length && bounces[nextBounce] <= seconds) {
            nextBounce++;
            play("bounce");
        }
        if (seconds * 20.0 >= layout.settleTick() + 3) {
            settle();
        }
    }

    private void settle() {
        Messages messages = plugin.messages();
        Settings settings = plugin.settings();
        Layout layout = plugin.layout();
        phase = Phase.RESULT;
        ticksLeft = Math.max(settings.resultSeconds * 20, layout.spinTicks() - layout.settleTick() + 10);
        play("result");
        if (preview) {
            refresh();
            return;
        }
        history.addFirst(result);
        while (history.size() > settings.history) {
            history.removeLast();
        }
        Component announcement = messages.text("round.result", Placeholder.component("pocket", messages.pocket(result)));
        Set<Player> audience = audience();
        audience.forEach(player -> player.sendMessage(announcement));
        Set<Spot> placed = new HashSet<>();
        for (Stakes mine : stakes.values()) {
            placed.addAll(mine.spots().keySet());
            double[] won = mine.winnings(result, settings::payout);
            List<Component> prizes = new ArrayList<>();
            for (Currency currency : Currency.values()) {
                double amount = won[currency.ordinal()];
                if (amount <= 0.0) {
                    continue;
                }
                if (!plugin.wallet().give(mine.player(), currency, amount)) {
                    plugin.getLogger().warning("Could not pay " + amount + " " + currency.key() + " to " + mine.name());
                }
                prizes.add(messages.money(currency, amount));
            }
            Player player = Bukkit.getPlayer(mine.player());
            if (player == null) {
                continue;
            }
            if (prizes.isEmpty()) {
                messages.send(player, "round.lose");
                play(player, "lose");
            } else {
                messages.send(player, "round.win",
                    Placeholder.component("win", Component.join(JoinConfiguration.separator(Component.text(" + ")), prizes)));
                play(player, "win");
            }
        }
        for (Spot spot : placed) {
            if (!spot.covers(result)) {
                displays.chips(spot, List.of()); // the croupier sweeps the losing chips away
            }
        }
        plugin.tables().savePending();
        refresh();
    }

    private void reset() {
        stakes.clear();
        displays.clearChips();
        preview = false;
        phase = Phase.WAITING;
        refresh();
    }

    // --- presentation -----------------------------------------------------------------------------

    /** Redraws the text above the table and every open bet menu. */
    public void refresh() {
        if (!active) {
            return;
        }
        displays.text(hologram());
        for (BetMenu menu : List.copyOf(menus)) {
            menu.render();
        }
    }

    /** Last numbers, newest first, each in the colour of its pocket. */
    public Component historyLine() {
        List<Component> numbers = new ArrayList<>();
        for (int number : history) {
            numbers.add(plugin.messages().pocketNumber(number));
        }
        return Component.join(JoinConfiguration.separator(Component.text(" ")), numbers);
    }

    public boolean hasHistory() {
        return !history.isEmpty();
    }

    private Component hologram() {
        Messages messages = plugin.messages();
        List<Component> lines = new ArrayList<>();
        lines.add(messages.text("holo.title"));
        lines.add(switch (phase) {
            case WAITING -> messages.text("holo.waiting");
            case BETTING -> messages.text("holo.betting", Placeholder.unparsed("seconds", Integer.toString(secondsLeft())));
            case SPINNING -> messages.text("holo.spinning");
            case RESULT -> messages.text("holo.result", Placeholder.component("pocket", messages.pocket(result)));
        });
        if (!stakes.isEmpty()) {
            List<Component> bank = new ArrayList<>();
            for (Currency currency : Currency.values()) {
                double total = stakes.values().stream().mapToDouble(mine -> mine.total(currency)).sum();
                if (total > 0.0) {
                    bank.add(messages.money(currency, total));
                }
            }
            lines.add(messages.text("holo.bank", Placeholder.unparsed("players", Integer.toString(stakes.size())),
                Placeholder.component("bank", Component.join(JoinConfiguration.separator(Component.text(" + ")), bank))));
        }
        if (!history.isEmpty()) {
            lines.add(messages.text("holo.history", Placeholder.component("history", historyLine())));
        }
        if (phase == Phase.WAITING || phase == Phase.BETTING) {
            lines.add(messages.text("holo.hint"));
        }
        return Component.join(JoinConfiguration.newlines(), lines);
    }

    /** One chip per bettor and currency on the cell, sized by the stake. */
    private void showChips(Spot spot) {
        List<ItemStack> chips = new ArrayList<>();
        for (Stakes mine : stakes.values()) {
            for (Currency currency : Currency.values()) {
                double amount = mine.on(spot, currency);
                if (amount > 0.0) {
                    chips.add(plugin.chips().chip(plugin.settings().rules(currency).chipFor(amount)));
                }
            }
        }
        displays.chips(spot, chips);
    }

    /** Players standing near the table plus everybody with a stake on it. */
    private Set<Player> audience() {
        Set<Player> players = new HashSet<>();
        double radius = plugin.settings().announceRadius;
        for (Player player : base.getWorld().getPlayers()) {
            if (player.getLocation().distanceSquared(base) <= radius * radius) {
                players.add(player);
            }
        }
        for (UUID bettor : stakes.keySet()) {
            Player player = Bukkit.getPlayer(bettor);
            if (player != null) {
                players.add(player);
            }
        }
        return players;
    }

    private void play(String name) {
        Sound sound = plugin.settings().sound(name);
        if (sound != null && active) {
            base.getWorld().playSound(sound, x, y + plugin.layout().topY(), z);
        }
    }

    private void play(Player player, String name) {
        Sound sound = plugin.settings().sound(name);
        if (sound != null) {
            player.playSound(sound);
        }
    }
}
