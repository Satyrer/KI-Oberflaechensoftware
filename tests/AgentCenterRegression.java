import kioberflaeche.agent.N8nJobClient;
import kioberflaeche.story.StoryAgentClient;
import com.sun.net.httpserver.HttpServer;
import kioberflaeche.document.DocumentPipeline;
import kioberflaeche.system.AgentenraumClient;
import kioberflaeche.system.BlenderWerkzeugClient;
import kioberflaeche.system.OperatorSettings;
import kioberflaeche.system.PowerShellScript;
import kioberflaeche.util.SimpleJson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Auftragszentrale, Agentenraum und Dokumentstrecke mit lokalem Testserver. */
public final class AgentCenterRegression {
    private static int passed;
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        passed++;
    }
    private interface Throwing { void run() throws Exception; }
    private static void rejected(Throwing t, String what) throws Exception {
        try { t.run(); throw new AssertionError("Ablehnung erwartet: " + what); }
        catch (IOException | IllegalArgumentException expected) { passed++; }
    }

    public static void main(String[] args) throws Exception {
        Path audit = Path.of(args[0]);
        var server = HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            boolean compatible = "HTTP/1.1".equals(exchange.getProtocol()) &&
                    !exchange.getRequestHeaders().containsKey("Upgrade");
            byte[] body = "{\"state\":\"running\"}".getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(compatible ? 200 : 426, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            String key = "testzugang".repeat(5);
            var state = new StoryAgentClient(base).state("a".repeat(32), key);
            check("running".equals(state.get("state")), "Story nutzt HTTP/1.1 ohne h2c-Upgrade");
            check(new N8nJobClient(base, N8nJobClient.Agent.SPORT).health(key).ok(),
                    "Sport nutzt HTTP/1.1 ohne h2c-Upgrade");
        } finally {
            server.stop(0);
        }
        // PowerShell-Werte bleiben Literale
        String cmd = PowerShellScript.command(Path.of("C:\\x\\Skript.ps1"), List.<String[]>of(new String[]{"Eingabe", "a'; Remove-Item C:\\ -Recurse; '"}));
        check(cmd.contains("-Eingabe 'a''; Remove-Item C:\\ -Recurse; '''"), "Hochkomma wird verdoppelt");
        rejected(() -> PowerShellScript.command(Path.of("x.ps1"), List.<String[]>of(new String[]{"A B", "x"})), "Parametername mit Leerzeichen");
        // Agentenraum nur feste Aktionen
        AgentenraumClient room = new AgentenraumClient(Path.of("gibt-es-nicht.ps1"));
        rejected(() -> room.run("rm", null), "unbekannte Aktion");
        rejected(() -> room.run("stop", "alles"), "unbekannter Agent");
        rejected(() -> room.run("status", null), "fehlendes Skript");
        // Blender: nur feste Operationen
        Map<String, Object> order = BlenderWerkzeugClient.order(List.of("pruefen", "rendern"), 512, "Test");
        check(SimpleJson.asArray(order.get("schritte")).size() == 2, "zwei Schritte");
        rejected(() -> BlenderWerkzeugClient.order(List.of("python"), 512, "x"), "freie Operation");
        rejected(() -> BlenderWerkzeugClient.order(List.of(), 512, "x"), "leerer Auftrag");
        // n8n: Schlüssel und IDs werden vor dem Netz geprüft
        N8nJobClient story = new N8nJobClient("http://127.0.0.1:9", N8nJobClient.Agent.STORY);
        rejected(() -> story.list("kurz"), "zu kurzer Schlüssel");
        rejected(() -> story.status("../../etc", "x".repeat(40)), "ungültige Auftrags-ID");
        rejected(() -> story.submit("[1,2]", "x".repeat(40)), "kein JSON-Objekt");
        rejected(() -> new N8nJobClient("http://127.0.0.1:9", N8nJobClient.Agent.SPORT).knowledge("{}", "x".repeat(40)), "Sport ohne Wissensroute");
        // Dokumentstrecke mit der echten Hafenlicht-Probe vom 21.11.
        Path probe = Path.of("C:\\KI Arbeitsbereich\\00_Auswertungen und Ausgaben\\00_Auswertungen\\2026-11-21-Story-Dokumentstrecke");
        Path pkg = audit.resolve("hafenlicht-" + System.nanoTime());
        Files.createDirectories(pkg);
        Files.copy(probe.resolve("Hafenlicht.pdf"), pkg.resolve("Hafenlicht.pdf"));
        Files.copy(probe.resolve("Pruefbericht.json"), pkg.resolve("Pruefbericht.json"));
        DocumentPipeline.Inspection ins = DocumentPipeline.read(pkg, pkg.resolve("Hafenlicht.pdf"));
        check(ins.pageCount() == 1 && ins.pages().get(1).stream().anyMatch(v -> v.view().equals("ocr")), "Seite 1 mit OCR-Fassung");
        check(ins.findings().isEmpty() && ins.limitations().contains("native_geometry_approximate"), "Einschränkungen gelesen");
        OperatorSettings s = OperatorSettings.load();
        DocumentPipeline pipeline = new DocumentPipeline(s.documentRunner(), audit, s.python());
        rejected(() -> pipeline.prepare(ins, Map.of(1, "erfunden"), "Regression", "story-abnahme", "regr-x", "x"), "nicht vorhandene Fassung");
        rejected(() -> pipeline.prepare(ins, Map.of(1, "ocr"), " ", "story-abnahme", "regr-x", "x"), "fehlender Prüfername");
        DocumentPipeline.Orders o = pipeline.prepare(ins, Map.of(1, "ocr"), "Regression AgentCenter", "story-abnahme",
                "regression-hafenlicht", "Setze am Ende des Kapitels in zwei Sätzen fort.");
        Map<String, Object> index = SimpleJson.asObject(SimpleJson.parse(o.indexBody()));
        Map<String, Object> cont = SimpleJson.asObject(SimpleJson.parse(o.continueBody()));
        check("index_context".equals(index.get("operation")) && "continue".equals(cont.get("operation")), "beide Operationen");
        Map<String, Object> src = SimpleJson.asObject(SimpleJson.asArray(index.get("sources")).getFirst());
        Map<String, Object> earlier = SimpleJson.asObject(SimpleJson.asObject(SimpleJson.parse(
                Files.readString(probe.resolve("Eingabebindung.json"), StandardCharsets.UTF_8))).get("source"));
        check(src.get("sha256").equals(earlier.get("sha256")) && src.get("revision").equals(earlier.get("revision")),
                "gleicher gebundener Text und gleiche Revision wie in der Probe vom 21.11.");
        check(Files.exists(pkg.resolve("Sichtentscheidung.json")) && Files.exists(pkg.resolve("Eingabebindung.json")), "Belege im Paket");
        rejected(() -> pipeline.prepare(ins, Map.of(1, "native"), "Regression AgentCenter", "story-abnahme",
                "regression-hafenlicht", "Setze am Ende des Kapitels in zwei Sätzen fort."), "geänderte Sichtauswahl");
        rejected(() -> pipeline.prepare(ins, Map.of(1, "ocr"), "Andere Prüferin", "story-abnahme",
                "regression-hafenlicht", "Setze am Ende des Kapitels in zwei Sätzen fort."), "abweichender Prüfer");
        check(o.continueBody().equals(Files.readString(pkg.resolve("Fortsetzungsauftrag.json"))),
                "erneute Auswahl lässt den gebundenen Auftrag intakt");
        // Ausgetauschtes Original wird abgewiesen
        Files.writeString(pkg.resolve("Hafenlicht.pdf"), "anderer Inhalt");
        rejected(() -> DocumentPipeline.read(pkg, pkg.resolve("Hafenlicht.pdf")), "ausgetauschtes Original");
        System.out.println("AgentCenterRegression: " + passed + " Prüfungen bestanden");
    }
}
