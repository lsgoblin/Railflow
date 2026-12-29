import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.Map;

class Serve {
    public static void main(String[] args) throws Exception {
        var files = Path.of("demos/cab");
        if (!Files.isRegularFile(files.resolve("index.html"))) throw new IllegalStateException("Run from RailFlow root");
        var types = Map.of("html","text/html","css","text/css","js","text/javascript","png","image/png",
                           "json","application/json","bin","application/octet-stream");
        int port = args.length == 0 ? 18766 : Integer.parseInt(args[0]);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",port), 0);
        server.createContext("/", req -> {
            try (req) {
                String name = req.getRequestURI().getPath().substring(1);
                if (name.isEmpty()) name = "index.html";
                boolean dem = name.matches("native-57[89]-(199|200)\\.bin");
                Path base = dem ? Path.of("src/frontend/terrain-data/national") : files;
                if ((!dem && !name.matches("[a-z-]+\\.(html|css|js|json|png)")) ||
                    !Files.isRegularFile(base.resolve(name),LinkOption.NOFOLLOW_LINKS)) {
                    req.sendResponseHeaders(404,-1);
                    return;
                }
                var file = base.resolve(name);
                req.getResponseHeaders().set("Content-Type", types.get(name.substring(name.lastIndexOf('.')+1)));
                req.getResponseHeaders().set("Cache-Control", "no-cache");
                req.sendResponseHeaders(200,Files.size(file));
                Files.copy(file,req.getResponseBody());
            }
        });
        server.start();
        System.out.println("http://127.0.0.1:" + port + "/");
    }
}
