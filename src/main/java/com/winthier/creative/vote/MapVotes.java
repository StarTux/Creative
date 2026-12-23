package com.winthier.creative.vote;

import com.cavetale.core.event.hud.PlayerHudEvent;
import com.cavetale.core.event.hud.PlayerHudPriority;
import com.cavetale.core.event.minigame.MinigameMatchType;
import com.winthier.creative.BuildWorld;
import com.winthier.creative.file.Files;
import java.io.File;
import java.util.EnumMap;
import java.util.Map;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import static com.winthier.creative.CreativePlugin.plugin;

/**
 * Manager class for Map Voting.
 * Initialized in CreativePlugin.
 */
@Getter
public final class MapVotes implements Listener {
    private final Map<MinigameMatchType, MapVote> minigameVoteMap = new EnumMap<>(MinigameMatchType.class);
    private MapVoteCommand mapVoteCommand;

    public void enable() {
        mapVoteCommand = new MapVoteCommand(plugin());
        mapVoteCommand.enable();
        for (File file : BuildWorld.getWorldsFolder().listFiles()) {
            if (file.getName().startsWith(BuildWorld.LOCAL_COPY_PREFIX)) {
                Files.deleteFileStructure(file);
            }
        }
        Bukkit.getPluginManager().registerEvents(this, plugin());
    }

    public void disable() {
        for (MapVote it : minigameVoteMap.values()) {
            it.cancel();
        }
        minigameVoteMap.clear();
    }

    public static MapVotes mapVotes() {
        return plugin().getMapVotes();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onPlayerJoin(final PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        // Votes starting after this join already announce themselves to the lobby.
        for (final MapVote mapVote : minigameVoteMap.values()) {
            if (!mapVote.isVoteActive()) continue;
            if (!player.getWorld().equals(mapVote.getLobbyWorld())) continue;
            Bukkit.getScheduler().runTaskLater(plugin(), () -> {
                    if (!player.isOnline() || !mapVote.isVoteActive()) return;
                    if (!player.getWorld().equals(mapVote.getLobbyWorld())) return;
                    mapVote.remindToVote(player);
                }, 20L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    private void onPlayerHud(PlayerHudEvent event) {
        final Player player = event.getPlayer();
        for (MapVote mapVote : minigameVoteMap.values()) {
            if (!mapVote.isVoteActive()) continue;
            if (!player.getWorld().equals(mapVote.getLobbyWorld())) continue;
            event.bossbar(PlayerHudPriority.HIGH, mapVote.getBossBar());
        }
    }
}
