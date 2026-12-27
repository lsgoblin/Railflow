package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
@Profile("web")
public class PiProcessManager {
    static final List<String> TOOLS = List.of("search_city", "search_station", "search_trains");
    private final ObjectMapper json;
    private final String node, cli, agentDir, work;

    public PiProcessManager(ObjectMapper json, @Value("${RAILFLOW_PI_NODE:}") String node,
                            @Value("${RAILFLOW_PI_CLI:}") String cli,
                            @Value("${RAILFLOW_AGENT_DIR:}") String agentDir,
                            @Value("${RAILFLOW_PI_WORK:}") String work) {
        this.json = json;
        this.node = node;
        this.cli = cli;
        this.agentDir = agentDir;
        this.work = work;
    }

    public PiRpcClient start(String origin, String token, String model) throws IOException {
        if (origin == null || !origin.matches("http://127\\.0\\.0\\.1:[1-9][0-9]{0,4}")
                || Integer.parseInt(origin.substring(origin.lastIndexOf(':') + 1)) > 65535
                || token == null || !token.matches("[A-Za-z0-9._~-]+") || !"deepseek-flash".equals(model)) {
            throw new IOException("Invalid Pi channel");
        }
        Path executable = absolute(node).toRealPath();
        Path entry = absolute(cli).toRealPath();
        // A running first-generation server reads the original directory on every turn.
        Path resources = absolute(agentDir).toRealPath().resolve("v2");
        if (!List.of("node", "node.exe").contains(executable.getFileName().toString())
                || !Files.isExecutable(executable) || !entry.endsWith("dist/bundle/cli.js")
                || !Files.isRegularFile(entry)) throw new IOException("Invalid Pi executable");
        Path pkg = entry.getParent().getParent().getParent();
        JsonNode manifest = json.readTree(resource(pkg, "package.json").toFile());
        if (!"@earendil-works/pi-coding-agent".equals(manifest.path("name").textValue())
                || !"1.6.1".equals(manifest.path("version").textValue())) throw new IOException("Unsupported Pi version");
        Path extension = resource(resources, "extensions/railflow.ts");
        String system = Files.readString(resource(resources, "SYSTEM.md"));
        String skill = Files.readString(resource(resources, "skills/railway-planning/SKILL.md"));
        if (system.isBlank() || skill.isBlank()) throw new IOException("Empty Pi resource");

        Path root = Files.createDirectories(absolute(work)).toRealPath();
        Path run = Files.createTempDirectory(root, "pi-");
        PiRpcClient client = null;
        try {
            // Short-circuit Pi's parent .agents/skills discovery without granting parent access.
            Files.createDirectories(run.resolve(".pi/skills"));
            Path config = Files.createDirectory(run.resolve("agent"));
            Path prompt = Files.writeString(run.resolve("system.md"), system + "\n\n" + skill);
            String baseUrl = origin + "/api/agent/model";
            json.writeValue(config.resolve("models.json").toFile(),
                    Map.of("providers", Map.of("deepseek", Map.of("baseUrl", baseUrl))));
            List<String> args = new ArrayList<>(List.of(executable.toString(), "--permission",
                    "--allow-fs-read=" + pkg, "--allow-fs-read=" + extension,
                    "--allow-fs-read=" + run, "--allow-fs-write=" + run));
            // Never inherit PATH, NODE_OPTIONS, credentials, proxy or user configuration.
            ProcessBuilder builder = new ProcessBuilder(args).directory(run.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            Map<String, String> env = builder.environment();
            env.clear();
            if (System.getenv("SystemRoot") != null) env.put("SystemRoot", System.getenv("SystemRoot"));
            for (String key : List.of("HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "TEMP", "TMP", "TMPDIR")) {
                env.put(key, run.toString());
            }
            env.put("PI_CODING_AGENT_DIR", config.toString());
            env.put("PI_OFFLINE", "1");
            args.add("--version");
            checkNode(builder.start());
            args.remove(args.size() - 1);
            args.addAll(List.of(entry.toString(), "--mode", "rpc", "--offline", "--no-session", "--no-approve",
                    "--no-builtin-tools", "--no-mcp", "--no-extensions", "--no-skills", "--no-context-files",
                    "--no-prompt-templates", "--no-themes", "--tools", String.join(",", TOOLS),
                    "-e", extension.toString(), "--system-prompt", prompt.toString(),
                    "--provider", "deepseek", "--model", model, "--thinking", "off"));
            env.put("RAILFLOW_ORIGIN", origin);
            env.put("RAILFLOW_TOKEN", token);
            env.put("DEEPSEEK_API_KEY", token);
            client = new PiRpcClient(json, builder.start(), run);
            client.handshake(baseUrl, model);
            return client;
        } catch (IOException | RuntimeException failure) {
            if (client != null) client.close();
            else cleanup(run);
            throw failure;
        }
    }

    private static Path absolute(String path) throws IOException {
        try {
            if (path != null && !path.contains("*") && Path.of(path).isAbsolute()) return Path.of(path);
        } catch (InvalidPathException ignored) {
            // Configuration failures disable only the chat entry point.
        }
        throw new IOException("Configure absolute Pi paths");
    }

    private static Path resource(Path root, String name) throws IOException {
        Path file = root.resolve(name);
        if (!file.toRealPath().equals(file) || !Files.isRegularFile(file) || Files.size(file) == 0
                || Files.size(file) > 262144) throw new IOException("Invalid Pi resource");
        return file;
    }

    private static void checkNode(Process process) throws IOException {
        try (var output = process.getInputStream()) {
            process.getOutputStream().close();
            if (!process.waitFor(3, TimeUnit.SECONDS) || process.exitValue() != 0
                    || !"v24.10.0".equals(new String(output.readNBytes(32), UTF_8).strip())) {
                throw new IOException("Unsupported Node runtime");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Pi startup interrupted");
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    static void cleanup(Path run) {
        try (var files = Files.walk(run)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        } catch (IOException e) {
            System.getLogger(PiProcessManager.class.getName()).log(System.Logger.Level.WARNING, "Pi workspace cleanup failed");
        }
    }
}
