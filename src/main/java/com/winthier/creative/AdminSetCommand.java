package com.winthier.creative;

import com.cavetale.core.command.CommandArgCompleter;
import com.cavetale.core.command.CommandContext;
import com.cavetale.core.command.CommandNode;
import com.cavetale.core.command.CommandWarn;
import com.cavetale.core.event.minigame.MinigameMatchType;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.winthier.creative.sql.SQLWorld;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import static com.winthier.creative.CreativePlugin.plugin;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.Component.textOfChildren;
import static net.kyori.adventure.text.format.NamedTextColor.*;

/**
 * Change the fields of a world which do not have their own command.
 */
@RequiredArgsConstructor
public final class AdminSetCommand {
    /** Clears a field. */
    private static final String NULL = "null";
    private static final int MAX_LENGTH = 255;
    private static final String FLAT_SETTINGS = "{\"layers\":["
        + "{\"block\":\"minecraft:bedrock\",\"height\":1},"
        + "{\"block\":\"minecraft:dirt\",\"height\":2},"
        + "{\"block\":\"minecraft:grass_block\",\"height\":1}],"
        + "\"biome\":\"minecraft:plains\"}";
    private final CreativePlugin plugin;
    private final CommandNode node;

    /** When a change of a field becomes visible. */
    private enum Effect {
        NOW,
        /** When the world loads. */
        LOAD,
        /** When the world loads for the first time. Minecraft then stores the value in the world folder. */
        FIRST_LOAD;
    }

