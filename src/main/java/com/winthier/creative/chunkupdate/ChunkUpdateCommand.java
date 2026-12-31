package com.winthier.creative.chunkupdate;

import com.cavetale.core.command.CommandArgCompleter;
import com.cavetale.core.command.CommandNode;
import com.cavetale.core.command.CommandWarn;
import com.winthier.creative.BuildWorld;
import com.winthier.creative.BuildWorldPurpose;
import com.winthier.creative.CreativePlugin;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.bukkit.command.CommandSender;
import static com.cavetale.core.command.CommandArgCompleter.supplyList;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

@RequiredArgsConstructor
public final class ChunkUpdateCommand {
    private static final String ALL = "all";
    private final CreativePlugin plugin;
    private final CommandNode parentNode;

    public void enable() {
        parentNode.addChild("start").arguments("[all|<world>]")
            .description("Update minigame worlds, all worlds, or one world")
            .completers(supplyList(this::completeStart))
            .senderCaller(this::start);
        parentNode.addChild("stop").denyTabCompletion()
            .description("Stop updating")
            .senderCaller(this::stop);
        parentNode.addChild("speed").arguments("<chunks>")
            .description("Set how many chunks load at the same time")
            .completers(CommandArgCompleter.integer(i -> i >= 1 && i <= ChunkUpdater.MAX_SPEED))
            .senderCaller(this::speed);
        parentNode.addChild("status").denyTabCompletion()
            .description("Show progress and problems")
            .senderCaller(this::status);
    }

    private List<String> completeStart() {
        final List<String> result = new ArrayList<>();
        result.add(ALL);
        for (BuildWorld buildWorld : plugin.getBuildWorlds().all()) {
            result.add(buildWorld.getPath());
        }
        return result;
    }

    private boolean start(final CommandSender sender, final String[] args) {
        if (args.length > 1) return false;
        if (!plugin.isCreativeServer()) throw new CommandWarn("Not the creative server");
        if (plugin.getChunkUpdater().isRunning()) throw new CommandWarn("Already running");
        final boolean oneWorld = args.length == 1 && !args[0].equals(ALL);
        final List<String> paths = new ArrayList<>();
        if (oneWorld) {
            final BuildWorld buildWorld = plugin.getBuildWorlds().getByPath(args[0]);
            if (buildWorld == null) throw new CommandWarn("World not found: " + args[0]);
            paths.add(buildWorld.getPath());
        } else {
            for (BuildWorld buildWorld : plugin.getBuildWorlds().all()) {
                if (args.length == 0 && buildWorld.getRow().parsePurpose() != BuildWorldPurpose.MINIGAME) continue;
                paths.add(buildWorld.getPath());
            }
        }
        paths.sort(String.CASE_INSENSITIVE_ORDER);
        final int count = plugin.getChunkUpdater().start(paths, oneWorld);
        sender.sendMessage(
            count == 0
            ? text("All " + paths.size() + " worlds are already up to date", GREEN)
            : text("Checking " + count + " of " + paths.size() + " worlds. See console...", YELLOW)
        );
        return true;
    }

    private void stop(final CommandSender sender) {
        if (!plugin.getChunkUpdater().isRunning()) throw new CommandWarn("Not running");
        plugin.getChunkUpdater().stop();
        sender.sendMessage(text("Stopping after the current chunks", YELLOW));
    }

    private boolean speed(final CommandSender sender, final String[] args) {
        if (args.length != 1) return false;
        if (!plugin.isCreativeServer()) throw new CommandWarn("Not the creative server");
        final int speed = CommandArgCompleter.requireInt(args[0], i -> i >= 1 && i <= ChunkUpdater.MAX_SPEED);
        plugin.getChunkUpdater().setSpeed(speed);
        sender.sendMessage(text("Loading up to " + speed + " chunks at the same time", YELLOW));
        return true;
    }

    private void status(final CommandSender sender) {
        for (String line : plugin.getChunkUpdater().getStatus()) {
            sender.sendMessage(text(line, YELLOW));
        }
    }
}
