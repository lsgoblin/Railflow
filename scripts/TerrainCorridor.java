import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

// Input coordinates are longitude latitude pairs in degrees, one per line.
public class TerrainCorridor {
    static final Path source = Path.of(".local/cache/national"), cache = Path.of(".local/cache/jz49");
    static final Path target = Path.of("src/frontend/terrain-data/national");
    static final Map<String,Path> packed = new HashMap<>();
    static final Map<String,String> urls = new HashMap<>();
    static final Map<String,Grid> grids = new HashMap<>();
    static final Set<String> jobs = new LinkedHashSet<>();
    static final Map<Path,byte[]> blocks = new LinkedHashMap<>() {
        protected boolean removeEldestEntry(Map.Entry<Path,byte[]> e) { return size()>48; }
    };
    record Grid(String key,int width,int[] start,int[] length) {
        static Grid open(String key) throws IOException {
            if (grids.containsKey(key)) return grids.get(key);
            var b = ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN);
            try(var in=new DataInputStream(Files.newInputStream(source.resolve(key)))) { in.readFully(b.array()); }
            if(b.getInt(0)!=0x002a4949) throw new IOException(key);
            int p=b.getInt(4), n=b.getShort(p);
            Map<Integer,Integer> tags=new HashMap<>();
            p+=2;
            for(int i=0;i<n;i++,p+=12) tags.put((int)b.getShort(p),b.getInt(p+8));
            boolean dem=key.startsWith("d");
            int width=tags.get(256), height=tags.get(257);
            if(height!=(dem?3600:36000) || (width!=height && !(dem && width==2400))
                || tags.get(259)!=8 || tags.get(317)!=(dem?3:1) || tags.get(258)!=(dem?32:8)
                || tags.get(322)!=1024 || tags.get(323)!=1024) throw new IOException("Unsupported "+key);
            int count=((width+1023)/1024)*((height+1023)/1024);
            int[] offsets=new int[count], lengths=new int[count];
            for(int i=0;i<count;i++) {
                offsets[i]=b.getInt(tags.get(324)+4*i);
                lengths[i]=b.getInt(tags.get(325)+4*i);
            }
            Grid grid=new Grid(key,width,offsets,lengths);
            grids.put(key,grid);
            return grid;
        }
        int first() { return Arrays.stream(start).min().orElseThrow(); }
        int end() {
            int end=0;
            for(int i=0;i<start.length;i++) end=Math.max(end,start[i]+length[i]);
            return end;
        }
        byte[] block(int x,int y,boolean plan) throws IOException {
            int id=y*((width+1023)/1024)+x;
            Path path=cache.resolve(key+"-"+id);
            if(plan) {
                if(!Files.exists(path)||Files.size(path)!=length[id])
                    jobs.add("max-filesize = "+length[id]+"\nfail\nretry = 3\nmax-time = 120\nurl = "+urls.get(key)+"\noutput = "+
                        path.toString().replace('\\','/')+"\nrange = "+start[id]+"-"+(start[id]+length[id]-1)+"\n");
                return null;
            }
            if(blocks.containsKey(path)) return blocks.get(path);

            boolean dem=key.startsWith("d");
            byte[] raw=new byte[1024*1024*(dem?4:1)];
            byte[] compressed=new byte[length[id]];
            if(packed.containsKey(key)) {
                try(var file=new RandomAccessFile(packed.get(key).toFile(),"r")) {
                    file.seek(start[id]-first());
                    file.readFully(compressed);
                }
            } else {
                if(Files.size(path)!=length[id]) throw new IOException("Incomplete "+path);
                compressed=Files.readAllBytes(path);
            }
            try(var in=new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(compressed)))) {
                in.readFully(raw);
                if(in.read()!=-1) throw new IOException("Invalid size "+path);
            }
            if(dem) for(int row=0;row<raw.length;row+=4096)
                for(int i=row+1;i<row+4096;i++) raw[i]+=raw[i-1];
            blocks.put(path,raw);
            return raw;
        }
        void copy(int x,int y,byte[] data,boolean dem) throws IOException {
            int w=width/(dem?5:15), h=dem?720:2400;
            int left=x*w, top=y*h;
            for(int by=top/1024;by*1024<top+h;by++) for(int bx=left/1024;bx*1024<left+w;bx++) {
                byte[] raw=block(bx,by,data==null);
                if(data==null) continue;
                for(int j=Math.max(top,by*1024);j<Math.min(top+h,(by+1)*1024);j++) {
                    for(int i=Math.max(left,bx*1024);i<Math.min(left+w,(bx+1)*1024);i++) {
                        int k=(j-top)*w+i-left;
                        if(!dem) {
                            int code=raw[(j%1024)*1024+i%1024]&255;
                            if(code!=0 && code!=95 && (code%10!=0 || code>100)) throw new IOException("Class "+code);
                            data[2*720*720+k]=(byte)code;
                        } else {
                            int base=(j%1024)*4096+i%1024, bits=0;
                            for(int c=0;c<4;c++) bits=(bits<<8)|(raw[base+c*1024]&255);
                            float value=Float.intBitsToFloat(bits);
                            if(!Float.isFinite(value)||value < -500||value>9000) throw new IOException("DEM "+value);
                            int z=Math.round(value);
                            data[k]=(byte)z;
                            data[k+w*h]=(byte)(z>>8);
                        }
                    }
                }
            }
        }
    }
    public static void main(String[] args) throws IOException {
        if(args.length!=2 || !Set.of("ranges","build").contains(args[0])) throw new IllegalArgumentException("ranges|build points.txt");
        boolean plan=args[0].equals("ranges");
        Files.createDirectories(cache);
        for(String name:List.of("cover.list","dem.list")) for(String line:Files.readAllLines(source.resolve(name))) {
            String[] fields=line.split(" ");
            urls.put(fields[0],fields[2]);
        }
        List<String> tiles=new ArrayList<>();
        record Cell(int x,int y) {}
        Set<Cell> core=new LinkedHashSet<>(), area=new LinkedHashSet<>();
        for(String line:Files.readAllLines(Path.of(args[1]))) {
            String[] p=line.split(" ");
            core.add(new Cell((int)Math.floor(Double.parseDouble(p[0])*5),(int)Math.floor(Double.parseDouble(p[1])*5)));
        }
        for(Cell c:core) for(int i=-1;i<=1;i++) for(int j=-1;j<=1;j++) area.add(new Cell(c.x+i,c.y+j));
        System.out.println(core);
        if(core.size()!=7 || area.size()!=27) throw new IOException("Unexpected pilot area");
        for(Cell c:area) {
            int x=c.x,y=c.y;
            String d=String.format(Locale.ROOT,"d%02d_%03d",y/5,x/5);
            String w=String.format(Locale.ROOT,"w%02d_%03d",y/15*3,x/15*3);
            if(!urls.containsKey(d)||!urls.containsKey(w)) continue;
            byte[] data=plan?null:new byte[2*720*720+2400*2400];
            Grid.open(d).copy(x%5,4-y%5,data,true);
            Grid.open(w).copy(x%15,14-y%15,data,false);
            String id=x+"-"+y;
            tiles.add(id);
            if(plan) continue;
            Path tmp=target.resolve("native-"+id+".part");
            try(var out=new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)),65536)) { out.write(data); }
            Files.move(tmp,target.resolve("native-"+id+".bin"),StandardCopyOption.REPLACE_EXISTING);
        }
        if(plan) Files.writeString(cache.resolve("ranges.txt"),String.join("next\n",jobs));
        else Files.writeString(target.resolve("native.json"),"[\""+String.join("\",\"",tiles)+"\"]");
        System.out.println(tiles.size()+" tiles, "+jobs.size()+" requests");
    }
}
