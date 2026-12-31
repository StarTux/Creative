package com.winthier.creative;

import com.cavetale.core.connect.NetworkServer;
import com.winthier.creative.chunkupdate.ChunkUpdater;
import com.winthier.creative.review.MapReviews;
import com.winthier.creative.sql.Database;
import com.winthier.creative.vote.MapVotes;
import java.io.File;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Getter
public final class CreativePlugin extends JavaPlugin {
    private static CreativePlugin instance = null;
    private final Database database = new Database();
    private final BuildWorlds buildWorlds = new BuildWorlds(this);
    private final Map<String, PlotWorld> plotWorlds = new LinkedHashMap<>();
    private final Permission permission = new Permission(this);
    private final Set<UUID> ignores = new HashSet<>();
    private WorldEditListener worldEditListener = new WorldEditListener(this);
    private final Random random = ThreadLocalRandom.current();
    private final CoreWorlds coreWorlds = new CoreWorlds(this);
    private final MapVotes mapVotes = new MapVotes();
    private final MapReviews mapReviews = new MapReviews();
    private final ChunkUpdater chunkUpdater = new ChunkUpdater(this);
    // Commands
    private final AdminCommand adminCommand = new AdminCommand(this);
    private final CreativeCommand creativeCommand = new CreativeCommand(this);
    private final CTPCommand ctpCommand = new CTPCommand(this);
    private final KitCommand kitCommand = new KitCommand(this);
    private boolean isCreativeServer;

    public CreativePlugin() {
        instance = this;
    }

    @Override
    public void onEnable() {
        this.isCreativeServer = NetworkServer.CREATIVE.isThisServer();
        database.enable();
        adminCommand.enable();
        creativeCommand.enable();
        ctpCommand.enable();
        kitCommand.enable();
        buildWorlds.load();
        if (isCreativeServer()) {
            coreWorlds.register();
            saveResource("permissions.yml", false);
            for (Player player: getServer().getOnlinePlayers()) {
                permission.updatePermissions(player);
            }
            getServer().getPluginManager().registerEvents(new CreativeListener(this), this);
            if (Bukkit.getPluginManager().isPluginEnabled("Shutdown")) {
                Bukkit.getPluginManager().registerEvents(new ShutdownListener(this), this);
            }
            loadPlotWorlds();
            worldEditListener.enable();
            buildWorlds.loadKeepInMemoryWorlds();
        }
        mapVotes.enable();
        mapReviews.enable();
        getLogger().info(isCreativeServer
                         ? "This is the Creative server"
                         : "This is NOT the Creative server");
        new ConnectListener().enable();
        if (isCreativeServer) chunkUpdater.enable();
    }

    @Override
    public void onDisable() {
        chunkUpdater.disable();
        if (isCreativeServer()) {
            worldEditListener.disable();
            for (Player player: getServer().getOnlinePlayers()) {
                permission.resetPermissions(player);
            }
            buildWorlds.unloadEmptyWorlds();
            coreWorlds.unregister();
        }
        mapVotes.disable();
        mapReviews.disable();
    }

    public void reloadAllConfigs() {
        buildWorlds.load();
        reloadConfig();
        if (isCreativeServer) {
            permission.reload();
            loadPlotWorlds();
        }
    }

    public boolean toggleIgnore(Player player) {
        UUID uuid = player.getUniqueId();
        if (ignores.remove(uuid)) {
            return false;
        } else {
            ignores.add(uuid);
            return true;
        }
    }

    public boolean doesIgnore(Player player) {
        UUID uuid = player.getUniqueId();
        return ignores.contains(uuid);
    }

    public boolean doesIgnore(UUID uuid) {
        return ignores.contains(uuid);
    }

    public void loadPlotWorlds() {
        plotWorlds.clear();
        File dir = new File(getDataFolder(), "plots");
        if (!dir.exists()) return;
        for (File file : dir.listFiles()) {
            String name = file.getName();
            if (!name.endsWith(".yml")) continue;
            name = name.substring(0, name.length() - 4);
            ConfigurationSection cnf = YamlConfiguration.loadConfiguration(file);
            PlotWorld plotWorld = new PlotWorld(name);
            plotWorld.load(cnf);
            plotWorlds.put(name, plotWorld);
        }
    }

    public boolean isPlotWorld(World world) {
        return plotWorlds.containsKey(world.getName());
    }

    public boolean canBuildInPlot(Player player, Block block) {
        PlotWorld plotWorld = plotWorlds.get(block.getWorld().getName());
        if (plotWorld == null) return false;
        return plotWorld.canBuild(player, block);
    }

    public PlotWorld getPlotWorld(World world) {
        return plotWorlds.get(world.getName());
    }

    public static CreativePlugin plugin() {
        return instance;
    }

    public boolean isCreativeServer() {
        return isCreativeServer;
    }
}
