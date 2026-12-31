package com.winthier.creative.chunkupdate;

import com.cavetale.core.struct.Vec2i;
import com.google.gson.JsonParseException;
import com.winthier.creative.BuildWorld;
import com.winthier.creative.CreativePlugin;
import com.winthier.creative.util.Json;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.logging.Level;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;

/**
 * Load and save every finished chunk which was last saved by an older
 * Minecraft version, one world at a time.
 *
 * Chunks saved before 26.4 are set back to an earlier generation
 * status when they are first loaded, and do not list their signs and
 * chests until they tick.  Minigames load a fresh copy of the map for
 * every match, so this repeats until the original is updated.
 *
 * The region files tell what is left to do, so an interrupted world
 * resumes where it stopped.  Finished worlds and the current run are
 * remembered in a file, so finished worlds need not be scanned again,
 * and the run continues after a restart.
 */
@RequiredArgsConstructor
public final class ChunkUpdater {
    private static final String SAVE_FILE = "chunkupdate.json";
    public static final int MAX_SPEED = 256;
    /** In milliseconds. A tick may take 50. Only matters while players are online. */
    private static final double MAX_TICK_TIME = 40.0;
    private static final int LOG_INTERVAL = 20 * 10;
    private static final int MAX_LOGGED_CHUNKS = 100;
    private final CreativePlugin plugin;
    private BukkitTask task;
    private SaveFile saveFile = new SaveFile();
    private boolean stopping;
    private int ticks;
    // Current world
    private World world;
    private boolean loadedByUs;
    private boolean scanning;
    private final Deque<Vec2i> chunks = new ArrayDeque<>();
    private int chunkCount;
    private int loading;

    static final class SaveFile {
        private int dataVersion;
        /** How many chunks may load at the same time. */
        private int speed = 32;
        private Set<String> finished = new TreeSet<>();
        private Run run = new Run();
    }

    /** The current or most recent run. */
    static final class Run {
        /** Continue after a restart. */
        private boolean active;
        /** The current world. If this is still set after a restart, the server crashed. */
        private String path;
        private List<String> worlds = new ArrayList<>();
        private Set<String> postponed = new HashSet<>();
        private List<String> problems = new ArrayList<>();
        private int worldCount;
        private int finishedWorldCount;
        private int updatedChunkCount;
    }

    /**
     * Load the save file and continue the previous run if the server
     * was restarted.
     */
    public void enable() {
        loadSaveFile();
        final Run run = saveFile.run;
        if (!run.active) return;
        if (run.path != null) {
            // Do not crash again
            problem("Server crashed during the update. Skipped");
            run.path = null;
            save();
        }
        log("Resuming with " + run.worlds.size() + " of " + run.worldCount + " worlds");
        startTask();
    }

    public boolean isRunning() {
        return task != null;
    }

    /**
     * Start updating.
     * @param paths the world paths
     * @param force true to scan worlds again which are known to be
     *   finished
     * @return the number of worlds to check
     */
    public int start(final List<String> paths, final boolean force) {
        if (isRunning()) throw new IllegalStateException("Already running");
        loadSaveFile();
        final Run run = new Run();
        for (String it : paths) {
            if (force || !saveFile.finished.contains(it)) run.worlds.add(it);
        }
        if (run.worlds.isEmpty()) return 0;
        run.active = true;
        run.worldCount = run.worlds.size();
        saveFile.run = run;
        save();
        log("Checking " + run.worldCount + " worlds");
        startTask();
        return run.worldCount;
    }

