package fun.applecube.roulette.command;

import fun.applecube.roulette.AppleRoulette;
import fun.applecube.roulette.config.Messages;
import fun.applecube.roulette.game.RouletteTable;
import fun.applecube.roulette.game.TableManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** /rtable: opens the nearest table for players, manages tables for admins. */
public final class RouletteCommand implements TabExecutor {

    private static final String ADMIN = "appleroulette.admin";
    private static final String USE = "appleroulette.use";
    private static final List<String> ADMIN_COMMANDS = List.of("create", "remove", "list", "tp", "spin", "test", "give", "reload");

    private final AppleRoulette plugin;

    public RouletteCommand(AppleRoulette plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messages messages = plugin.messages();
        String sub = args.length == 0 ? "bet" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("bet")) {
            bet(sender);
            return true;
        }
        if (!sender.hasPermission(ADMIN)) {
            messages.send(sender, "errors.no-permission");
            return true;
        }
        switch (sub) {
            case "create" -> create(sender, args);
            case "remove" -> remove(sender, args);
            case "list" -> list(sender);
            case "tp" -> teleport(sender, args);
            case "spin" -> spin(sender, args);
            case "test" -> test(sender, args);
            case "give" -> give(sender, args);
            case "reload" -> {
                plugin.reload();
                plugin.messages().send(sender, "admin.reloaded");
            }
            default -> messages.send(sender, "admin.usage");
        }
        return true;
    }

    /** Tells who placed a table where it is, and why it may still be invisible. */
    public void announceCreated(CommandSender sender, RouletteTable table) {
        Messages messages = plugin.messages();
        messages.send(sender, "admin.created", Placeholder.unparsed("id", table.id()),
            Placeholder.unparsed("world", table.worldName()), Placeholder.unparsed("x", coordinate(table.x())),
            Placeholder.unparsed("y", coordinate(table.y())), Placeholder.unparsed("z", coordinate(table.z())));
        if (table.active() && !table.hasModel()) {
            messages.send(sender, "errors.model-missing");
        }
    }

    private void bet(CommandSender sender) {
        Messages messages = plugin.messages();
        if (!(sender instanceof Player player)) {
            messages.send(sender, sender.hasPermission(ADMIN) ? "admin.usage" : "errors.players-only");
            return;
        }
        if (!player.hasPermission(USE)) {
            messages.send(player, "errors.no-permission");
            return;
        }
        RouletteTable table = plugin.tables().nearest(player.getLocation(), 8.0);
        if (table == null) {
            messages.send(player, player.hasPermission(ADMIN) ? "admin.usage" : "errors.no-table");
            return;
        }
        table.openMenu(player);
    }

    private void create(CommandSender sender, String[] args) {
        Messages messages = plugin.messages();
        TableManager tables = plugin.tables();
        String id = args.length > 1 ? args[1] : tables.freeId();
        if (!id.matches("[A-Za-z0-9_-]{1,32}")) {
            messages.send(sender, "admin.usage");
            return;
        }
        Location at;
        float yaw = 0.0f;
        if (args.length >= 6) {
            World world = Bukkit.getWorld(args[2]);
            if (world == null) {
                messages.send(sender, "errors.unknown-world", Placeholder.unparsed("world", args[2]));
                return;
            }
            try {
                at = new Location(world, Double.parseDouble(args[3]), Double.parseDouble(args[4]), Double.parseDouble(args[5]));
                yaw = args.length > 6 ? Float.parseFloat(args[6]) : 0.0f;
            } catch (NumberFormatException e) {
                messages.send(sender, "admin.usage");
                return;
            }
        } else if (sender instanceof Player player) {
            at = player.getLocation();
        } else {
            messages.send(sender, "admin.usage");
            return;
        }
        RouletteTable table = tables.create(id, at, yaw);
        if (table == null) {
            messages.send(sender, "errors.table-exists", Placeholder.unparsed("id", id.toLowerCase(Locale.ROOT)));
            return;
        }
        announceCreated(sender, table);
    }

    private void remove(CommandSender sender, String[] args) {
        RouletteTable table = pick(sender, args, 1);
        if (table != null && plugin.tables().remove(table.id())) {
            plugin.messages().send(sender, "admin.removed", Placeholder.unparsed("id", table.id()));
        }
    }

    private void list(CommandSender sender) {
        Messages messages = plugin.messages();
        if (plugin.tables().tables().isEmpty()) {
            messages.send(sender, "admin.list-empty");
            return;
        }
        messages.send(sender, "admin.list-header");
        for (RouletteTable table : plugin.tables().tables()) {
            String state = !table.active() ? "admin.state-no-world" : table.hasModel() ? "admin.state-active" : "admin.state-no-model";
            messages.send(sender, "admin.list-entry", Placeholder.unparsed("id", table.id()),
                Placeholder.unparsed("world", table.worldName()), Placeholder.unparsed("x", coordinate(table.x())),
                Placeholder.unparsed("y", coordinate(table.y())), Placeholder.unparsed("z", coordinate(table.z())),
                Placeholder.component("state", messages.text(state)));
        }
    }

    private void teleport(CommandSender sender, String[] args) {
        Messages messages = plugin.messages();
        if (!(sender instanceof Player player)) {
            messages.send(sender, "errors.players-only");
            return;
        }
        RouletteTable table = pick(sender, args, 1);
        if (table == null) {
            return;
        }
        Location at = table.location();
        if (at == null) {
            messages.send(sender, "errors.unknown-world", Placeholder.unparsed("world", table.worldName()));
            return;
        }
        double reach = plugin.layout().radius() * plugin.settings().scale + 0.8;
        Location stand = at.add(0.0, 0.0, -reach);
        stand.setYaw(0.0f);
        stand.setPitch(25.0f);
        player.teleportAsync(stand);
    }

    private void spin(CommandSender sender, String[] args) {
        RouletteTable table = pick(sender, args, 1);
        if (table != null) {
            plugin.messages().send(sender, table.forceSpin() ? "admin.spin" : "admin.spin-idle");
        }
    }

    private void test(CommandSender sender, String[] args) {
        Messages messages = plugin.messages();
        if (args.length < 2) {
            messages.send(sender, "admin.usage");
            return;
        }
        int number;
        try {
            number = Integer.parseInt(args[args.length - 1]);
        } catch (NumberFormatException e) {
            number = -1;
        }
        if (number < 0 || number > 36) {
            messages.send(sender, "errors.bad-number");
            return;
        }
        RouletteTable table = pick(sender, args.length > 2 ? args : new String[] {args[0]}, 1);
        if (table == null) {
            return;
        }
        if (!table.preview(number)) {
            messages.send(sender, "errors.table-busy");
            return;
        }
        messages.send(sender, "admin.test", Placeholder.component("pocket", messages.pocket(number)));
    }

    private void give(CommandSender sender, String[] args) {
        Messages messages = plugin.messages();
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : sender instanceof Player player ? player : null;
        if (target == null) {
            messages.send(sender, "errors.players-only");
            return;
        }
        ItemStack item = plugin.chips().table();
        if (item == null) {
            messages.send(sender, "errors.no-item");
            return;
        }
        target.getInventory().addItem(item).values()
            .forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
        messages.send(sender, "admin.given", Placeholder.unparsed("player", target.getName()));
    }

    /** The table named in args[index], or the nearest one when the name is left out. Complains when there is none. */
    private RouletteTable pick(CommandSender sender, String[] args, int index) {
        Messages messages = plugin.messages();
        if (args.length > index) {
            RouletteTable table = plugin.tables().table(args[index]);
            if (table == null) {
                messages.send(sender, "errors.unknown-table", Placeholder.unparsed("id", args[index]));
            }
            return table;
        }
        RouletteTable nearest = sender instanceof Player player ? plugin.tables().nearest(player.getLocation(), 16.0) : null;
        if (nearest == null) {
            messages.send(sender, sender instanceof Player ? "errors.no-table" : "admin.usage");
        }
        return nearest;
    }

    private static String coordinate(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.2f", value);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> options = new ArrayList<>();
        if (!sender.hasPermission(ADMIN)) {
            return options;
        }
        if (args.length == 1) {
            options.addAll(ADMIN_COMMANDS);
        } else if (args.length == 2 && List.of("remove", "tp", "spin", "test").contains(args[0].toLowerCase(Locale.ROOT))) {
            plugin.tables().tables().forEach(table -> options.add(table.id()));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            Bukkit.getOnlinePlayers().forEach(player -> options.add(player.getName()));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("create")) {
            Bukkit.getWorlds().forEach(world -> options.add(world.getName()));
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(typed));
        return options;
    }
}
