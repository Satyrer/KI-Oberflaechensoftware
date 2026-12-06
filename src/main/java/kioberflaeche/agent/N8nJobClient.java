package kioberflaeche.agent;

import kioberflaeche.util.SimpleJson;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Gemeinsamer Auftragsclient für die n8n-Einstiege von Story- und Sportagent.
 * Routen: {base}/webhook/schreib-ai/{agent}/jobs[/id[/result|/events|/cancel|/resume]], health, knowledge/query.
 */
public final class N8nJobClient {
    public enum Agent {
        STORY("story-agent", "Storyagent"), SPORT("sport", "Sportagent");
        public final String route, label;
        Agent(String route, String label) { this.route = route; this.label = label; }
        public String toString() { return label; }
    }

    /** Antwort mit HTTP-Status; Fehlercodes des Dienstes bleiben sichtbar. */
    public record Reply(int status, Object body) {
        public boolean ok() { return status / 100 == 2; }
        public Map<String, Object> object() { return SimpleJson.asObject(body); }
        public String error() {
            if (body instanceof Map<?, ?> m && m.get("error") instanceof String s && s.matches("[a-z0-9_]{1,96}")) return s;
            return "";
        }
        public String describe() { return "HTTP " + status + (error().isEmpty() ? "" : " (" + error() + ")"); }
    }

    private final String base;
    private final Agent agent;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public N8nJobClient(String n8nBase, Agent agent) {
        this.base = n8nBase.replaceAll("/+$", "") + "/webhook/schreib-ai/" + agent.route;
        this.agent = agent;
    }

    public Agent agent() { return agent; }

    public Reply health(String token) throws IOException, InterruptedException { return call("GET", "/health", null, token); }
    public Reply list(String token) throws IOException, InterruptedException { return call("GET", "/jobs", null, token); }
    public Reply status(String id, String token) throws IOException, InterruptedException { return call("GET", "/jobs/" + checked(id), null, token); }
    public Reply result(String id, String token) throws IOException, InterruptedException { return call("GET", "/jobs/" + checked(id) + "/result", null, token); }
    public Reply events(String id, String token) throws IOException, InterruptedException { return call("GET", "/jobs/" + checked(id) + "/events", null, token); }
    public Reply cancel(String id, String token) throws IOException, InterruptedException { return call("POST", "/jobs/" + checked(id) + "/cancel", "{}", token); }

    /** Fertig gebundener Auftrag (z. B. aus der Dokumentstrecke); der Dienst prüft Inhalt und Grenzen. */
    public Reply submit(String jsonBody, String token) throws IOException, InterruptedException {
        Object parsed = SimpleJson.parse(jsonBody);
        if (!(parsed instanceof Map<?, ?>)) throw new IOException("Der Auftrag muss ein JSON-Objekt sein.");
        return call("POST", "/jobs", jsonBody, token);
    }

    public Reply knowledge(String jsonBody, String token) throws IOException, InterruptedException {
        if (agent != Agent.STORY) throw new IOException("Der n8n-Einstieg dieses Agenten bietet keine Wissensabfrage.");
        return call("POST", "/knowledge/query", jsonBody, token);
    }

    public static List<Object> jobs(Reply list) {
        Object body = list.body();
        if (body instanceof List<?> l) return SimpleJson.asArray(l);
        Map<String, Object> m = SimpleJson.asObject(body);
        return SimpleJson.asArray(m.getOrDefault("jobs", m.getOrDefault("items", List.of())));
    }

    static String checked(String id) throws IOException {
        if (id == null || !id.matches("[0-9a-f]{32}")) throw new IOException("Ungültige Auftrags-ID.");
        return id;
    }

    private Reply call(String method, String suffix, String body, String token) throws IOException, InterruptedException {
        if (token == null || !token.matches("[!-~]{32,1024}")) throw new IOException("Projektschlüssel fehlt oder hat ein ungültiges Format.");
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + suffix)).timeout(Duration.ofSeconds(40))
                .header("Accept", "application/json").header("Authorization", "Bearer " + token);
        if (body == null) req.GET();
        else req.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        HttpResponse<String> response = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        Object parsed = null;
        try {
            parsed = response.body().isBlank() ? null : SimpleJson.parse(response.body());
        } catch (IllegalArgumentException ignored) { /* kein JSON, z. B. Proxyfehler */ }
        return new Reply(response.statusCode(), parsed);
    }
}
