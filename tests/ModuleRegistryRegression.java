import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import kioberflaeche.admin.ModuleRegistry;
import kioberflaeche.agent.AgentClient;
import kioberflaeche.agent.AgentJson;
import kioberflaeche.controller.ModuleRegistryController;

import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class ModuleRegistryRegression {
    private static void verify(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static Map<String,Object> module(String id, String doc) {
        return new LinkedHashMap<>(Map.of("id", id, "name", "Modul " + id, "version", "2026.11.10",
                "apiVersion", "1.0", "state", "ready", "description", "Testmodul", "source", "src",
                "documentation", doc, "dependencies", List.of(), "interfaces", List.of("GET /status")));
    }

    public static void main(String[] args) throws Exception {
        Path audit = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(audit);
        Path backend = Files.createTempDirectory(audit, "registry-");
        Path index = Files.createDirectories(backend.resolve("tools/module-registry")).resolve("modules.json");
        Path guide = backend.resolve("guide.md");
        Files.writeString(guide, "Betriebshinweise zum Modul");
        Map<String,Object> first = module("alpha", "guide.md");
        Map<String,Object> second = module("beta", "../outside.md");
        second.put("dependencies", List.of(Map.of("id", "alpha", "apiVersion", "1.0")));
        Files.writeString(index, AgentJson.encode(Map.of("schemaVersion", 1, "modules", List.of(first, second))));
        Path snapshot = index.resolveSibling("module-status.json");
        String hash = AgentClient.sha256(Files.readAllBytes(index));
        Map<String,Object> status = new LinkedHashMap<>(Map.of("schemaVersion",1,"catalogSha256",hash,
                "observedAt",Instant.now().toString(),"modules",List.of(Map.of("id","alpha","state","running","detail","Gesundheitsprobe bestanden"))));
        Files.writeString(snapshot, AgentJson.encode(status));
        Files.writeString(audit.resolve("outside.md"), "PRIVATE_FIXTURE");
        System.setProperty("ki.moduleRegistryBackend", backend.toString());
        FutureTask<Void> exercise = new FutureTask<>(() -> {
            FXMLLoader loader = new FXMLLoader(ModuleRegistryRegression.class.getResource("/fxml/module_registry.fxml"));
            loader.load();
            var namespace = loader.getNamespace();
            ListView<?> list = (ListView<?>)namespace.get("moduleList");
            TextArea details = (TextArea)namespace.get("moduleDetails");
            TextArea documentation = (TextArea)namespace.get("documentation");
            Label runtime = (Label)namespace.get("runtimeStatus");
            Button reload = (Button)namespace.get("reloadButton");
            verify(list.getItems().size() == 2 && details.getText().contains("Integrationsbereit"), "Register initial laden");
            verify(runtime.getText().contains("running") && runtime.getText().contains("Gesundheitsprobe"), "Aktuelle Messung mit erfolgreicher Probe");
            status.put("observedAt", Instant.now().minusSeconds(310).toString());
            Files.writeString(snapshot, AgentJson.encode(status)); reload.fire();
            verify(runtime.getText().contains("unbekannt"), "Veraltete Probe");
            status.put("observedAt", Instant.now().plusSeconds(60).toString());
            Files.writeString(snapshot, AgentJson.encode(status)); reload.fire();
            verify(runtime.getText().contains("unbekannt"), "Ungültige Messzeit");
            status.put("observedAt",Instant.now().toString()); status.put("catalogSha256","0".repeat(64));
            Files.writeString(snapshot, AgentJson.encode(status)); reload.fire();
            verify(runtime.getText().contains("unbekannt"), "Messung gehört zu anderem Register");
            Files.delete(snapshot); reload.fire();
            verify(list.getItems().size()==2 && runtime.getText().contains("unbekannt"), "Modulverzeichnis ohne Betriebsmessung");
            verify(documentation.getText().equals(Files.readString(guide)), "Echte Moduldokumentation anzeigen");
            ((TextField)namespace.get("moduleFilter")).setText("BETA");
            verify(list.getItems().size() == 1 && details.getText().contains("alpha (API 1.0)"), "Filter und Abhängigkeiten");
            verify(documentation.getText().contains("außerhalb") && !documentation.getText().contains("PRIVATE_FIXTURE"), "Pfadausbruch");
            second.put("documentation", "guide.md");
            second.put("version", "2.0.0");
            Files.writeString(index, AgentJson.encode(Map.of("schemaVersion", 1, "modules", List.of(first, second))));
            ((Button)namespace.get("reloadButton")).fire();
            verify(details.getText().contains("2.0.0") && documentation.getText().equals(Files.readString(guide)), "Aktualisierte Version und Dokumentation");
            AtomicBoolean queue = new AtomicBoolean();
            ((ModuleRegistryController)loader.getController()).setOpenQueue(() -> queue.set(true));
            ((Button)namespace.get("queueButton")).fire();
            verify(queue.get(), "Queue erreichbar");
            Files.writeString(index, AgentJson.encode(Map.of("schemaVersion", 1, "modules", List.of(first, first))));
            ((Button)namespace.get("reloadButton")).fire();
            verify(list.getItems().isEmpty() && details.getText().isEmpty() && documentation.getText().isEmpty(), "Veraltete Einträge nach Registerfehler löschen");
            verify(((Label)namespace.get("registerStatus")).getText().contains("Doppelte"), "Registerfehler benennen");
            return null;
        });
        Platform.startup(exercise);
        try { exercise.get(15, TimeUnit.SECONDS); }
        finally { Platform.exit(); }
        System.out.println("PASS: register loading, filtering, versions, dependencies, documentation, containment, reload and queue navigation");
        if (args.length > 1) {
            ModuleRegistry live = new ModuleRegistry(Path.of(args[1]));
            var entries = live.load();
            verify(!entries.isEmpty(), "Betriebsregister ist leer");
            for (var entry : entries) verify(!live.documentation(entry).isBlank(), "Dokumentation fehlt: " + entry.id());
            System.out.println("PASS: " + entries.size() + " entries and documents from installed registry");
        }
    }
}
