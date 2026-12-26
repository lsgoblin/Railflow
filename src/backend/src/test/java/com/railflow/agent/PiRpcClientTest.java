package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(5)
class PiRpcClientTest {
    private static final String ACK = "{\"type\":\"response\",\"id\":\"1\",\"command\":\"prompt\",\"success\":true,\"data\":{\"disposition\":\"started\"}}";
    private static final String ANSWER = """
            {"type":"message_end","message":{"role":"assistant","stopReason":"stop","content":[{"type":"text","text":"厦门"}]}}
            {"type":"agent_end","willRetry":false}
            """;
    private static final String SETTLED = "{\"type\":\"agent_settled\",\"aborted\":false}";
    private final ObjectMapper json = new ObjectMapper();
    private final List<JsonNode> events = new ArrayList<>();
    private Peer peer;
    private PiRpcClient client;
    private Path run;

    @BeforeEach
    void open(@TempDir Path workspace) throws IOException {
        peer = new Peer();
        run = Files.createDirectories(workspace.resolve("run"));
        Files.createDirectories(run.resolve(".pi/skills"));
        client = new PiRpcClient(json, peer, run);
    }

    @AfterEach
    void cleanup() throws IOException {
        client.close();
        peer.commands.close();
        assertFalse(Files.exists(run));
    }

