package fun.applecube.roulette.pack;

import fun.applecube.roulette.model.ModelBridge;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Keeps the server's resource pack in step with the plugin jar, the way the other APPLECUBE plugins do:
 * the ItemsAdder content (chips, table item) is copied to plugins/ItemsAdder/contents/appleroulette, and
 * /iazip is run once after the bundled art or the table model changed. BetterModel writes the model into
 * its build folder, which ItemsAdder merges while zipping.
 */
public final class PackInstaller {

    public static final String NAMESPACE = "appleroulette";

    private static final String BUNDLE = "itemsadder/";
    private static final String CONTENT_MARKER = ".appleroulette-pack";
    private static final String ZIP_MARKER = ".pack-zipped";

    private final Plugin plugin;

    public PackInstaller(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Copies the bundled ItemsAdder content when it differs from what is installed.
     * Called from onLoad: ItemsAdder reads its contents folder when it enables.
     */
    public void installContent() {
        Plugin itemsAdder = Bukkit.getPluginManager().getPlugin("ItemsAdder");
        if (itemsAdder == null) {
            return;
        }
        Path content = itemsAdder.getDataFolder().toPath().resolve("contents").resolve(NAMESPACE);
        Path marker = content.resolve(CONTENT_MARKER);
        try {
            Map<String, byte[]> files = bundle();
            String hash = hash(files, null);
            if (Files.exists(marker) && Files.readString(marker).trim().equals(hash)) {
                return;
            }
            deleteTree(content.resolve("configs"));
            deleteTree(content.resolve("resourcepack"));
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                Path target = content.resolve(file.getKey());
                Files.createDirectories(target.getParent());
                Files.write(target, file.getValue());
            }
            Files.writeString(marker, hash + "\n");
            plugin.getLogger().info("ItemsAdder content updated: " + content + " (" + files.size() + " files).");
        } catch (IOException | NoSuchAlgorithmException e) {
            plugin.getLogger().log(Level.WARNING, "Cannot write the ItemsAdder content", e);
        }
    }

    /**
     * Runs /iazip when the bundled art or model differs from what was last zipped. ItemsAdder refuses
     * the command while it is still loading, so the command is repeated until ItemsAdder reports a
     * finished pack; only then is the new state remembered.
     */
    public void zipWhenChanged(ItemsAdderBridge itemsAdder, BooleanSupplier modelsReady) {
        if (Bukkit.getPluginManager().getPlugin("ItemsAdder") == null) {
            return;
        }
        Path marker = plugin.getDataFolder().toPath().resolve(ZIP_MARKER);
        String hash;
        try {
            hash = hash(bundle(), read("bettermodel/" + ModelBridge.BUNDLED_MODEL + ".bbmodel"));
            if (Files.exists(marker) && Files.readString(marker).trim().equals(hash)) {
                return;
            }
        } catch (IOException | NoSuchAlgorithmException e) {
            plugin.getLogger().log(Level.WARNING, "Cannot check whether the resource pack is up to date", e);
            return;
        }
        ZipTask task = new ZipTask(itemsAdder, modelsReady, marker, hash);
        itemsAdder.onPackCompressed(task::compressed);
        task.runTaskTimer(plugin, 100L, 100L);
    }

    /** Polls every five seconds. */
    private final class ZipTask extends BukkitRunnable {

        private static final int MAX_WAIT = 60;        // five minutes for both plugins to load
        private static final int RETRY_AFTER = 18;     // ninety seconds before /iazip is asked for again
        private static final int MAX_ATTEMPTS = 5;

        private final ItemsAdderBridge itemsAdder;
        private final BooleanSupplier modelsReady;
        private final Path marker;
        private final String hash;
        private int waited;
        private int attempts;
        private int sinceCommand;
        private volatile boolean awaiting;
        private volatile boolean done;

        ZipTask(ItemsAdderBridge itemsAdder, BooleanSupplier modelsReady, Path marker, String hash) {
            this.itemsAdder = itemsAdder;
            this.modelsReady = modelsReady;
            this.marker = marker;
            this.hash = hash;
        }

        @Override
        public void run() {
            if (done || !Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
                cancel();
                return;
            }
            if (!itemsAdder.itemsLoaded() || !modelsReady.getAsBoolean()) {
                if (++waited > MAX_WAIT) {
                    giveUp();
                }
                return;
            }
            if (awaiting && ++sinceCommand < RETRY_AFTER) {
                return;
            }
            if (attempts++ >= MAX_ATTEMPTS) {
                giveUp();
                return;
            }
            awaiting = true;
            sinceCommand = 0;
            plugin.getLogger().info("Table art changed: rebuilding the ItemsAdder resource pack (/iazip).");
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "iazip");
        }

        /** ItemsAdder finished a pack; may be called off the main thread. */
        void compressed() {
            if (!awaiting || done) {
                return;
            }
            done = true;
            try {
                Files.createDirectories(marker.getParent());
                Files.writeString(marker, hash + "\n");
                plugin.getLogger().info("The resource pack now contains the roulette table.");
            } catch (IOException e) {
                plugin.getLogger().log(Level.WARNING, "Cannot remember that the pack was rebuilt", e);
            }
        }

        private void giveUp() {
            cancel();
            plugin.getLogger().warning("Could not rebuild the resource pack automatically; run /iazip to add the roulette table to it.");
        }
    }

    private Map<String, byte[]> bundle() throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (BufferedReader index = new BufferedReader(new InputStreamReader(open(BUNDLE + "index.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = index.readLine()) != null) {
                String name = line.trim();
                if (!name.isEmpty() && !name.contains("..")) {
                    files.put(name, read(BUNDLE + name));
                }
            }
        }
        return files;
    }

    private static String hash(Map<String, byte[]> files, byte[] extra) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            digest.update(file.getKey().getBytes(StandardCharsets.UTF_8));
            digest.update(file.getValue());
        }
        if (extra != null) {
            digest.update(extra);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private byte[] read(String resource) throws IOException {
        try (InputStream stream = open(resource)) {
            return stream.readAllBytes();
        }
    }

    private InputStream open(String resource) throws IOException {
        InputStream stream = plugin.getResource(resource);
        if (stream == null) {
            throw new IOException(resource + " is missing from the plugin jar");
        }
        return stream;
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }
}