    @RequiredArgsConstructor
    private enum Field {
        NAME("name", false, Effect.NOW, SQLWorld::getName) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                if (value == null) throw new CommandWarn("A world needs a name");
                row.setName(requireLength(value));
            }
        },
        DESCRIPTION("description", true, Effect.NOW, SQLWorld::getDescription) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                row.setDescription(requireLength(value));
            }
        },
        GENERATOR("generator", true, Effect.LOAD, SQLWorld::getGenerator) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                requireLength(value);
                // This tells the sender what is wrong
                if (value != null && WorldCreator.getGeneratorForName(row.getPath(), value, sender) == null) {
                    throw new CommandWarn("Not a generator: " + value);
                }
                row.setGenerator(value);
            }

            @Override Collection<String> suggest(final BuildWorld buildWorld) {
                return generatorNames(buildWorld.getPath());
            }
        },
        GENERATOR_SETTINGS("generatorSettings", true, Effect.FIRST_LOAD, SQLWorld::getGeneratorSettings) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                if (value != null && !isJsonObject(value)) {
                    throw new CommandWarn("JSON object expected: " + value);
                }
                row.setGeneratorSettings(value);
            }

            @Override Collection<String> suggest(final BuildWorld buildWorld) {
                final Set<String> result = new LinkedHashSet<>();
                result.add(FLAT_SETTINGS);
                for (String it : usedValues(SQLWorld::getGeneratorSettings)) {
                    if (isJsonObject(it)) result.add(it);
                }
                return result;
            }
        },
        GENERATE_STRUCTURES("generateStructures", false, Effect.FIRST_LOAD, row -> "" + row.isGenerateStructures()) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                row.setGenerateStructures(CommandArgCompleter.requireBoolean("" + value));
            }

            @Override Collection<String> suggest(final BuildWorld buildWorld) {
                return List.of("true", "false");
            }
        },
        SEED("seed", true, Effect.FIRST_LOAD, row -> row.getSeed() != null ? "" + row.getSeed() : null) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                row.setSeed(value != null ? parseSeed(value) : null);
            }

            @Override Collection<String> suggest(final BuildWorld buildWorld) {
                final World world = buildWorld.getWorld();
                return world != null
                    ? List.of("" + world.getSeed(), "0")
                    : List.of("0");
            }
        },
        WORLD_TYPE("worldType", true, Effect.FIRST_LOAD, SQLWorld::getWorldType) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                row.setWorldType(value != null
                                 ? lower(CommandArgCompleter.requireEnum(WorldType.class, value))
                                 : null);
            }

            @Override Collection<String> suggest(final BuildWorld buildWorld) {
                return lowerNames(WorldType.values());
            }
        },
        ENVIRONMENT("environment", true, Effect.LOAD, SQLWorld::getEnvironment) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                final World.Environment environment = value != null
                    ? CommandArgCompleter.requireEnum(World.Environment.class, value)
                    : null;
                if (environment == World.Environment.CUSTOM) throw new CommandWarn("Not supported: " + value);
                row.setEnvironment(environment != null ? lower(environment) : null);
            }

            @Override Collection<String> suggest(final BuildWorld buildWorld) {
                final List<String> result = lowerNames(World.Environment.values());
                result.remove(lower(World.Environment.CUSTOM));
                return result;
            }
        },
        PURPOSE_TYPE("purposeType", true, Effect.NOW, SQLWorld::getPurposeType) {
            @Override void set(final CommandSender sender, final SQLWorld row, final String value) {
                if (value != null && row.parsePurpose() == BuildWorldPurpose.MINIGAME) {
                    row.setPurposeType(lower(CommandArgCompleter.requireEnum(MinigameMatchType.class, value)));
                } else {
                    row.setPurposeType(requireLength(value));
                }
            }

            @Override Collection<String> suggest(final BuildWorld buildWorld) {
                final BuildWorldPurpose purpose = buildWorld.getRow().parsePurpose();
                return purpose == BuildWorldPurpose.MINIGAME
                    ? lowerNames(MinigameMatchType.values())
                    : usedValues(row -> row.parsePurpose() == purpose ? row.getPurposeType() : null);
            }
        };

        /** Same as in SQLWorld. */
        private final String key;
        private final boolean nullable;
        private final Effect effect;
        private final Function<SQLWorld, String> getter;

        /**
         * Parse the value and update the row.
         * @param value the value or null to clear the field
         * @throws CommandWarn if the value is invalid
         */
        abstract void set(CommandSender sender, SQLWorld row, String value);

        Collection<String> suggest(final BuildWorld buildWorld) {
            return List.of();
        }

        static Field require(final String arg) {
            for (Field field : values()) {
                if (field.key.equalsIgnoreCase(arg)) return field;
            }
            throw new CommandWarn("Unknown field: " + arg);
        }
    }

    public void enable() {
        node.arguments("<world> <field> [value|null]")
            .description("Show or change a world field")
            .completer(this::complete)
            .senderCaller(this::set);
    }

    private List<String> complete(final CommandContext context, final CommandNode theNode, final String[] args) {
        if (args.length == 1) return AdminCommand.completeWorldPaths(context, theNode, args[0]);
        final Set<String> values = new LinkedHashSet<>();
        if (args.length == 2) {
            for (Field field : Field.values()) {
                values.add(field.key);
            }
        } else if (args.length == 3) {
            final BuildWorld buildWorld = plugin.getBuildWorldByPath(args[0]);
            if (buildWorld == null) return List.of();
            final Field field;
            try {
                field = Field.require(args[1]);
            } catch (CommandWarn warn) {
                return List.of();
            }
            // The current value comes first so it can be edited
            final String current = field.getter.apply(buildWorld.getRow());
            if (current != null && !current.isEmpty()) values.add(current);
            values.addAll(field.suggest(buildWorld));
            if (field.nullable) values.add(NULL);
        }
        final String lower = args[args.length - 1].toLowerCase();
        final List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value.toLowerCase().contains(lower)) result.add(value);
        }
        return result;
    }

    private boolean set(final CommandSender sender, final String[] args) {
        if (args.length < 2) return false;
        if (!plugin.isCreativeServer()) throw new CommandWarn("Must be on creative");
        final BuildWorld buildWorld = plugin.getBuildWorldByPath(args[0]);
        if (buildWorld == null) throw new CommandWarn("World not found: " + args[0]);
        final Field field = Field.require(args[1]);
        final SQLWorld row = buildWorld.getRow();
        final String oldValue = field.getter.apply(row);
        if (args.length == 2) {
            sender.sendMessage(
                textOfChildren(
                    text(buildWorld.getPath() + " " + field.key + " ", GRAY),
                    text("" + oldValue, YELLOW)
                ).insertion("" + oldValue)
            );
            return true;
        }
        final String input = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        field.set(sender, row, input.equals(NULL) ? null : input);
        final String newValue = field.getter.apply(row);
        buildWorld.saveAsync(field.key, () -> {
                sender.sendMessage(text(buildWorld.getPath() + ": " + field.key + " changed from " + oldValue + " to " + newValue, YELLOW));
                sendEffect(sender, buildWorld, field);
            });
        return true;
    }

    private static void sendEffect(final CommandSender sender, final BuildWorld buildWorld, final Field field) {
        if (field.effect == Effect.NOW) return;
        if (field.effect == Effect.FIRST_LOAD && new File(buildWorld.getWorldFolder(), "data/minecraft/world_gen_settings.dat").exists()) {
            sender.sendMessage(text("This world already has its own copy of this setting, in data/minecraft/world_gen_settings.dat."
                                    + " The change has no effect while that file exists", RED));
        } else if (buildWorld.getWorld() != null) {
            sender.sendMessage(text("The world is loaded. Unload it for the change to take effect", GOLD));
        }
    }

    private static String requireLength(final String value) {
        if (value != null && value.length() > MAX_LENGTH) {
            throw new CommandWarn("Too long: " + value.length() + "/" + MAX_LENGTH);
        }
        return value;
    }

    private static Long parseSeed(final String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException nfe) {
            return (long) value.hashCode();
        }
    }

    /**
     * Paper refuses to load a world if its generator settings are not
     * a strict JSON object.
     */
    static boolean isJsonObject(final String value) {
        try (JsonReader reader = new JsonReader(new StringReader(value))) {
            reader.setStrictness(Strictness.STRICT);
            return new Gson().getAdapter(JsonObject.class).read(reader) != null
                && reader.peek() == JsonToken.END_DOCUMENT;
        } catch (IOException | JsonParseException | ClassCastException e) {
            return false;
        }
    }

    private static String lower(final Enum<?> value) {
        return value.name().toLowerCase();
    }

    private static List<String> lowerNames(final Enum<?>[] values) {
        final List<String> result = new ArrayList<>();
        for (Enum<?> value : values) {
            result.add(lower(value));
        }
        return result;
    }

    /**
     * Find all values which other worlds have.
     */
    private static Set<String> usedValues(final Function<SQLWorld, String> getter) {
        final Set<String> result = new TreeSet<>();
        for (BuildWorld buildWorld : plugin().getBuildWorlds()) {
            final String value = getter.apply(buildWorld.getRow());
            if (value != null && !value.isEmpty()) result.add(value);
        }
        return result;
    }

    /**
     * Find all plugins which provide a generator.
     */
    private static List<String> generatorNames(final String path) {
        final List<String> result = new ArrayList<>();
        for (Plugin it : Bukkit.getPluginManager().getPlugins()) {
            if (it.isEnabled() && it.getDefaultWorldGenerator(path, null) != null) result.add(it.getName());
        }
        return result;
    }
}
