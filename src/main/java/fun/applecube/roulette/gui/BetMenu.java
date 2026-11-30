package fun.applecube.roulette.gui;

import fun.applecube.roulette.AppleRoulette;
import fun.applecube.roulette.config.Messages;
import fun.applecube.roulette.config.Settings;
import fun.applecube.roulette.economy.Currency;
import fun.applecube.roulette.game.RouletteTable;
import fun.applecube.roulette.game.Selection;
import fun.applecube.roulette.game.Spot;
import fun.applecube.roulette.game.Stakes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * The betting menu of one player at one table: numbers 1-36 in four rows, the outside bets in the
 * fifth, zero and the controls in the last. A click puts the selected chip on a cell.
 */
public final class BetMenu implements InventoryHolder {

    private static final int SIZE = 54;
    private static final int OUTSIDE_ROW = 36;
    private static final int ZERO = 45;
    private static final int CURRENCY = 46;
    private static final int CHIP_DOWN = 47;
    private static final int CHIP = 48;
    private static final int CHIP_UP = 49;
    private static final int STAKES = 51;
    private static final int CLEAR = 52;
    private static final int STATUS = 53;

    /**
     * The menu background: a chest-sized glyph of the pack's appleroulette:menu font, pulled left over
     * the window frame, followed by a step back to where the title starts (see pack/gen/build.py).
     */
    private static final Component BACKGROUND = Component.text("\uE000\uE001\uE002")
        .font(Key.key("appleroulette", "menu")).color(NamedTextColor.WHITE);

    private static final Map<String, Material> OUTSIDE_ICONS = Map.of(
        "low", Material.LIGHT_BLUE_WOOL, "even", Material.WHITE_WOOL, "red", Material.RED_WOOL,
        "black", Material.BLACK_WOOL, "odd", Material.LIGHT_GRAY_WOOL, "high", Material.BLUE_WOOL,
        "dozen1", Material.YELLOW_WOOL, "dozen2", Material.ORANGE_WOOL, "dozen3", Material.BROWN_WOOL);

    private final AppleRoulette plugin;
    private final RouletteTable table;
    private final Player player;
    private final Selection selection;
    private final Inventory inventory;
    /** The betting cells are painted on the menu background (resource pack) instead of being items. */
    private final boolean painted;

