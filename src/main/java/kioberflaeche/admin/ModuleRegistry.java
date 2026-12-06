package kioberflaeche.admin;

import kioberflaeche.agent.AgentJson;
import kioberflaeche.agent.AgentClient;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Read-only access to the backend's versioned module register. */
public final class ModuleRegistry {
    private static final int MAX_TEXT_BYTES = 2 * 1024 * 1024;
    private final Path backend;

    public ModuleRegistry(Path backend) {
        this.backend = backend.toAbsolutePath().normalize();
    }

    public record Entry(String id, String name, String version, String apiVersion, String state,
                        String description, String source, String documentation,
                        List<Dependency> dependencies, List<String> interfaces,
                        List<String> capabilities, List<String> permissions, Observation observation) {}
    public record Dependency(String id, String apiVersion, boolean optional) {}
    public record Observation(Instant observedAt, String state, String detail) {
        public static final Duration LIFETIME = Duration.ofMinutes(5);
        public boolean currentAt(Instant now) {
            return !observedAt.isAfter(now.plusSeconds(5)) && now.isBefore(observedAt.plus(LIFETIME));
        }
    }

    public List<Entry> load() throws IOException {
        String document = readRelative("tools/module-registry/modules.json");
        Map<?, ?> root = object(AgentJson.parse(document));
        if (!BigDecimal.ONE.equals(root.get("schemaVersion"))) {
            throw new IOException("Unbekannte Registerversion.");
        }
        List<Entry> entries = new ArrayList<>();
        Map<String,Observation> observations = readObservations(AgentClient.sha256(document.getBytes(StandardCharsets.UTF_8)));
        Set<String> ids = new HashSet<>();
        for (Object item : list(root, "modules")) {
            Map<?, ?> row = object(item);
            String id = field(row, "id");
            if (!ids.add(id)) throw new IOException("Doppelte Modulkennung: " + id);
            List<Dependency> dependencies = new ArrayList<>();
            for (Object value : list(row, "dependencies")) {
                Map<?, ?> dependency = object(value);
                dependencies.add(new Dependency(field(dependency, "id"), field(dependency, "apiVersion"), Boolean.TRUE.equals(dependency.get("optional"))));
            }
            entries.add(new Entry(id, field(row, "name"), field(row, "version"), field(row, "apiVersion"),
                    field(row, "state"), field(row, "description"), field(row, "source"), field(row, "documentation"),
                    List.copyOf(dependencies), strings(list(row, "interfaces")), strings(row.containsKey("capabilities") ? list(row, "capabilities") : List.of()),
                    strings(row.containsKey("permissions") ? list(row, "permissions") : List.of()), observations.get(id)));
        }
        return List.copyOf(entries);
    }

    private Map<String,Observation> readObservations(String catalogHash) {
        try {
            var snapshot = object(AgentJson.parse(readRelative("tools/module-registry/module-status.json")));
            if (!BigDecimal.ONE.equals(snapshot.get("schemaVersion")) || !catalogHash.equals(snapshot.get("catalogSha256"))) return Map.of();
            Instant stamp = Instant.parse(field(snapshot, "observedAt"));
            Map<String,Observation> readings = new HashMap<>();
            for (Object value : list(snapshot, "modules")) {
                var row = object(value);
                String detail = row.get("detail") instanceof String text ? text : "";
                Observation reading = new Observation(stamp, field(row, "state"), detail);
                if (readings.putIfAbsent(field(row, "id"), reading) != null) return Map.of();
            }
            return readings;
        } catch (IOException | IllegalArgumentException | DateTimeParseException error) {
            return Map.of();
        }
    }

    public String documentation(Entry module) throws IOException {
        String file = module.documentation().toLowerCase(Locale.ROOT);
        if (!file.endsWith(".md") && !file.endsWith(".txt") && !file.endsWith(".rst")) {
            throw new IOException("Die Dokumentation muss als lokale Textdatei vorliegen.");
        }
        return readRelative(module.documentation());
    }

    private String readRelative(String name) throws IOException {
        Path base = backend.toRealPath();
        Path relative = Path.of(name);
        Path candidate = base.resolve(relative).normalize();
        if (relative.getRoot() != null || !candidate.startsWith(base)) {
            throw new IOException("Pfad außerhalb des Backendprojekts.");
        }
        Path actual = candidate.toRealPath();
        if (!actual.startsWith(base) || !Files.isRegularFile(actual)) {
            throw new IOException("Ungültiger Dateiverweis im Register.");
        }
        try (InputStream input = Files.newInputStream(actual)) {
            byte[] bytes = input.readNBytes(MAX_TEXT_BYTES + 1);
            if (bytes.length > MAX_TEXT_BYTES) throw new IOException("Datei überschreitet das Leselimit von 2 MiB.");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    private static Map<?, ?> object(Object value) throws IOException {
        if (value instanceof Map<?, ?> map) return map;
        throw new IOException("Objekt im Modulregister erwartet.");
    }

    private static String field(Map<?, ?> row, String key) throws IOException {
        if (row.get(key) instanceof String value && !value.isBlank()) return value;
        throw new IOException("Fehlendes Textfeld im Register: " + key);
    }

    private static List<?> list(Map<?, ?> row, String key) throws IOException {
        if (row.get(key) instanceof List<?> value) return value;
        throw new IOException("Fehlende Liste im Register: " + key);
    }

    private static List<String> strings(List<?> values) throws IOException {
        List<String> result = new ArrayList<>();
        for (Object value : values) {
            if (!(value instanceof String text)) throw new IOException("Textwert im Register erwartet.");
            result.add(text);
        }
        return List.copyOf(result);
    }
}
