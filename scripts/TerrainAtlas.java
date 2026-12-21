import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

// Java 17. Only the smallest single-block overview of the two documented COG products.
public class TerrainAtlas {
    static final Path INPUT = Path.of(".local/cache/national");
    static final Path OUTPUT = Path.of("src/frontend/terrain-data/national");
    static final int EDGE = 1350;
    static final Set<String> catalog = new HashSet<>();

    static byte[] overview(String name, boolean dem) throws IOException {
        if (!catalog.contains(name)) return null;
        byte[] bytes = Files.readAllBytes(INPUT.resolve(name));
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getInt(0) != 0x002a4949) throw new IOException("Unexpected GeoTIFF " + name);
        int offset = b.getInt(4);
        Map<Integer, Integer> tags = new HashMap<>();
        while (offset != 0) {
            tags.clear();
            int count = Short.toUnsignedInt(b.getShort(offset));
            offset += 2;
            for (int i = 0; i < count; i++, offset += 12) {
                if (b.getInt(offset + 4) == 1) {
                    int value = b.getShort(offset + 2) == 3
                        ? Short.toUnsignedInt(b.getShort(offset + 8)) : b.getInt(offset + 8);
                    tags.put((int)b.getShort(offset), value);
                }
            }
            offset = b.getInt(offset);
        }
        int width = tags.get(256), height = tags.get(257);
        int start = tags.get(324), length = tags.get(325);
        if (tags.get(259) != 8 || tags.get(322) != 1024 || tags.get(323) != 1024 ||
            tags.get(258) != (dem ? 32 : 8) || tags.get(317) != (dem ? 3 : 1) ||
            (dem ? (height != 450 || (width != 300 && width != 450)) : (height != 562 || width != 562))) {
            throw new IOException("Unsupported overview " + name + tags);
        }
        if (start + length > bytes.length) throw new IOException("Short range " + name + " needs " + (start + length));
        byte[] decoded = new byte[1024 * 1024 * (dem ? 4 : 1)];
        try (var in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(bytes, start, length)))) {
            in.readFully(decoded);
            if (in.read() != -1) throw new IOException("Unexpected inflated length " + name);
        }
        if (!dem) return decoded;
        // TIFF floating-point predictor 3: undo byte differences and unshuffle MSB planes.
        byte[] result = new byte[450 * 450 * 2];
        for (int y = 0; y < 450; y++) {
            int row = y * 4096;
            for (int i = row + 1; i < row + 4096; i++) decoded[i] += decoded[i - 1];
            for (int x = 0; x < 450; x++) {
                int pos = row + x * width / 450;
                int bits = 0;
                for (int k = 0; k < 4; k++) bits = (bits << 8) | (decoded[pos + k * 1024] & 255);
                float meters = Float.intBitsToFloat(bits);
                if (!Float.isFinite(meters) || meters < -500 || meters > 9000) throw new IOException("Invalid elevation " + name);
                int i = y * 450 + x, h = Math.round(meters);
                result[i] = (byte)h;
                result[i + 450 * 450] = (byte)(h >> 8);
            }
        }
        return result;
    }

    static String key(String type, int west, int south) {
        return String.format(Locale.ROOT, "%s%02d_%03d", type, south, west);
    }

    // North to south. Separate low, high and land-cover planes compress better.
    static byte[] tile(int west, int south) throws IOException {
        byte[] data = new byte[EDGE * EDGE * 3];
        byte[] land = overview(key("w", west, south), false);
        for (int y = 0; y < EDGE; y++) {
            for (int x = 0; x < EDGE; x++) {
                int type = land == null ? 80 : land[(y * 562 / EDGE) * 1024 + x * 562 / EDGE] & 255;
                data[EDGE * EDGE * 2 + y * EDGE + x] = (byte)(type == 0 ? 80 : type);
            }
        }
        for (int j = 0; j < 3; j++) {
            for (int i = 0; i < 3; i++) {
                byte[] z = overview(key("d", west + i, south + 2 - j), true);
                if (z == null) continue; // No land tile in either Copernicus inventory.
                for (int y = 0; y < 450; y++) {
                    for (int plane = 0; plane < 2; plane++) {
                        int dest = plane * EDGE * EDGE + (450 * j + y) * EDGE + i * 450;
                        System.arraycopy(z, plane * 450 * 450 + y * 450, data, dest, 450);
                    }
                }
            }
        }
        return data;
    }

    static void save(String filename, byte[] data) throws IOException {
        Path temp = OUTPUT.resolve(filename + ".part");
        try (var out = new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
            out.write(data);
        }
        Files.move(temp, OUTPUT.resolve(filename), StandardCopyOption.REPLACE_EXISTING);
    }

    static void sample(byte[] src, byte[] dest, int width, int height, int x0, int y0, int step) {
        for (int plane = 0; plane < 3; plane++) {
            for (int y = 0; y < EDGE; y += step) {
                for (int x = 0; x < EDGE; x += step) {
                    dest[(height * plane + y0 + y / step) * width + x0 + x / step] =
                        src[(EDGE * plane + y) * EDGE + x];
                }
            }
        }
    }

    public static void main(String[] args) throws IOException {
        for (String file : List.of("cover.list", "dem.list")) {
            for (String row : Files.readAllLines(INPUT.resolve(file))) catalog.add(row.split(" ")[0]);
        }
        if (catalog.size() != 2773) throw new IOException("Verify source inventory before rebuilding");
        Files.createDirectories(OUTPUT);
        byte[] atlas = new byte[1650 * 1275 * 3];
        byte[] regional = new byte[3300 * 2550 * 3];
        int built = 0;
        for (int south = 3; south < 54; south += 3) {
            for (int west = 72; west < 138; west += 3) {
                String name = west + "-" + south + ".bin";
                byte[] data = tile(west, south);
                save("450-" + name, data);
                byte[] medium = new byte[450 * 450 * 3];
                sample(data, medium, 450, 450, 0, 0, 3);
                save("150-" + name, medium);
                sample(data, atlas, 1650, 1275, (west - 72) * 25, (51 - south) * 25, 18);
                sample(data, regional, 3300, 2550, (west - 72) * 50, (51 - south) * 50, 9);
                built++;
            }
            System.out.println("Through N" + (south + 3) + " tiles=" + built);
        }
        save("regional.bin", regional);
        save("overview.bin", atlas);
    }
}