    public BetMenu(AppleRoulette plugin, RouletteTable table, Player player, Selection selection) {
        this.plugin = plugin;
        this.table = table;
        this.player = player;
        this.selection = selection;
        this.painted = plugin.settings().texturedMenu && plugin.chips().blank() != null;
        Messages messages = plugin.messages();
        this.inventory = Bukkit.createInventory(this, SIZE, painted
            ? Component.empty().append(BACKGROUND).append(messages.text("menu.title-painted"))
            : messages.text("menu.title"));
        if (!usable(selection.currency())) {
            for (Currency currency : Currency.values()) {
                if (usable(currency)) {
                    selection.currency(currency);
                }
            }
        }
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void open() {
        render();
        player.openInventory(inventory);
    }

    public void close() {
        if (player.getOpenInventory().getTopInventory().getHolder() == this) {
            player.closeInventory();
        }
    }

    public void closed() {
        table.menuClosed(this);
    }

    public void render() {
        for (int number = 1; number < Spot.NUMBERS; number++) {
            inventory.setItem(number - 1, cell(Spot.number(number)));
        }
        for (int i = 0; i < Spot.OUTSIDE.size(); i++) {
            inventory.setItem(OUTSIDE_ROW + i, cell(Spot.OUTSIDE.get(i)));
        }
        inventory.setItem(ZERO, cell(Spot.number(0)));
        inventory.setItem(CURRENCY, currencyButton());
        inventory.setItem(CHIP_DOWN, button(Material.RED_DYE, "menu.chip-down", List.of()));
        inventory.setItem(CHIP, chipButton());
        inventory.setItem(CHIP_UP, button(Material.LIME_DYE, "menu.chip-up", List.of()));
        inventory.setItem(STAKES, stakesButton());
        inventory.setItem(CLEAR, button(Material.BARRIER, "menu.clear", plugin.messages().lines("menu.clear-lore")));
        inventory.setItem(STATUS, statusButton());
    }

    public void click(InventoryClickEvent event) {
        int slot = event.getRawSlot();
        Spot spot = slot >= 0 && slot < OUTSIDE_ROW ? Spot.number(slot + 1)
            : slot >= OUTSIDE_ROW && slot < OUTSIDE_ROW + Spot.OUTSIDE.size() ? Spot.OUTSIDE.get(slot - OUTSIDE_ROW)
            : slot == ZERO ? Spot.number(0) : null;
        if (spot != null) {
            if (event.isRightClick()) {
                table.removeBet(player, spot);
            } else {
                table.placeBet(player, spot, selection.currency(), chip().value());
            }
            return;
        }
        Currency currency = selection.currency();
        int chips = plugin.settings().rules(currency).chips().size();
        int index = selection.chipIndex(currency, chips);
        switch (slot) {
            case CURRENCY -> {
                Currency other = currency == Currency.COINS ? Currency.SAPPHIRES : Currency.COINS;
                if (usable(other)) {
                    selection.currency(other);
                }
            }
            case CHIP_UP -> selection.selectChip(currency, Math.min(chips - 1, index + 1));
            case CHIP_DOWN -> selection.selectChip(currency, Math.max(0, index - 1));
            case CHIP -> selection.selectChip(currency, event.isRightClick() ? Math.max(0, index - 1) : (index + 1) % chips);
            case CLEAR -> {
                table.clearBets(player);
                return;
            }
            default -> {
                return;
            }
        }
        render();
    }

    private boolean usable(Currency currency) {
        return plugin.settings().rules(currency).enabled() && plugin.wallet().available(currency);
    }

    private Settings.Chip chip() {
        List<Settings.Chip> chips = plugin.settings().rules(selection.currency()).chips();
        return chips.get(selection.chipIndex(selection.currency(), chips.size()));
    }

    private ItemStack cell(Spot spot) {
        Messages messages = plugin.messages();
        Stakes mine = table.stakes(player.getUniqueId());
        List<Component> staked = new ArrayList<>();
        ItemStack chip = null;
        for (Currency currency : Currency.values()) {
            double amount = mine == null ? 0.0 : mine.on(spot, currency);
            if (amount > 0.0) {
                staked.add(messages.money(currency, amount));
                chip = plugin.chips().chip(plugin.settings().rules(currency).chipFor(amount));
            }
        }
        Component stake = staked.isEmpty() ? messages.text("menu.no-stake")
            : Component.join(JoinConfiguration.separator(Component.text(" + ")), staked);
        ItemStack item;
        if (painted) {
            // The cell itself is on the background: the slot only shows the chip lying on it.
            item = chip != null ? chip : plugin.chips().blank();
        } else {
            Material icon = spot.kind() != Spot.Kind.NUMBER ? OUTSIDE_ICONS.get(spot.id())
                : spot.number() == 0 ? Material.LIME_CONCRETE
                : Spot.isRed(spot.number()) ? Material.RED_CONCRETE : Material.BLACK_CONCRETE;
            item = new ItemStack(icon, Math.max(1, spot.number()));
        }
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Messages.plain(messages.spot(spot)));
        meta.lore(messages.lines("menu.number-lore",
            Placeholder.unparsed("payout", payout(plugin.settings().payout(spot.kind()))),
            Placeholder.component("stake", stake),
            Placeholder.component("chip", messages.money(selection.currency(), chip().value()))));
        if (!painted && !staked.isEmpty()) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack currencyButton() {
        Messages messages = plugin.messages();
        Currency currency = selection.currency();
        return button(currency == Currency.COINS ? Material.GOLD_INGOT : Material.DIAMOND, "menu.currency",
            messages.lines("menu.currency-lore"), Placeholder.component("currency", messages.currencyName(currency)));
    }

    private ItemStack chipButton() {
        Messages messages = plugin.messages();
        Currency currency = selection.currency();
        ItemStack item = plugin.chips().chip(chip());
        decorate(item, messages.item("menu.chip", Placeholder.component("chip", messages.money(currency, chip().value()))),
            messages.lines("menu.chip-lore",
                Placeholder.component("balance", messages.money(currency, plugin.wallet().balance(player, currency)))));
        return item;
    }

    private ItemStack stakesButton() {
        Messages messages = plugin.messages();
        Stakes mine = table.stakes(player.getUniqueId());
        List<Component> lore = new ArrayList<>();
        if (mine == null || mine.isEmpty()) {
            lore.add(messages.item("menu.stakes-empty"));
        } else {
            for (Map.Entry<Spot, double[]> entry : mine.spots().entrySet()) {
                for (Currency currency : Currency.values()) {
                    double amount = entry.getValue()[currency.ordinal()];
                    if (amount > 0.0 && lore.size() < 24) {
                        lore.add(messages.item("menu.stakes-line", Placeholder.component("spot", messages.spot(entry.getKey())),
                            Placeholder.component("bet", messages.money(currency, amount))));
                    }
                }
            }
        }
        return button(Material.BOOK, "menu.stakes", lore);
    }

    private ItemStack statusButton() {
        Messages messages = plugin.messages();
        List<Component> lore = new ArrayList<>();
        lore.add(switch (table.phase()) {
            case WAITING -> messages.item("menu.status-waiting");
            case BETTING -> messages.item("menu.status-betting",
                Placeholder.unparsed("seconds", Integer.toString(table.secondsLeft())));
            case SPINNING -> messages.item("menu.status-spinning");
            case RESULT -> messages.item("menu.status-result", Placeholder.component("pocket", messages.pocket(table.result())));
        });
        if (table.hasHistory()) {
            lore.add(messages.item("menu.status-history", Placeholder.component("history", table.historyLine())));
        }
        return button(Material.CLOCK, "menu.status", lore);
    }

    private ItemStack button(Material material, String nameKey, List<Component> lore, TagResolver... tags) {
        ItemStack item = new ItemStack(material);
        decorate(item, plugin.messages().item(nameKey, tags), lore);
        return item;
    }

    private static void decorate(ItemStack item, Component name, List<Component> lore) {
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name);
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
    }

    private static String payout(double factor) {
        return factor == Math.rint(factor) ? Long.toString((long) factor) : Double.toString(factor);
    }
}