    private CompletableFuture<String> prompt() throws IOException {
        var result = CompletableFuture.supplyAsync(() -> {
            try {
                return client.prompt("{\"message\":\"厦门\\n/quit\"}", events::add);
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        JsonNode command = json.readTree(peer.commands.readLine());
        assertEquals("prompt", command.get("type").textValue());
        assertEquals("{\"message\":\"厦门\\n/quit\"}", command.get("message").textValue());
        return result;
    }

    private static void failed(CompletableFuture<?> result) {
        var error = assertThrows(ExecutionException.class, () -> result.get(3, TimeUnit.SECONDS));
        assertInstanceOf(IOException.class, error.getCause());
        assertFalse(error.getCause().getMessage().contains("secret"));
    }

    @Test
    void acceptsLateAckAndDoesNotReusePreviousAnswer() throws Exception {
        var first = prompt();
        peer.send("""
                {"type":"message_update","assistantMessageEvent":{"type":"thinking_delta","delta":"secret"}}
                {"type":"tool_execution_start","toolName":"search_city","toolCallId":"call"}
                {"type":"tool_execution_end","toolName":"search_city","toolCallId":"call","isError":false}
                {"type":"message_update","assistantMessageEvent":{"type":"text_delta","delta":"厦门"}}
                """ + ANSWER + SETTLED + "\r\n" + ACK);
        assertEquals("厦门", first.get(2, TimeUnit.SECONDS));
        assertEquals(List.of("tool_execution_start", "tool_execution_end", "message_update"),
                events.stream().map(event -> event.get("type").asText()).toList());
        var second = prompt();
        peer.send(ACK.replace("\"1\"", "\"2\"") + "\n{\"type\":\"agent_end\",\"willRetry\":false}\n" + SETTLED);
        failed(second);
    }

    @ParameterizedTest
    @ValueSource(strings = {"other-id", "other-command", "handled", "queued", "rejected", "abort", "retry", "tool", "tool-error", "model-error"})
    void rejectsWrongAssociationAndFailedTerminals(String kind) throws Exception {
        var result = prompt();
        peer.send(switch (kind) {
            case "other-id" -> ACK.replace("\"1\"", "\"2\"");
            case "other-command" -> ACK.replace("prompt", "abort");
            case "handled", "queued" -> ACK.replace("started", kind);
            case "rejected" -> ACK.replace("true", "false");
            case "abort" -> ACK + "\n" + ANSWER + SETTLED.replace("false", "true");
            case "retry" -> ACK + "\n" + ANSWER.replace("false", "true") + SETTLED;
            case "tool" -> "{\"type\":\"tool_execution_start\",\"toolCallId\":\"a\",\"toolName\":\"bash\"}";
            case "tool-error" -> "{\"type\":\"message_end\",\"message\":{\"role\":\"toolResult\",\"toolName\":\"search_city\",\"isError\":true}}";
            default -> ACK + "\n" + ANSWER.replace("stop\"", "error\"") + SETTLED;
        });
        failed(result);
    }

    @ParameterizedTest
    @ValueSource(strings = {"secret", "{}{}", "{\"type\":\"agent_end\",\"type\":\"agent_start\"}", "utf8", "oversize", "eof"})
    void failsClosedOnInvalidFrames(String input) throws Exception {
        var result = prompt();
        switch (input) {
            case "utf8" -> peer.events.write(new byte[]{(byte) 0xff, '\n'});
            case "oversize" -> peer.events.write(new byte[PiRpcClient.FRAME_LIMIT + 1]);
            case "eof" -> peer.events.close();
            default -> peer.send(input);
        }
        peer.events.flush();
        failed(result);
    }

    @Test
    void crossThreadAbortEndsInFlightPromptAndClosesOnce() throws Exception {
        var result = prompt();
        peer.send(ACK + "\n" + ANSWER.strip());
        assertFalse(result.isDone());
        assertThrows(IOException.class, () -> client.prompt("{}", events::add));
        client.abort();
        client.abort();
        client.close();
        failed(result);
        assertEquals("abort", json.readTree(peer.commands.readLine()).get("type").asText());
        assertNull(peer.commands.readLine());
        assertFalse(peer.isAlive());
    }

    @Test
    void invalidConfigurationIsLazyAndSlashCommandsAreNotForwarded() {
        var manager = new PiProcessManager(json, "", "", "", "");
        assertThrows(IOException.class, () -> manager.start("http://127.0.0.1:9000", "test", "deepseek-flash"));
        assertThrows(IOException.class, () -> client.prompt("/quit", events::add));
    }

    @ParameterizedTest
    @ValueSource(strings = {"clean", "foreign-url", "session", "pending"})
    void validatesStartupBeforeAcceptingPrompts(String mode) throws Exception {
        String base = "http://127.0.0.1:9000/api/agent/model";
        var ready = CompletableFuture.runAsync(() -> {
            try {
                client.handshake(base, "deepseek-flash");
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        for (String type : List.of("set_auto_retry", "set_auto_compaction", "get_commands", "get_state")) {
            JsonNode command = json.readTree(peer.commands.readLine());
            assertEquals(type, command.path("type").asText());
            if (type.startsWith("set_")) assertEquals("false", command.path("enabled").asText());
            var response = json.createObjectNode().put("type", "response").put("command", type)
                    .put("id", command.get("id").asText()).put("success", true);
            if (type.equals("get_commands")) response.putObject("data").putArray("commands");
            if (type.equals("get_state")) {
                var data = response.putObject("data").put("sessionId", "session").put("thinkingLevel", "off")
                        .put("isStreaming", false).put("isCompacting", false).put("autoCompactionEnabled", false)
                        .put("messageCount", 0).put("pendingMessageCount", mode.equals("pending") ? 1 : 0);
                if (mode.equals("session")) data.put("sessionFile", "previous");
                data.putObject("model").put("provider", "deepseek").put("id", "deepseek-flash")
                        .put("api", "openai-completions").put("baseUrl", mode.equals("foreign-url") ? "https://invalid.example" : base);
            }
            peer.send(response.toString());
        }
        if (mode.equals("clean")) ready.get(2, TimeUnit.SECONDS);
        else failed(ready);
    }

    private static final class Peer extends Process {
        final CountDownLatch closed = new CountDownLatch(1);
        final PipedOutputStream stdin = new PipedOutputStream() {
            @Override public void close() throws IOException {
                super.close();
                closed.countDown();
            }
        };
        final PipedInputStream stdout = new PipedInputStream(65536);
        final PipedOutputStream events = new PipedOutputStream(stdout);
        final BufferedReader commands = new BufferedReader(new InputStreamReader(new PipedInputStream(stdin), UTF_8));
        private volatile boolean alive = true;

        Peer() throws IOException { }

        void send(String frames) throws IOException {
            events.write((frames + "\n").getBytes(UTF_8));
            events.flush();
        }

        @Override public InputStream getInputStream() { return stdout; }
        @Override public OutputStream getOutputStream() { return stdin; }
        @Override public InputStream getErrorStream() { return InputStream.nullInputStream(); }
        @Override public int exitValue() { if (alive) throw new IllegalThreadStateException(); return 0; }
        @Override public int waitFor() { destroy(); return 0; }
        @Override public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            if (!closed.await(timeout, unit)) return false;
            destroy();
            return true;
        }
        @Override public void destroy() {
            alive = false;
            try { events.close(); } catch (IOException e) { throw new AssertionError(e); }
        }
    }
}
