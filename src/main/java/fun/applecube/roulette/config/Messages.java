package fun.applecube.roulette.config;

import fun.applecube.roulette.economy.Currency;
import fun.applecube.roulette.economy.Wallet;
import fun.applecube.roulette.game.Spot;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/** messages.yml as MiniMessage, with the plugin's defaults behind every key. */
public final class Messages {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final YamlConfiguration yaml;
    private final TagResolver prefixes;

    public Messages(Plugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        yaml = YamlConfiguration.loadConfiguration(file);
        InputStream defaults = plugin.getResource("messages.yml");
        if (defaults != null) {
            yaml.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(defaults, StandardCharsets.UTF_8)));
        }
        prefixes = TagResolver.resolver(
            Placeholder.component("prefix-ok", MINI.deserialize(raw("prefix-ok", ""))),
            Placeholder.component("prefix-error", MINI.deserialize(raw("prefix-error", ""))),
            Placeholder.component("prefix-info", MINI.deserialize(raw("prefix-info", ""))));
    }

    public Component text(String key, TagResolver... tags) {
        return parse(raw(key, key), tags);
    }

    /** A list from messages.yml, one component per line, without the italics item lore gets by default. */
    public List<Component> lines(String key, TagResolver... tags) {
        List<Component> out = new ArrayList<>();
        for (String line : yaml.getStringList(key)) {
            out.add(plain(parse(line, tags)));
        }
        return out;
    }

    /** Item names and lore are italic unless told otherwise. */
    public Component item(String key, TagResolver... tags) {
        return plain(text(key, tags));
    }

    public static Component plain(Component component) {
        return component.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public void send(Audience audience, String key, TagResolver... tags) {
        audience.sendMessage(text(key, tags));
    }

    public Component money(Currency currency, double amount) {
        return text("currency." + currency.key(), Placeholder.unparsed("amount", Wallet.number(amount)));
    }

    public Component currencyName(Currency currency) {
        return text("currency." + currency.key() + "-name");
    }

    /** "17 красное": a pocket with its colour. */
    public Component pocket(int number) {
        return text("pocket." + Spot.colour(number), Placeholder.unparsed("number", Integer.toString(number)));
    }

    /** The number alone, in the colour of its pocket. */
    public Component pocketNumber(int number) {
        return parse(raw("pocket.tag-" + Spot.colour(number), "") + number);
    }

    public Component spot(Spot spot) {
        return spot.kind() == Spot.Kind.NUMBER ? pocket(spot.number()) : text("spots." + spot.id());
    }

    /** The message as written in messages.yml, else the one bundled with the plugin, else the fallback. */
    private String raw(String key, String fallback) {
        // getString(key, def) would skip the bundled defaults, so the one-argument form is used.
        String value = yaml.getString(key);
        return value == null ? fallback : value;
    }

    private Component parse(String raw, TagResolver... tags) {
        return MINI.deserialize(raw, TagResolver.resolver(prefixes, TagResolver.resolver(tags)));
    }
}
