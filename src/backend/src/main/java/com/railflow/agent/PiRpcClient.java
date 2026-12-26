package com.railflow.agent;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static java.nio.charset.StandardCharsets.UTF_8;

/** One isolated Pi RPC stream, with at most one active prompt. Never replay a failed command. */
public final class PiRpcClient implements AutoCloseable {
    static final int FRAME_LIMIT = 1024 * 1024;
    private static final JsonNode EOF = MissingNode.getInstance();
    private final ObjectMapper json;
    private final ObjectReader frames;
    private final Process process;
    private final Path run;
    private final ArrayBlockingQueue<JsonNode> input = new ArrayBlockingQueue<>(16);
    private final ArrayBlockingQueue<JsonNode> output = new ArrayBlockingQueue<>(8);
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Thread reader, writer;
    private long sequence;

    PiRpcClient(ObjectMapper json, Process process, Path run) {
        this.json = json;
        this.frames = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
        this.process = process;
        this.run = run;
        reader = startThread("pi-stdout", this::readFrames);
        writer = startThread("pi-stdin", this::writeFrames);
    }

    private static Thread startThread(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private void readFrames() {
        try (var in = new BufferedInputStream(process.getInputStream())) {
            byte[] buffer = new byte[FRAME_LIMIT];
            while (!closed.get()) input.put(readFrame(in, buffer));
        } catch (IOException | RuntimeException e) {
            // Never retain or forward malformed frames, which can contain credentials or prompts.
            input.clear();
            input.offer(EOF);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private JsonNode readFrame(InputStream in, byte[] buffer) throws IOException {
        int length = 0;
        for (int b; (b = in.read()) != '\n'; ) {
            require(b >= 0 && length < buffer.length);
            buffer[length++] = (byte) b;
        }
        if (length > 0 && buffer[length - 1] == '\r') length--;
        String text = UTF_8.newDecoder().decode(ByteBuffer.wrap(buffer, 0, length)).toString();
        JsonNode frame = frames.readTree(text);
        require(frame != null && frame.isObject() && frame.path("type").isTextual());
        return frame;
    }

    private void writeFrames() {
        try (var out = process.getOutputStream()) {
            var codec = json.writer().without(SerializationFeature.INDENT_OUTPUT);
            for (JsonNode command; (command = output.take()) != EOF; ) {
                byte[] line = codec.writeValueAsBytes(command);
                require(line.length <= FRAME_LIMIT);
                out.write(line);
                out.write('\n');
                out.flush();
            }
        } catch (IOException | RuntimeException e) {
            input.clear();
            input.offer(EOF);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private JsonNode receive(long deadline) throws IOException {
        try {
            long left = deadline - System.nanoTime();
            require(!closed.get() && left > 0);
            JsonNode frame = input.poll(left, TimeUnit.NANOSECONDS);
            require(frame != null && frame != EOF && !closed.get());
            return frame;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Pi RPC interrupted");
        }
    }

    private ObjectNode command(String type) {
        return json.createObjectNode().put("type", type).put("id", Long.toString(++sequence));
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Pi RPC failed");
    }

    private static void response(JsonNode frame, String id, String command) throws IOException {
        require("response".equals(frame.path("type").textValue()) && id.equals(frame.path("id").textValue())
                && command.equals(frame.path("command").textValue()) && frame.path("success").isBoolean()
                && frame.get("success").booleanValue());
    }

    void handshake(String baseUrl, String model) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        for (String type : new String[]{"set_auto_retry", "set_auto_compaction", "get_commands", "get_state"}) {
            ObjectNode cmd = command(type);
            if (type.startsWith("set_")) cmd.put("enabled", false);
            require(output.offer(cmd));
            JsonNode frame = receive(deadline);
            response(frame, cmd.get("id").textValue(), type);
            JsonNode state = frame.path("data");
            if (type.equals("get_commands")) require(state.path("commands").isArray() && state.get("commands").isEmpty());
            if (type.equals("get_state")) {
                JsonNode selected = state.path("model");
                require("deepseek".equals(selected.path("provider").textValue()) && model.equals(selected.path("id").textValue())
                        && "openai-completions".equals(selected.path("api").textValue())
                        && baseUrl.equals(selected.path("baseUrl").textValue()) && "off".equals(state.path("thinkingLevel").textValue())
                        && !state.has("sessionFile") && !state.has("sessionName") && !state.path("sessionId").asText("").isBlank()
                        && state.path("messageCount").equals(json.getNodeFactory().numberNode(0))
                        && state.path("pendingMessageCount").equals(json.getNodeFactory().numberNode(0))
                        && isFalse(state, "isStreaming") && isFalse(state, "isCompacting") && isFalse(state, "autoCompactionEnabled"));
            }
        }
    }

    private static boolean isFalse(JsonNode node, String key) {
        return node.path(key).isBoolean() && !node.get(key).booleanValue();
    }

    public String prompt(String message, Consumer<JsonNode> events) throws IOException {
        require(message != null && message.startsWith("{") && !closed.get() && busy.compareAndSet(false, true));
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(75);
            ObjectNode cmd = command("prompt").put("message", message);
            require(process.isAlive() && input.isEmpty() && output.offer(cmd));
            boolean accepted = false, ended = false, settled = false;
            String answer = null;
            Map<String, String> running = new HashMap<>();
            while (!settled || !accepted) {
                JsonNode frame = receive(deadline);
                String type = frame.get("type").textValue();
                if (type.equals("response")) {
                    response(frame, cmd.get("id").textValue(), "prompt");
                    require(!accepted && "started".equals(frame.path("data").path("disposition").textValue()));
                    accepted = true;
                    continue;
                }
                require(!settled && !frame.has("id") && (!ended || type.equals("agent_settled")));
                switch (type) {
                    case "agent_start", "turn_start", "message_start", "turn_end" -> { }
                    case "message_update" -> {
                        JsonNode update = frame.path("assistantMessageEvent");
                        if ("text_delta".equals(update.path("type").textValue())) {
                            require(update.path("delta").isTextual());
                            events.accept(frame);
                        }
                    }
                    case "message_end" -> {
                        JsonNode msg = frame.path("message");
                        switch (msg.path("role").asText()) {
                            case "assistant" -> answer = assistantText(msg);
                            case "system" -> checkTools(msg);
                            case "user" -> { }
                            case "toolResult" -> require(isFalse(msg, "isError") && PiProcessManager.TOOLS.contains(msg.path("toolName").asText()));
                            default -> throw new IOException("Unexpected Pi message");
                        }
                    }
                    case "tool_execution_start", "tool_execution_update", "tool_execution_end" -> {
                        String name = frame.path("toolName").asText("");
                        String id = frame.path("toolCallId").asText("");
                        require(PiProcessManager.TOOLS.contains(name) && !id.isBlank());
                        if (type.equals("tool_execution_start")) require(running.putIfAbsent(id, name) == null);
                        else if (type.equals("tool_execution_end")) require(running.remove(id, name) && isFalse(frame, "isError"));
                        else require(name.equals(running.get(id)));
                        events.accept(frame);
                    }
                    case "agent_end" -> {
                        require(isFalse(frame, "willRetry") && running.isEmpty() && answer != null);
                        ended = true;
                    }
                    case "agent_settled" -> {
                        require(ended && isFalse(frame, "aborted"));
                        settled = true;
                    }
                    default -> throw new IOException("Unexpected Pi event");
                }
            }
            require(!closed.get() && process.isAlive());
            return answer;
        } catch (IOException | RuntimeException e) {
            close();
            throw e;
        } finally {
            busy.set(false);
        }
    }

    private static void checkTools(JsonNode message) throws IOException {
        Set<String> names = new HashSet<>();
        for (JsonNode tool : message.path("toolsAdded")) require(names.add(tool.path("name").asText()));
        require(names.equals(Set.copyOf(PiProcessManager.TOOLS)) && !message.has("toolsRemoved"));
    }

    private static String assistantText(JsonNode message) throws IOException {
        String reason = message.path("stopReason").asText();
        require(reason.equals("stop") || reason.equals("toolUse"));
        StringBuilder text = new StringBuilder();
        boolean calls = false;
        require(message.path("content").isArray());
        for (JsonNode part : message.get("content")) {
            switch (part.path("type").asText()) {
                case "text" -> {
                    require(part.path("text").isTextual());
                    text.append(part.get("text").textValue());
                }
                case "toolCall" -> {
                    require(PiProcessManager.TOOLS.contains(part.path("name").asText()));
                    calls = true;
                }
                case "thinking" -> { }
                default -> throw new IOException("Unexpected Pi content");
            }
        }
        require(calls == reason.equals("toolUse") && (calls || !text.toString().isBlank()));
        return calls ? null : text.toString();
    }

    public void abort() {
        shutdown(true);
    }

    @Override
    public void close() {
        shutdown(false);
    }

    // A concurrent close must wait for abort to finish reaping before returning a process permit.
    private synchronized void shutdown(boolean abort) {
        if (!closed.compareAndSet(false, true)) return;
        input.clear();
        input.offer(EOF);
        output.clear();
        // Abort acknowledgement may follow settlement: discard this process, never reuse it.
        if (abort) output.offer(json.createObjectNode().put("type", "abort").put("id", "abort"));
        output.offer(EOF);
        try {
            if (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                process.waitFor(1, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        } finally {
            reader.interrupt();
            writer.interrupt();
            if (process.isAlive()) process.onExit().thenRun(() -> PiProcessManager.cleanup(run));
            else PiProcessManager.cleanup(run);
        }
    }
}
