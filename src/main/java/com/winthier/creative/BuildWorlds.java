package com.winthier.creative;

import com.cavetale.core.event.minigame.MinigameMatchType;
import com.winthier.creative.sql.SQLWorld;
import com.winthier.creative.sql.SQLWorldTrust;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import static com.winthier.creative.sql.Database.sql;

/**
 * The manager for all BuildWorlds, stored in the plugin.
 *
 * Other plugins use the static methods in BuildWorld.
 */
@RequiredArgsConstructor
public final class BuildWorlds {
    private final CreativePlugin plugin;
    /** Lower case path to world. */
    private final Map<String, BuildWorld> pathMap = new HashMap<>();

    private static String toKey(final String path) {
        return path.toLowerCase(Locale.ROOT);
    }

    /**
     * Get an unmodifiable view of all worlds.
     */
    public Collection<BuildWorld> all() {
        return Collections.unmodifiableCollection(pathMap.values());
    }

    public void add(final BuildWorld buildWorld) {
        pathMap.put(toKey(buildWorld.getPath()), buildWorld);
    }

    public void remove(final BuildWorld buildWorld) {
        pathMap.remove(toKey(buildWorld.getPath()));
    }

    /**
     * Change the path of a world.  The caller must move the folder and
     * save the row.
     */
    public void move(final BuildWorld buildWorld, final String path) {
        remove(buildWorld);
        buildWorld.getRow().setPath(path);
        add(buildWorld);
    }

    public void loadKeepInMemoryWorlds() {
        for (BuildWorld buildWorld : pathMap.values()) {
            if (!buildWorld.isSet(BuildWorld.Flag.KEEP_IN_MEMORY)) continue;
            plugin.getLogger().info("Loading Keep In Memory world: " + buildWorld.getPath());
            buildWorld.loadWorld();
        }
    }

    public void unloadEmptyWorlds() {
        for (BuildWorld buildWorld : pathMap.values()) {
            unloadEmptyWorld(buildWorld.getWorld());
        }
    }

    public boolean unloadEmptyWorld(final World world) {
        if (world == null) return false;
        if (!world.getPlayers().isEmpty()) return false;
        world.save();
        if (!Bukkit.unloadWorld(world, true)) return false;
        plugin.getLogger().info("Unloaded world " + world.getName());
        return true;
    }

    public void load() {
        // Keep the old worlds if the database fails
        final List<SQLWorld> worldRows = sql().find(SQLWorld.class).findList();
        final List<SQLWorldTrust> trustRows = sql().find(SQLWorldTrust.class).findList();
        pathMap.clear();
        for (SQLWorld row : worldRows) {
            final BuildWorld old = getByPath(row.getPath());
            if (old != null) {
                plugin.getLogger().warning("[BuildWorlds] Paths differ only by case: " + old.getPath() + ", " + row.getPath());
            }
            add(new BuildWorld(row, List.of()));
        }
        for (SQLWorldTrust row : trustRows) {
            final BuildWorld world = getByPath(row.getWorld());
            if (world == null) {
                plugin.getLogger().warning("[BuildWorlds] WorldTrust without world: " + row);
                continue;
            }
            world.getTrusted().put(row.getPlayer(), row);
        }
    }

    public void reloadAsync(final String path, final Consumer<BuildWorld> callback) {
        sql().find(SQLWorld.class).eq("path", path).findUniqueAsync(worldRow -> {
                if (worldRow == null) {
                    // The world was removed or moved
                    final BuildWorld old = getByPath(path);
                    // Keep a world which was moved to the same path in another case
                    if (old != null && old.getPath().equals(path)) {
                        remove(old);
                        plugin.getLogger().info("World no longer exists: " + path);
                    } else {
                        plugin.getLogger().warning("[BuildWorlds] World not found: " + path);
                    }
                    return;
                }
                sql().find(SQLWorldTrust.class).eq("world", path).findListAsync(trustedList -> {
                        final BuildWorld buildWorld = new BuildWorld(worldRow, trustedList);
                        add(buildWorld);
                        callback.accept(buildWorld);
                    });
            });
    }

    /**
     * Find a world by its path, ignoring case.
     */
    public BuildWorld getByPath(final String path) {
        return path != null ? pathMap.get(toKey(path)) : null;
    }

    public BuildWorld getByWorld(final World world) {
        return world != null ? getByPath(world.getName()) : null;
    }

    public PlayerWorldList getPlayerWorldList(UUID uuid) {
        PlayerWorldList result = new PlayerWorldList();
        for (BuildWorld buildWorld : pathMap.values()) {
            Trust trust = buildWorld.getTrust(uuid);
            if (trust.isOwner()) {
                result.owner.add(buildWorld);
            } else if (trust.canBuild()) {
                result.build.add(buildWorld);
            } else if (trust.canVisit()) {
                result.visit.add(buildWorld);
            }
        }
        return result;
    }

    public List<String> completeNames(Player player, String arg) {
        List<String> result = new ArrayList<>();
        String argl = arg.toLowerCase();
        UUID uuid = player.getUniqueId();
        for (BuildWorld buildWorld : pathMap.values()) {
            String name = buildWorld.getName();
            if (name == null) name = buildWorld.getPath();
            if (buildWorld.getTrust(uuid).canVisit() && name.toLowerCase().contains(argl)) {
                result.add(buildWorld.getName());
            }
        }
        return result;
    }

    public List<BuildWorld> findOwnedWorlds(UUID owner) {
        final List<BuildWorld> result = new ArrayList<>();
        for (BuildWorld it : pathMap.values()) {
            if (!owner.equals(it.getOwner())) continue;
            result.add(it);
        }
        return result;
    }

    public List<BuildWorld> findMinigameWorlds(MinigameMatchType type, boolean requireConfirmation) {
        List<BuildWorld> result = new ArrayList<>();
        for (BuildWorld it : pathMap.values()) {
            if (it.getRow().parsePurpose() != BuildWorldPurpose.MINIGAME) continue;
            if (it.getRow().parseMinigame() != type) continue;
            if (requireConfirmation && !it.getRow().isPurposeConfirmed()) continue;
            result.add(it);
        }
        return result;
    }

    public List<BuildWorld> findPurposeWorlds(BuildWorldPurpose purpose, boolean requireConfirmation) {
        List<BuildWorld> result = new ArrayList<>();
        for (BuildWorld it : pathMap.values()) {
            if (it.getRow().parsePurpose() != purpose) continue;
            if (requireConfirmation && !it.getRow().isPurposeConfirmed()) continue;
            result.add(it);
        }
        return result;
    }
}
