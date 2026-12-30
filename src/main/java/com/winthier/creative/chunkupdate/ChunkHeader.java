package com.winthier.creative.chunkupdate;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The few values of a saved chunk which tell if it has to be updated.
 * Everything else is skipped.
 */
final class ChunkHeader {
    private static final int BYTE = 1;
    private static final int INT = 3;
    private static final int STRING = 8;
    private static final int LIST = 9;
    private static final int COMPOUND = 10;
    private static final Set<String> COMPOUNDS = Set.of("Level", "retrogen", "below_zero_retrogen");
    private static final Set<String> VALUES = Set.of(
        "DataVersion",
        "status",
        "Status", // Before 26.4
        "Level.Status", // Before 1.18
        "retrogen.target_status",
        "retrogen.has_below_zero_retrogen",
        "below_zero_retrogen.target_status" // Before 26.4
    );
    /** The last status has had several names. */
    private static final Set<String> FINISHED = Set.of("full", "fullchunk", "postprocessed");
    /** Finished chunks from before 1.18 aim for one of these while their underground is added. */
    private static final Set<String> FINISHED_BELOW_ZERO = Set.of("full", "spawn", "heightmaps");

    private final Map<String, Object> values = new HashMap<>();
    private boolean hasLevel;

    static ChunkHeader read(final DataInputStream in) throws IOException {
        final ChunkHeader result = new ChunkHeader();
        if (in.readUnsignedByte() != COMPOUND) throw new IOException("Chunk data is not a compound");
        in.readUTF();
        result.readCompound(in, "");
        return result;
    }

    /**
     * Check if this chunk was finished, but must be loaded and saved
     * once to be up to date.  Half generated chunks do not count.
     * They are merely the fringe of a map, and finishing them would
     * make the world larger.
     */
    boolean isOutdated(final int currentDataVersion) {
        // This remains if a chunk was upgraded but never finished again
        final String target = status("retrogen.target_status", "below_zero_retrogen.target_status");
        if (target != null) {
            final boolean belowZero = values.containsKey("below_zero_retrogen.target_status")
                || Integer.valueOf(1).equals(values.get("retrogen.has_below_zero_retrogen"));
            return belowZero ? FINISHED_BELOW_ZERO.contains(target) : FINISHED.contains(target);
        }
        if (values.get("DataVersion") instanceof Integer version && version >= currentDataVersion) return false;
        final String status = status("status", "Status", "Level.Status");
        // There was no status before 1.13
        return status != null ? FINISHED.contains(status) : hasLevel;
    }

    private String status(final String... names) {
        for (String name : names) {
            if (values.get(name) instanceof String value) return value.replace("minecraft:", "");
        }
        return null;
    }

    private void readCompound(final DataInputStream in, final String prefix) throws IOException {
        while (true) {
            final int type = in.readUnsignedByte();
            if (type == 0) return;
            final String name = prefix + in.readUTF();
            if (type == COMPOUND && COMPOUNDS.contains(name)) {
                if (name.equals("Level")) hasLevel = true;
                readCompound(in, name + ".");
            } else if (VALUES.contains(name) && type == BYTE) {
                values.put(name, (int) in.readByte());
            } else if (VALUES.contains(name) && type == INT) {
                values.put(name, in.readInt());
            } else if (VALUES.contains(name) && type == STRING) {
                values.put(name, in.readUTF());
            } else {
                skip(in, type);
            }
        }
    }

    private static void skip(final DataInputStream in, final int type) throws IOException {
        final int size = size(type);
        if (size > 0) {
            in.skipNBytes(size);
        } else if (type == STRING) {
            in.skipNBytes(in.readUnsignedShort());
        } else if (type == LIST) {
            final int elementType = in.readUnsignedByte();
            final int length = in.readInt();
            final int elementSize = size(elementType);
            if (elementSize > 0) {
                in.skipNBytes((long) elementSize * length);
            } else {
                for (int i = 0; i < length; i += 1) {
                    skip(in, elementType);
                }
            }
        } else if (type == COMPOUND) {
            while (true) {
                final int childType = in.readUnsignedByte();
                if (childType == 0) return;
                in.skipNBytes(in.readUnsignedShort());
                skip(in, childType);
            }
        } else {
            final int elementSize = switch (type) {
            case 7 -> 1; // Byte array
            case 11 -> 4; // Int array
            case 12 -> 8; // Long array
            default -> throw new IOException("Unknown tag type " + type);
            };
            in.skipNBytes((long) elementSize * in.readInt());
        }
    }

    private static int size(final int type) {
        return switch (type) {
        case 1 -> 1;
        case 2 -> 2;
        case 3, 5 -> 4;
        case 4, 6 -> 8;
        default -> 0;
        };
    }
}
