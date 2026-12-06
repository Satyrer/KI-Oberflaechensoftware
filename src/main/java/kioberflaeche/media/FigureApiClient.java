package kioberflaeche.media;

import kioberflaeche.agent.AgentClient;
import kioberflaeche.agent.AgentJson;
import kioberflaeche.util.LimitedBody;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Collection-scoped client for the operator-configured figures-worker origin. */
public final class FigureApiClient {
    private static final int IMAGE_LIMIT = 25 * 1024 * 1024;
    private final URI origin;
    private final String token;
    private final HttpClient http;
    public FigureApiClient(String endpoint, String token) throws IOException {
        try {
            URI value = URI.create(endpoint.strip());
            boolean local = Set.of("127.0.0.1","localhost","[::1]").contains(Objects.toString(value.getHost(),""));
            if (value.getHost() == null || value.getRawUserInfo() != null || value.getRawQuery() != null || value.getRawFragment() != null
                    || !Set.of("", "/").contains(value.getRawPath()) || !(value.getScheme().equals("https") || value.getScheme().equals("http") && local)) {
                throw new IllegalArgumentException();
            }
            origin = value;
        } catch (IllegalArgumentException | NullPointerException e) { throw new IOException("Eine HTTPS-Dienstadresse oder eine lokale HTTP-Adresse ohne Pfad eingeben."); }
        if (token == null || !token.matches("[!-~]{32,512}")) throw new IOException("Ein gültiges Sammlungstoken eingeben.");
        this.token = token;
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER)
                .proxy(ProxySelector.of(null)).build();
    }

    public record Report(String jobId, String mediaId, String sha256, String status, int objects, int attributes, String ocr) {
        @Override public String toString() { return status + " · Medium " + mediaId + " · " + objects + " Objekte · "
                + attributes + " Merkmale · OCR " + ocr + "\nOriginal SHA-256: " + sha256; }
    }
    public record Hit(String jobId, String mediaId, String evidenceId, String key, String description, String reviewer) {
        @Override public String toString() { return key + " · " + description + " · " + reviewer + " · " + mediaId; }
    }
    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(origin.resolve(path)).timeout(Duration.ofSeconds(40)).header("Authorization","Bearer " + token)
                .header("Accept","application/json");
    }
    private Map<?,?> fetch(HttpRequest request) throws IOException, InterruptedException {
        var exchange = http.sendAsync(request, r -> new LimitedBody(2 * 1024 * 1024));
        HttpResponse<byte[]> response;
        try { response = exchange.get(40,TimeUnit.SECONDS); }
        catch (InterruptedException e) { exchange.cancel(true); throw e; }
        catch (ExecutionException | TimeoutException e) { exchange.cancel(true); throw new IOException("Bilddienst nicht erreichbar oder Antwort unvollständig."); }
        if (response.statusCode() != 200) throw new IOException("Bilddienst meldet HTTP " + response.statusCode()
                + (response.statusCode() == 401 ? " · Sammlungstoken prüfen." : "."));
        try { return object(AgentJson.parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(response.body())).toString())); }
        catch (RuntimeException e) { throw invalid(); }
    }

    public Report upload(Path source, String key) throws IOException, InterruptedException {
        if (!key.matches("[a-zA-Z0-9-]{1,100}") || !Files.isRegularFile(source)) throw new IOException("Bilddatei oder Uploadkennung ungültig.");
        byte[] image;
        try (InputStream stream = Files.newInputStream(source)) { image = stream.readNBytes(IMAGE_LIMIT + 1); }
        if (image.length == 0 || image.length > IMAGE_LIMIT) throw new IOException("Pro Bild sind bis zu 25 MiB zulässig.");
        Report report = report(fetch(request("/v2/images").header("Idempotency-Key",key)
                .header("Content-Type","application/octet-stream").POST(HttpRequest.BodyPublishers.ofByteArray(image)).build()));
        if (!report.sha256().equals(AgentClient.sha256(image))) throw invalid();
        return report;
    }
    public List<Report> status(String id) throws IOException, InterruptedException {
        if (!id.matches("[a-f0-9]{32}")) throw new IOException("Eine Bildauftrags-ID mit 32 Hexzeichen eingeben.");
        List<Report> result = new ArrayList<>();
        for (Object value : list(fetch(request("/v2/jobs/" + id).GET().build()).get("images"))) {
            Report item = report(object(value));
            if (!item.jobId().equals(id)) throw invalid();
            result.add(item);
        }
        if (result.isEmpty()) throw invalid();
        return List.copyOf(result);
    }
    public List<Hit> search(String query) throws IOException, InterruptedException {
        if (query.isBlank() || query.length() > 512) throw new IOException("Suchtext mit 1 bis 512 Zeichen eingeben.");
        var body = fetch(request("/v2/search?limit=20&q=" + URLEncoder.encode(query,StandardCharsets.UTF_8)).GET().build());
        List<Hit> result = new ArrayList<>();
        for (Object value : list(body.get("hits"))) {
            var row = object(value);
            result.add(new Hit(id(row,"job_id"),id(row,"media_id"),id(row,"evidence_id"),text(row,"key"),
                    text(row,"description"),text(row,"reviewer")));
        }
        if (result.size() > 20) throw invalid();
        return List.copyOf(result);
    }
    private static Report report(Map<?,?> row) throws IOException {
        var analysis = object(row.get("analysis"));
        if (!"figure-analysis.v2".equals(row.get("schema_version")) || !text(row,"source_sha256").matches("[a-f0-9]{64}")) throw invalid();
        return new Report(id(row,"job_id"),id(row,"media_id"),text(row,"source_sha256"),text(row,"job_status"),
                list(analysis.get("objects")).size(),list(analysis.get("attributes")).size(),text(analysis,"ocr_status"));
    }
    private static String id(Map<?,?> row, String key) throws IOException {
        String value = text(row,key);
        if (!value.matches("[a-f0-9]{32}")) throw invalid();
        return value;
    }
    private static String text(Map<?,?> row, String key) throws IOException {
        if (row.get(key) instanceof String text && !text.isBlank()) return text;
        throw invalid();
    }
    private static List<?> list(Object value) throws IOException { if (value instanceof List<?> list) return list; throw invalid(); }
    private static Map<?,?> object(Object value) throws IOException { if (value instanceof Map<?,?> map) return map; throw invalid(); }
    private static IOException invalid() { return new IOException("Die Antwort des Bilddienstes passt nicht zum angeforderten Vorgang."); }
}
