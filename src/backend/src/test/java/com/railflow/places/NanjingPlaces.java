package com.railflow.places;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Synthetic records only. Model names never supply any of these POI facts. */
public final class NanjingPlaces implements AutoCloseable {
    private final HttpServer server;
    public final List<String> requests = new CopyOnWriteArrayList<>();

    public NanjingPlaces() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/place/", exchange -> {
            try (exchange) {
                var uri = exchange.getRequestURI();
                String query = URLDecoder.decode(uri.getRawQuery(), StandardCharsets.UTF_8);
                requests.add(uri.getPath() + "?" + query);
                String records;
                if (uri.getPath().endsWith("/around")) {
                    records = """
                            {"id":"near","name":"试验展馆","type":"展览馆","cityname":"南京市","location":"118.8,32.01"},
                            {"id":"far","name":"远郊展馆","type":"展览馆","cityname":"南京市","location":"118.8,32.2"}
                            """;
                } else if (query.contains("keywords=南京博物院&")) {
                    records = """
                            {"id":"alien","name":"南京博物院","cityname":"南宁市","location":"108,22"},
                            {"id":"missing","name":"南京博物院","cityname":"南京市"},
                            {"id":"museum","name":"南京博物院","cityname":"南京市","adname":"玄武区","address":"测试甲路1号","type":"博物馆","location":"118.8,32"},
                            {"id":"museum","name":"南京博物院","cityname":"南京市","address":"重复记录","location":"118.81,32"},
                            {"id":"branch","name":"南京博物院","cityname":"南京市","adname":"秦淮区","address":"测试乙路2号","type":"博物馆","location":"118.85,32"}
                            """;
                } else if (query.contains("keywords=虚构景区&")) {
                    records = """
                            {"id":"fuzzy","name":"虚构景区附近酒店","cityname":"南京市","location":"118.8,32"}
                            """;
                } else {
                    records = """
                            {"id":"gate","name":"主园东门","parent":"park","type":"出入口","cityname":"南京市","location":"118.8,32.1"},
                            {"id":"child","name":"主园接待点","parent":"park","cityname":"南京市","location":"118.8,32.1"},
                            {"id":"park","name":"主园","cityname":"南京市","address":"测试丙路3号","type":"公园","location":"118.8,32.1"},
                            {"id":"street","name":"步行街","cityname":"南京市","type":"商业街","location":"118.8,32.11"}
                            """;
                }
                byte[] bytes = ("{\"status\":\"1\",\"pois\":[" + records + "]}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
    }

    public AmapPlaceSearch client() {
        URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/place/text");
        return new AmapPlaceSearch("fixture", new ObjectMapper(), endpoint, Duration.ofSeconds(3), Duration.ZERO);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
