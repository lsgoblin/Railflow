import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

// Compile together with TerrainCorridor.java. One packed full-resolution range per COG.
public class TerrainNation extends TerrainCorridor {
    static final Path root=Path.of(".local/cache/native");
    static final int SIZE=6796800;
    static final Set<String> ready=new TreeSet<>();
    record Region(String dem, String cover, int x, int y) {}
    static final Map<String,CompletableFuture<Path>> queued=new HashMap<>();
    static final ExecutorService pool=Executors.newFixedThreadPool(12);

    static void space() throws IOException {
        if(Files.getFileStore(root).getUsableSpace()<12L*1024*1024*1024) throw new IOException("Low disk space");
    }
    static Path fetch(Grid g) throws Exception {
        Path out=root.resolve(g.key()), tmp=root.resolve(g.key()+".part");
        long size=g.end()-g.first();
        if(Files.exists(out) && Files.size(out)==size) return out;
        space();
        long offset=Files.exists(tmp)?Files.size(tmp):0;
        if(offset>=size) offset=0;
        Path part=offset==0?tmp:root.resolve(g.key()+".tail");
        String range=(g.first()+offset)+"-"+(g.end()-1);
        Process p=new ProcessBuilder("curl.exe","-fsS","--retry","3","--max-time","1800",
            "--connect-timeout","30","--speed-limit","1024","--speed-time","90",
            "--max-filesize",""+(size-offset),"--range",range,
            "--output",part.toString(),"-w","%{response_code} %header{content-range}",urls.get(g.key()))
            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String status=new String(p.getInputStream().readAllBytes());
        if(p.waitFor()!=0 || !status.startsWith("206 bytes "+range+"/") || Files.size(part)!=size-offset)
            throw new IOException(g.key()+" HTTP "+status);
        if(offset>0) {
            try(OutputStream stream=Files.newOutputStream(tmp,StandardOpenOption.APPEND)) {
                Files.copy(part,stream);
            }
            Files.delete(part);
        }
        Files.move(tmp,out,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        System.out.println("Fetched "+g.key()+" "+size);
        return out;
    }
    static void queue(String key) {
        queued.computeIfAbsent(key,k->CompletableFuture.supplyAsync(()->{
            try { return fetch(grids.get(k)); }
            catch(Exception e) { throw new CompletionException(e); }
        },pool));
    }
    static void publish() throws IOException {
        Path tmp=target.resolve("native.json.part");
        Files.writeString(tmp,"[\""+String.join("\",\"",ready)+"\"]");
        Files.move(tmp,target.resolve("native.json"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    static boolean valid(Path path) {
        if(!Files.exists(path)) return false;
        try(var in=new GZIPInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
            return in.transferTo(OutputStream.nullOutputStream())==SIZE;
        } catch(IOException e) { return false; }
    }
    static void build(Region r) throws Exception {
        space();
        for(String key:List.of(r.cover,r.dem)) packed.put(key,queued.get(key).get());
        Grid d=grids.get(r.dem), w=grids.get(r.cover);
        if(d.width()!=(r.y>=50?2400:3600)) throw new IOException("Unexpected width "+d.key());
        Set<String> completed=new LinkedHashSet<>();
        byte[] data=new byte[SIZE];
        for(int j=0;j<5;j++) for(int i=0;i<5;i++) {
            int x=r.x*5+i,y=r.y*5+j;
            String id=x+"-"+y;
            Path out=target.resolve("native-"+id+".bin");
            if(!valid(out)) {
                d.copy(i,4-j,data,true);
                w.copy(x%15,14-y%15,data,false);
                Path tmp=target.resolve("native-"+id+".part");
                try(var zip=new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)),65536)) {
                    zip.write(data);
                }
                if(!valid(tmp)) throw new IOException("Invalid "+tmp);
                Files.move(tmp,out,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }
            completed.add(id);
        }
        ready.addAll(completed);
        publish();
    }
    public static void main(String[] args) throws IOException {
        try { run(args); } catch(Exception e) { throw new IOException(e); }
    }
    static void run(String[] args) throws Exception {
        if(args.length!=1 || !List.of("plan","build").contains(args[0])) throw new IllegalArgumentException("plan|build");
        Files.createDirectories(root);
        try(var lockFile=new RandomAccessFile(root.resolve("lock").toFile(),"rw");
            var lock=lockFile.getChannel().tryLock()) {
            if(lock==null) throw new IOException("Already running");
            try {
                process(args);
            } finally {
                pool.shutdown();
                while(!pool.awaitTermination(1,TimeUnit.MINUTES)) {
                    System.out.println("Waiting for queued downloads");
                }
            }
        }
    }
    static void process(String[] args) throws Exception {
        for(String name:List.of("cover.list","dem.list")) for(String line:Files.readAllLines(source.resolve(name))) {
            String[] fields=line.split(" ");
            urls.put(fields[0],fields[2]);
        }
        List<Region> regions=new ArrayList<>();
        for(String key:urls.keySet()) if(key.startsWith("d")) {
            int x=Integer.parseInt(key.substring(4)),y=Integer.parseInt(key.substring(1,3));
            String cover=String.format(Locale.ROOT,"w%02d_%03d",y/3*3,x/3*3);
            if(!urls.containsKey(cover)) continue;
            Grid.open(key);
            Grid.open(cover);
            regions.add(new Region(key,cover,x,y));
        }
        long bytes=0;
        for(Grid g:grids.values()) {
            if(g.first()<=0 || g.end()-g.first()>Arrays.stream(g.length()).asLongStream().sum()*1.05)
                throw new IOException("Unexpected range "+g.key());
            bytes+=g.end()-g.first();
        }
        System.out.println(regions.size()+" regions "+grids.size()+" ranges "+bytes+" bytes");
        if(args[0].equals("plan")) return;
        Files.createDirectories(target);
        Path index=target.resolve("native.json");
        if(Files.exists(index)) {
            var ids=java.util.regex.Pattern.compile("\"([0-9]+-[0-9]+)\"").matcher(Files.readString(index));
            while(ids.find()) if(Files.isRegularFile(target.resolve("native-"+ids.group(1)+".bin"))) ready.add(ids.group(1));
        }
        List<String> first=List.of("d50_123","d49_123","d31_121","d23_113","d39_116","d30_104","d29_091");
        regions.sort(Comparator.comparingInt((Region r)->first.contains(r.dem)?first.indexOf(r.dem):99)
            .thenComparing(Region::cover,Comparator.reverseOrder()).thenComparing(Region::dem));
        int failures=0;
        for(int n=0;n<regions.size();n++) {
            if(Files.exists(root.resolve("pause"))) { System.out.println("Paused"); return; }
            for(int k=n;k<Math.min(regions.size(),n+16);k++) {
                Region r=regions.get(k);
                queue(r.cover);
                queue(r.dem);
            }
            Region r=regions.get(n);
            try {
                build(r);
                System.out.println(java.time.LocalDateTime.now()+" "+(n+1)+"/"+regions.size()+" "+r.dem+" published="+ready.size());
            } catch(Exception e) {
                System.err.println("Failed "+r.dem);
                e.printStackTrace();
                failures++;
                if(failures>=10) throw new IOException("Check failures before resuming");
            }
        }
        if(failures>0) throw new IOException("Incomplete regions "+failures);
        System.out.println("Complete "+ready.size());
    }
}
