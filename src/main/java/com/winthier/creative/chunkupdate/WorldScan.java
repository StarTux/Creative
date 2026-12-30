package com.winthier.creative.chunkupdate;

import com.cavetale.core.struct.Vec2i;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import org.jspecify.annotations.Nullable;

/**
 * Find all outdated chunks in the region files of a world, without
 * loading any of them.
 *
 * @param outdated the chunks which must be loaded and saved
 * @param errors chunks or files which could not be read
 */
record WorldScan(List<Vec2i> outdated, List<String> errors) {
    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final int SECTOR = 4096;
    private static final int REGION_CHUNKS = 1024;
    private static final int EXTERNAL = 128;

    static WorldScan of(final File worldFolder, final int dataVersion) {
        final WorldScan result = new WorldScan(new ArrayList<>(), new ArrayList<>());
        final File @Nullable [] files = new File(worldFolder, "region").listFiles();
        if (files == null) return result;
        Arrays.sort(files);
        for (File file : files) {
            final Matcher matcher = REGION_FILE.matcher(file.getName());
            // Region files can be empty
            if (!matcher.matches() || file.length() < SECTOR) continue;
            final int x = Integer.parseInt(matcher.group(1)) << 5;
            final int z = Integer.parseInt(matcher.group(2)) << 5;
            try (RandomAccessFile region = new RandomAccessFile(file, "r")) {
                result.scanRegion(region, file.getParentFile(), x, z, dataVersion);
            } catch (IOException ioe) {
                result.errors.add(file.getName() + ": " + ioe);
            }
        }
        return result;
    }

    private void scanRegion(final RandomAccessFile region, final File folder, final int regionX, final int regionZ, final int dataVersion) throws IOException {
        final byte[] locations = new byte[SECTOR];
        region.readFully(locations);
        final ByteBuffer buffer = ByteBuffer.wrap(locations);
        for (int i = 0; i < REGION_CHUNKS; i += 1) {
            final int location = buffer.getInt();
            if (location == 0) continue;
            final Vec2i chunk = Vec2i.of(regionX + (i & 31), regionZ + (i >> 5));
            try {
                if (readHeader(region, folder, chunk, location >>> 8).isOutdated(dataVersion)) outdated.add(chunk);
            } catch (IOException ioe) {
                errors.add("Chunk " + chunk.x + " " + chunk.z + ": " + ioe);
            }
        }
    }

    private static ChunkHeader readHeader(final RandomAccessFile region, final File folder, final Vec2i chunk, final int sector) throws IOException {
        region.seek((long) sector * SECTOR);
        final int length = region.readInt() - 1;
        final int compression = region.readUnsignedByte();
        final byte[] data;
        if ((compression & EXTERNAL) != 0) {
            // Chunks over 1 MB have their own file
            data = Files.readAllBytes(new File(folder, "c." + chunk.x + "." + chunk.z + ".mcc").toPath());
        } else {
            if (length < 0 || length > region.length()) throw new IOException("Invalid length " + length);
            data = new byte[length];
            region.readFully(data);
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(decompress(data, compression & ~EXTERNAL)))) {
            return ChunkHeader.read(in);
        }
    }

    private static InputStream decompress(final byte[] data, final int compression) throws IOException {
        final InputStream in = new ByteArrayInputStream(data);
        return switch (compression) {
        case 1 -> new GZIPInputStream(in);
        case 2 -> new InflaterInputStream(in);
        case 3 -> in;
        default -> throw new IOException("Unknown compression " + compression);
        };
    }
}
