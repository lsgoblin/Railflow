import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class TerrainDetail {
    static final Path SOURCE = Path.of(".local/cache/national");
    static final Path CACHE = Path.of(".local/cache/terrain-near");
    static final Path TARGET = Path.of("src/frontend/terrain-data/national");
    static final Map<String, String> urls = new LinkedHashMap<>();

    record Level(int width, int edge, int[] offsets, int[] lengths) {
        int start() { return offsets[0]; }
        int end() { return offsets[offsets.length - 1] + lengths[lengths.length - 1]; }
    }

    static Level level(String key) throws IOException {
        boolean dem = key.startsWith("d");
        ByteBuffer b = ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN);
        try (var input = new DataInputStream(Files.newInputStream(SOURCE.resolve(key)))) {
            input.readFully(b.array());
        }
        if (b.getInt(0) != 0x002a4949) throw new IOException("Unexpected TIFF " + key);
        int p = b.getInt(4);
        while (p != 0) {
            Map<Integer,Integer> tags = new HashMap<>();
            int count = b.getShort(p);
            p += 2;
            for (int n=0; n<count; n++,p+=12) {
                tags.put((int)b.getShort(p), b.getInt(p+8));
            }
            p = b.getInt(p);
            if (tags.get(257) != (dem ? 900 : 4500)) continue;
            int width = tags.get(256);
            if (tags.get(258) != (dem ? 32 : 8) || tags.get(259) != 8 || tags.get(322) != 1024 || tags.get(323) != 1024 ||
                tags.get(317) != (dem ? 3 : 1) || (dem ? (width != 900 && width != 600) : width != 4500))
                throw new IOException("Unsupported layout " + key);
            int blocks = dem ? 1 : 25;
            int[] starts = new int[blocks], lengths = new int[blocks];
            for (int i=0; i<blocks; i++) {
                starts[i] = dem ? tags.get(324) : b.getInt(tags.get(324)+4*i);
                lengths[i] = dem ? tags.get(325) : b.getInt(tags.get(325)+4*i);
                if (i>0 && starts[i]<starts[i-1]+lengths[i-1]) throw new IOException(key);
            }
            return new Level(width, dem ? 900 : 4500, starts, lengths);
        }
        throw new IOException("Missing overview " + key);
    }

    static void ranges() throws IOException {
        long total = 0;
        int jobs = 0;
        Files.createDirectories(CACHE);
        try (var out = Files.newBufferedWriter(CACHE.resolve("ranges.txt"))) {
            for (String key : urls.keySet()) {
                Level l = level(key);
                Path dest = CACHE.resolve(key.startsWith("w") ? key + "-1500" : key);
                int length = l.end()-l.start();
                if (Files.exists(dest) && Files.size(dest)==length) continue;
                if (Files.size(SOURCE.resolve(key))>=l.end()) {
                    byte[] raw = Files.readAllBytes(SOURCE.resolve(key));
                    Files.write(dest, Arrays.copyOfRange(raw,l.start(),l.end()));
                    continue;
                }
                if (jobs++>0) out.write("next\n");
                out.write("fail\nretry = 2\nmax-time = 150\nurl = "+urls.get(key)+"\noutput = "+dest.toString().replace('\\','/')+
                    "\nrange = "+l.start()+"-"+(l.end()-1)+"\n");
                total += length;
            }
        }
        System.out.println(jobs+" requests, "+total+" bytes");
    }

    static byte[] decode(String key) throws IOException {
        if (!urls.containsKey(key)) return null;
        Level l = level(key);
        Path source = CACHE.resolve(key.startsWith("w") ? key + "-1500" : key);
        if (Boolean.getBoolean("terrain.wait")) {
            long deadline = System.nanoTime() + 300_000_000_000L;
            while ((!Files.exists(source) || Files.size(source) < l.end()-l.start()) && System.nanoTime() < deadline) {
                try { Thread.sleep(1500); }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException(key);
                }
            }
        }
        byte[] src = Files.readAllBytes(source);
        if (src.length != l.end()-l.start()) throw new IOException("Incomplete range: " + key);
        boolean dem = key.startsWith("d");
        int edge = l.edge();
        byte[] result = new byte[edge * edge * (dem ? 2 : 1)];
        byte[] raw = new byte[1024 * 1024 * (dem ? 4 : 1)];
        for (int t = 0; t < l.offsets().length; t++) {
            int start = l.offsets()[t] - l.start();
            try (var in = new DataInputStream(new InflaterInputStream(
                    new ByteArrayInputStream(src, start, l.lengths()[t])))) {
                in.readFully(raw);
                if (in.read() != -1) throw new IOException("Invalid block length " + key);
            }
            if (dem) {
                elevation(l.width(), raw, result, key);
            } else {
                int x = 1024 * (t % 5), y = 1024 * (t / 5);
                for (int j = 0; j < Math.min(1024, edge - y); j++) {
                    System.arraycopy(raw, j * 1024, result, (y+j) * edge + x, Math.min(1024, edge-x));
                }
            }
        }
        return result;
    }

    // TIFF Predictor 3 stores byte differences in four MSB-first planes per row.
    static void elevation(int width, byte[] raw, byte[] dest, String key) throws IOException {
        float[] row = new float[width];
        for (int y = 0; y < 900; y++) {
            int base = y * 4096;
            for (int p = base + 1; p < base + 4096; p++) raw[p] += raw[p-1];
            for (int x = 0; x < width; x++) {
                int bits = 0;
                for (int k = 0; k < 4; k++) bits = (bits << 8) | (raw[base + x + 1024*k] & 255);
                float z = Float.intBitsToFloat(bits);
                if (!Float.isFinite(z) || z < -500 || z > 9000) throw new IOException("Invalid elevation " + key);
                row[x] = z;
            }
            // Above 50°N the DEM has 600 columns per degree.
            for (int x = 0; x < 900; x++) {
                double u = Math.max(0, (x + .5) * width / 900 - .5);
                int i = (int)u;
                int h = (int)Math.round(row[i] + (row[Math.min(width-1,i+1)] - row[i]) * (u-i));
                dest[y * 900 + x] = (byte)h;
                dest[y * 900 + x + 810000] = (byte)(h >> 8);
            }
        }
    }

    static String key(String type, int west, int south) {
        return String.format(Locale.ROOT, "%s%02d_%03d", type, south, west);
    }

    static void build() throws IOException {
        Files.createDirectories(TARGET);
        int built = 0;
        for (int south = 3; south < 54; south += 3) {
            for (int west = 72; west < 138; west += 3) {
                byte[] land = decode(key("w", west, south));
                for (int j = 0; j < 3; j++) {
                    for (int i = 0; i < 3; i++) {
                        int lon = west+i, lat = south+2-j;
                        byte[] z = decode(key("d", lon, lat));
                        String name = "fine-" + lon + "-" + lat + ".bin";
                        Path temp = TARGET.resolve(name + ".part");
                        try (var out = new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)), 65536)) {
                            out.write(z == null ? new byte[1620000] : z);
                            byte[] row = new byte[1500];
                            for (int y = 0; y < 1500; y++) {
                                for (int x = 0; x < 1500; x++) {
                                    int code = land == null ? 80 : land[(1500*j+y)*4500 + 1500*i+x] & 255;
                                    row[x] = (byte)(code == 0 ? 80 : code);
                                }
                                out.write(row);
                            }
                        }
                        Files.move(temp, TARGET.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                        built++;
                    }
                }
            }
            System.out.println("Through N" + (south+3) + " tiles=" + built);
        }
    }


    static void verify() throws IOException {
        byte[] tile = new byte[2 * 900 * 900 + 1500 * 1500];
        boolean[] valid = new boolean[256];
        for (int type : new int[] {10,20,30,40,50,60,70,80,90,95,100}) valid[type] = true;
        long bytes = 0;
        int files = 0;
        for (int lat = 3; lat < 54; lat++) {
            for (int lon = 72; lon < 138; lon++) {
                Path file = TARGET.resolve("fine-" + lon + "-" + lat + ".bin");
                try (var in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file), 65536))) {
                    in.readFully(tile);
                    if (in.read() != -1) throw new IOException("Unexpected tile length " + file);
                }
                for (int i = 1620000; i < tile.length; i++) {
                    if (!valid[tile[i] & 255]) throw new IOException("Unexpected cover class " + file);
                }
                files++;
                bytes += Files.size(file);
            }
        }
        System.out.println("Verified " + files + " files, " + bytes + " bytes");
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("verify")) {
            verify();
            return;
        }
        for (String file : List.of("cover.list","dem.list")) {
            for (String row : Files.readAllLines(SOURCE.resolve(file))) {
                String[] fields = row.split(" ");
                urls.put(fields[0],fields[2]);
            }
        }
        if (urls.size()!=2773) throw new IOException("Check source inventory");
        if (args.length == 1 && args[0].equals("build")) build();
        else if (args.length == 1 && args[0].equals("ranges")) ranges();
        else throw new IllegalArgumentException("Expected ranges, build or verify");
    }
}
