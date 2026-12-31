package com.winthier.creative;

import com.cavetale.core.event.minigame.MinigameMatchType;
import com.winthier.creative.sql.SQLWorld;
import com.winthier.creative.sql.SQLWorldTrust;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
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
    private final List<BuildWorld> buildWorlds = new ArrayList<>();

    /**
     * Get an unmodifiable view of all worlds.
     */
    public Collection<BuildWorld> all() {
        return Collections.unmodifiableCollection(buildWorlds);
    }

    public void add(final BuildWorld buildWorld) {
        buildWorlds.add(buildWorld);
    }

    public void remove(final BuildWorld buildWorld) {
        buildWorlds.remove(buildWorld);
    }

    /**
     * Change the path of a world.  The caller must move the folder and
     * save the row.
     */
    public void move(final BuildWorld buildWorld, final String path) {
        buildWorld.getRow().setPath(path);
    }

    public void loadKeepInMemoryWorlds() {
        for (BuildWorld buildWorld : buildWorlds) {
            if (!buildWorld.isSet(BuildWorld.Flag.KEEP_IN_MEMORY)) continue;
            plugin.getLogger().info("Loading Keep In Memory world: " + buildWorld.getPath());
            buildWorld.loadWorld();
        }
    }

    public void unloadEmptyWorlds() {
        for (BuildWorld buildWorld : buildWorlds) {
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
        Map<String, BuildWorld> worlds = new HashMap<>();
        for (SQLWorld row : sql().find(SQLWorld.class).findList()) {
            worlds.put(row.getPath(), new BuildWorld(row, List.of()));
        }
        for (SQLWorldTrust row : sql().find(SQLWorldTrust.class).findList()) {
            BuildWorld world = worlds.get(row.getWorld());
            if (world == null) {
                plugin.getLogger().warning("[BuildWorlds] WorldTrust without world: " + row);
                continue;
            }
            world.getTrusted().put(row.getPlayer(), row);
        }
        buildWorlds.clear();
        buildWorlds.addAll(worlds.values());
    }

    public void reloadAsync(final String path, Consumer<BuildWorld> callback) {
        sql().find(SQLWorld.class).eq("path", path).findUniqueAsync(worldRow -> {
                if (worldRow == null) {
                    // The world was removed or moved
                    if (buildWorlds.removeIf(it -> path.equals(it.getPath()))) {
                        plugin.getLogger().info("World no longer exists: " + path);
                    } else {
                        plugin.getLogger().warning("[BuildWorlds] World not found: " + path);
                    }
                    return;
                }
                sql().find(SQLWorldTrust.class).eq("world", path).findListAsync(trustedList -> {
                        // The database may ignore case, so the paths can differ
                        buildWorlds.removeIf(it -> path.equals(it.getPath()) || worldRow.getPath().equals(it.getPath()));
                        final BuildWorld buildWorld = new BuildWorld(worldRow, trustedList);
                        buildWorlds.add(buildWorld);
                        callback.accept(buildWorld);
                    });
            });
    }

    public BuildWorld getByPath(String path) {
        for (BuildWorld buildWorld : buildWorlds) {
            if (path.equals(buildWorld.getPath())) {
                return buildWorld;
            }
        }
        return null;
    }

    public BuildWorld getByPathIgnoreCase(String path) {
        for (BuildWorld buildWorld : buildWorlds) {
            if (path.equalsIgnoreCase(buildWorld.getPath())) {
                return buildWorld;
            }
        }
        return null;
    }

    public BuildWorld getByWorld(World world) {
        if (world == null) return null;
        return getByPath(world.getName());
    }

    public PlayerWorldList getPlayerWorldList(UUID uuid) {
        PlayerWorldList result = new PlayerWorldList();
        for (BuildWorld buildWorld : buildWorlds) {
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
        for (BuildWorld buildWorld : buildWorlds) {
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
        for (BuildWorld it : buildWorlds) {
            if (!owner.equals(it.getOwner())) continue;
            result.add(it);
        }
        return result;
    }

    public List<BuildWorld> findMinigameWorlds(MinigameMatchType type, boolean requireConfirmation) {
        List<BuildWorld> result = new ArrayList<>();
        for (BuildWorld it : buildWorlds) {
            if (it.getRow().parsePurpose() != BuildWorldPurpose.MINIGAME) continue;
            if (it.getRow().parseMinigame() != type) continue;
            if (requireConfirmation && !it.getRow().isPurposeConfirmed()) continue;
            result.add(it);
        }
        return result;
    }

    public List<BuildWorld> findPurposeWorlds(BuildWorldPurpose purpose, boolean requireConfirmation) {
        List<BuildWorld> result = new ArrayList<>();
        for (BuildWorld it : buildWorlds) {
            if (it.getRow().parsePurpose() != purpose) continue;
            if (requireConfirmation && !it.getRow().isPurposeConfirmed()) continue;
            result.add(it);
        }
        return result;
    }
}
