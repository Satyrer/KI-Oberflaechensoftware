package kioberflaeche.system;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Lokale Pfade für Betriebswerkzeuge (Agentenraum, Blender, Dokumentstrecke). Keine Zugangsdaten. */
public record OperatorSettings(Path agentenraumScript, Path blenderScript, Path documentRunner, Path documentStore,
                               Path blenderStore, String python, Path storyTokenFile, Path sportTokenFile) {
    private static final String ROOT = "C:\\KI Arbeitsbereich";

    public static OperatorSettings load() {
        Properties p = new Properties();
        for (Path candidate : new Path[]{Path.of("config/local.properties"),
                Path.of(ROOT, "Eigene AI", "Projekt", "KI Oberflaechensoftware", "config", "local.properties")}) {
            if (Files.isRegularFile(candidate)) {
                try (Reader r = Files.newBufferedReader(candidate, StandardCharsets.UTF_8)) {
                    p.load(r);
                    break;
                } catch (IOException ignored) { /* Standardwerte verwenden */ }
            }
        }
        Path tools = Path.of(ROOT, "Eigene AI", "Projekt", "eigene-ai-rag", "tools", "agentenraum");
        Path out = Path.of(ROOT, "00_Auswertungen und Ausgaben", "00_Ausgaben");
        return new OperatorSettings(
                path(p, "agentenraum.script", tools.resolve("Agentenraum.ps1")),
                path(p, "werkzeug.blender.script", tools.resolve("Blender.ps1")),
                path(p, "dokument.runner", Path.of(ROOT, "00_Auswertungen und Ausgaben", "00_Testumgebung", "Runner", "Storydokument")),
                path(p, "dokument.ablage", out.resolve("Desktop-Dokumentstrecke")),
                path(p, "werkzeug.blender.ablage", out.resolve("Desktop-Blender")),
                p.getProperty("python.command", "python").trim(),
                optional(p, "agent.story.tokenFile"),
                optional(p, "agent.sport.tokenFile"));
    }

    private static Path path(Properties p, String key, Path fallback) {
        String v = p.getProperty(key, "").trim();
        return v.isEmpty() ? fallback : Path.of(v);
    }

    private static Path optional(Properties p, String key) {
        String v = p.getProperty(key, "").trim();
        return v.isEmpty() ? null : Path.of(v);
    }

    /** Liest einen Projektschlüssel aus einer lokalen Datei; der Wert wird nie protokolliert. */
    public static String readToken(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) return "";
        if (Files.size(file) > 4096) throw new IOException("Schlüsseldatei ist zu groß.");
        return Files.readString(file, StandardCharsets.UTF_8).trim();
    }
}