    private void startTask() {
        stopping = false;
        ticks = 0;
        world = null;
        scanning = false;
        chunks.clear();
        chunkCount = 0;
        loading = 0;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public int getSpeed() {
        return saveFile.speed;
    }

    public void setSpeed(final int speed) {
        saveFile.speed = speed;
        save();
    }

    /**
     * Finish the chunks which are already loading, save the current
     * world, then stop.
     */
    public void stop() {
        stopping = true;
        saveFile.run.active = false;
        save();
    }

    /**
     * Stop right away, and continue after the restart.  Creative saves
     * and unloads its worlds.
     */
    public void disable() {
        if (task == null) return;
        task.cancel();
        task = null;
        final Run run = saveFile.run;
        if (run.path != null) {
            run.worlds.addFirst(run.path);
            run.path = null;
        }
        save();
    }

    public List<String> getStatus() {
        final Run run = saveFile.run;
        final List<String> result = new ArrayList<>();
        if (isRunning()) {
            result.add((stopping ? "Stopping. " : "Running. ") + run.worlds.size() + " of " + run.worldCount + " worlds waiting. Speed " + getSpeed());
            if (scanning) {
                result.add("Scanning " + run.path);
            } else if (run.path != null) {
                result.add("Updating " + run.path + ": " + (chunkCount - chunks.size() - loading) + "/" + chunkCount + " chunks");
            }
            if (isLagging()) result.add("Waiting for the server to catch up");
        } else {
            result.add("Not running");
        }
        result.add(summary());
        for (String problem : run.problems) {
            result.add("Problem: " + problem);
        }
        return result;
    }

    private String summary() {
        final Run run = saveFile.run;
        return "Finished " + run.finishedWorldCount + "/" + run.worldCount + " worlds, updated "
            + run.updatedChunkCount + " chunks, " + run.problems.size() + " problems";
    }

    private void tick() {
        ticks += 1;
        if (scanning) return;
        if (saveFile.run.path == null) {
            nextWorld();
            return;
        }
        if (Bukkit.getWorld(saveFile.run.path) != world) {
            problem("World was unloaded by something else");
            closeWorld();
            return;
        }
        if (ticks % LOG_INTERVAL == 0) {
            log(saveFile.run.path + ": " + (chunkCount - chunks.size() - loading) + "/" + chunkCount + " chunks");
        }
        if (stopping) chunks.clear();
        while (!chunks.isEmpty() && loading < saveFile.speed && !isLagging()) {
            loadChunk(chunks.removeFirst());
        }
        if (chunks.isEmpty() && loading == 0) finishWorld();
    }

    private static boolean isLagging() {
        return !Bukkit.getOnlinePlayers().isEmpty() && Bukkit.getAverageTickTime() > MAX_TICK_TIME;
    }

    private void nextWorld() {
        final Run run = saveFile.run;
        if (stopping || run.worlds.isEmpty()) {
            task.cancel();
            task = null;
            run.active = false;
            save();
            log((stopping ? "Stopped. " : "Done! ") + summary());
            for (String problem : run.problems) {
                plugin.getLogger().warning("[ChunkUpdater] " + problem);
            }
            return;
        }
        run.path = run.worlds.removeFirst();
        save();
        final BuildWorld buildWorld = plugin.getBuildWorlds().getByPath(run.path);
        if (buildWorld == null || !buildWorld.getWorldFolder().isDirectory()) {
            problem("World not found");
            closeWorld();
            return;
        }
        world = buildWorld.getWorld();
        if (world != null && !world.getPlayers().isEmpty()) {
            // Try again once all other worlds are done
            if (run.postponed.add(run.path)) {
                run.worlds.addLast(run.path);
            } else {
                problem("Players are in this world");
            }
            closeWorld();
            return;
        }
        // The scan reads the files
        if (world != null) world.save(true);
        scan(buildWorld.getWorldFolder(), this::updateWorld);
    }

    private void scan(final File folder, final Consumer<WorldScan> callback) {
        scanning = true;
        final int dataVersion = saveFile.dataVersion;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                final WorldScan scan = WorldScan.of(folder, dataVersion);
                if (!plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                        if (!isRunning()) return;
                        scanning = false;
                        callback.accept(scan);
                    });
            });
    }

    private void updateWorld(final WorldScan scan) {
        if (!scan.errors().isEmpty()) {
            // Minecraft would replace damaged chunks with new ones, even if only their neighbors are loaded
            reportErrors(scan);
            closeWorld();
            return;
        }
        if (scan.outdated().isEmpty() || stopping) {
            onFinalScan(scan);
            return;
        }
        final BuildWorld buildWorld = plugin.getBuildWorlds().getByPath(saveFile.run.path);
        world = buildWorld != null ? buildWorld.getWorld() : null;
        loadedByUs = world == null;
        if (loadedByUs && buildWorld != null) {
            try {
                world = buildWorld.loadWorld();
            } catch (RuntimeException re) {
                plugin.getLogger().log(Level.SEVERE, "[ChunkUpdater] Loading " + saveFile.run.path, re);
            }
        }
        if (world == null) {
            problem("Could not load world");
            closeWorld();
            return;
        }
        // Creative unloads worlds when the last player leaves
        buildWorld.setKeepInMemory(true);
        chunks.addAll(scan.outdated());
        chunkCount = chunks.size();
        log(saveFile.run.path + ": Updating " + chunkCount + " chunks, " + saveFile.run.worlds.size() + " worlds waiting");
    }

    private void loadChunk(final Vec2i vec) {
        loading += 1;
        final World theWorld = world;
        // Do not turn off generation, or outdated chunks will not load.
        theWorld.getChunkAtAsync(vec.x, vec.z, true).whenComplete((final Chunk chunk, final Throwable error) -> {
                if (theWorld != world) return;
                loading -= 1;
                if (error != null) {
                    plugin.getLogger().log(Level.SEVERE, "[ChunkUpdater] " + saveFile.run.path + ": Chunk " + vec.x + " " + vec.z, error);
                }
            });
    }

    /**
     * All chunks are loaded.  Save them, then verify the files.
     */
    private void finishWorld() {
        final File folder = world.getWorldFolder();
        world.save(true);
        if (loadedByUs) plugin.getBuildWorlds().unloadEmptyWorld(world);
        scan(folder, this::onFinalScan);
    }

    private void onFinalScan(final WorldScan scan) {
        final int remaining = scan.outdated().size();
        if (chunkCount > 0) saveFile.run.updatedChunkCount += Math.max(0, chunkCount - remaining);
        if (!scan.errors().isEmpty()) {
            reportErrors(scan);
        } else if (remaining > 0) {
            if (!stopping) reportRemaining(scan);
        } else {
            saveFile.run.finishedWorldCount += 1;
            saveFile.finished.add(saveFile.run.path);
        }
        closeWorld();
    }

    private void reportErrors(final WorldScan scan) {
        for (String error : scan.errors()) {
            plugin.getLogger().warning("[ChunkUpdater] " + saveFile.run.path + ": " + error);
        }
        problem(scan.errors().size() + " chunks or files could not be read. See console");
    }

    private void reportRemaining(final WorldScan scan) {
        final List<Vec2i> remaining = scan.outdated();
        final List<String> coordinates = new ArrayList<>();
        for (Vec2i vec : remaining.subList(0, Math.min(remaining.size(), MAX_LOGGED_CHUNKS))) {
            coordinates.add(vec.x + "," + vec.z);
        }
        if (remaining.size() > MAX_LOGGED_CHUNKS) coordinates.add("...");
        plugin.getLogger().warning("[ChunkUpdater] " + saveFile.run.path + ": Chunks not updated: " + String.join(" ", coordinates));
        problem(remaining.size() + " chunks could not be updated. See console");
    }

    private void closeWorld() {
        final BuildWorld buildWorld = plugin.getBuildWorlds().getByPath(saveFile.run.path);
        if (buildWorld != null) buildWorld.setKeepInMemory(false);
        saveFile.run.path = null;
        save();
        world = null;
        chunks.clear();
        chunkCount = 0;
        loading = 0;
    }

    /**
     * Finished worlds are only valid for one Minecraft version.
     */
    private void loadSaveFile() {
        final int dataVersion = Bukkit.getUnsafe().getDataVersion();
        SaveFile loaded = null;
        try {
            loaded = Json.load(new File(plugin.getDataFolder(), SAVE_FILE), SaveFile.class);
        } catch (IllegalStateException | JsonParseException e) {
            plugin.getLogger().log(Level.SEVERE, "[ChunkUpdater] Loading " + SAVE_FILE, e);
        }
        if (loaded == null || loaded.dataVersion != dataVersion) {
            loaded = new SaveFile();
            loaded.dataVersion = dataVersion;
        }
        saveFile = loaded;
    }

    /**
     * Replace the file in one step so a crash cannot leave half of it.
     */
    private void save() {
        final File file = new File(plugin.getDataFolder(), SAVE_FILE);
        final File tmp = new File(plugin.getDataFolder(), SAVE_FILE + ".tmp");
        try {
            Json.save(tmp, saveFile, true);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IllegalStateException | IOException e) {
            plugin.getLogger().log(Level.SEVERE, "[ChunkUpdater] Saving " + SAVE_FILE, e);
        }
    }

    private void problem(final String message) {
        saveFile.run.problems.add(saveFile.run.path + ": " + message);
    }

    private void log(final String message) {
        plugin.getLogger().info("[ChunkUpdater] " + message);
    }
}
