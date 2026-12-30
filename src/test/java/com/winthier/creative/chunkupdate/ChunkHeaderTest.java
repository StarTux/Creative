package com.winthier.creative.chunkupdate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public final class ChunkHeaderTest {
    private static final int CURRENT = 5141;
    private static final int OLD = 5023;

    @Test
    public void finishedOldChunksAreOutdated() throws IOException {
        check(true, OLD, "Status", "minecraft:full", null, null, false);
        check(true, 1976, null, "full", "Level", null, false);
        check(true, 1000, null, null, "Level", null, false);
    }

    @Test
    public void partialAndCurrentChunksAreNot() throws IOException {
        check(false, OLD, "Status", "minecraft:features", null, null, false);
        check(false, 1976, null, "features", "Level", null, false);
        check(false, CURRENT, "status", "minecraft:full", null, null, false);
        check(false, CURRENT, "status", "minecraft:features", null, null, false);
    }

    @Test
    public void unfinishedUpgradesAreOutdated() throws IOException {
        check(true, CURRENT, "status", "minecraft:noise_biomes", "retrogen", "minecraft:full", false);
        check(false, CURRENT, "status", "minecraft:noise_biomes", "retrogen", "minecraft:spawn", false);
        check(true, CURRENT, "status", "minecraft:empty", "retrogen", "minecraft:spawn", true);
        check(true, OLD, "Status", "minecraft:empty", "below_zero_retrogen", "minecraft:spawn", false);
    }

    private static void check(final boolean expected, final int version, final String statusName, final String status,
                              final String compound, final String target, final boolean belowZero) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final DataOutputStream out = new DataOutputStream(bytes);
        tag(out, 10, "");
        // Values which have to be skipped, including names which only count elsewhere
        tag(out, 12, "longs");
        out.writeInt(2);
        out.writeLong(1L);
        out.writeLong(2L);
        tag(out, 9, "sections");
        out.writeByte(10);
        out.writeInt(2);
        for (int i = 0; i < 2; i += 1) {
            string(out, "Status", "ignored");
            tag(out, 9, "names");
            out.writeByte(8);
            out.writeInt(1);
            out.writeUTF("stone");
            tag(out, 9, "empty");
            out.writeByte(0);
            out.writeInt(0);
            out.writeByte(0);
        }
        if (compound != null) {
            tag(out, 10, compound);
            if (target != null) string(out, "target_status", target);
            if (belowZero) {
                tag(out, 1, "has_below_zero_retrogen");
                out.writeByte(1);
            }
            if (statusName == null && status != null) string(out, "Status", status);
            out.writeByte(0);
        }
        if (statusName != null) string(out, statusName, status);
        tag(out, 3, "DataVersion");
        out.writeInt(version);
        out.writeByte(0);
        final DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(expected, ChunkHeader.read(in).isOutdated(CURRENT));
        assertEquals(0, in.available());
    }

    private static void tag(final DataOutputStream out, final int type, final String name) throws IOException {
        out.writeByte(type);
        out.writeUTF(name);
    }

    private static void string(final DataOutputStream out, final String name, final String value) throws IOException {
        tag(out, 8, name);
        out.writeUTF(value);
    }
}
