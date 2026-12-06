package kioberflaeche.story;

import kioberflaeche.util.SimpleJson;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Separate opt-in story-agent route, scoped to one project credential. */
public final class StoryAgentClient {
    public enum Operation {
        ANALYZE("analyze", "Quelle analysieren"),
        INDEX("index_context", "Quelle als Kontext speichern"),
        CONTINUE("continue", "Fortsetzung entwerfen");
        private final String wire, label;
        Operation(String wire, String label) { this.wire = wire; this.label = label; }
        public String toString() { return label; }
    }
    public record Report(String text, String contextId) {}
    public record Source(String project, String path, String text, String hash) {
        public static Source load(Path project, String relative) throws IOException {
            Path base = project.toRealPath();
            Path file = StoryWorkspace.resolve(base, relative).toRealPath();
            String path = base.relativize(file).toString().replace('\\', '/');
            if (!path.equals(relative) || StoryWorkspace.automaticCopy(path) || !Files.isRegularFile(file)) {
                throw new IOException("Bitte eine reguläre Originalquelle des Projekts wählen.");
            }
            if (Files.size(file) > 1_000_000) throw new IOException("Die Quelle überschreitet die Eingabegrenze von 1 MB.");
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (text.isBlank()) throw new IOException("Die gewählte Quelle ist leer.");
            return new Source(base.getFileName().toString(), path, text, StoryWorkspace.hash(text));
        }
    }

    private final String url;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public StoryAgentClient(String n8nBase) {
        url = n8nBase.replaceAll("/+$", "") + "/webhook/schreib-ai/story-agent/jobs";
    }

    public String submit(Source source, String projectId, String key, String token, String language,
                         String model, String instruction, boolean fantasy, boolean violence,
                         boolean intimacy, boolean archiveSteps) throws IOException, InterruptedException {
        return submit(source, projectId, key, token, language, model, instruction, fantasy, violence,
                intimacy, archiveSteps, false);
    }

    public String submit(Source source, String projectId, String key, String token, String language,
                         String model, String instruction, boolean fantasy, boolean violence,
                         boolean intimacy, boolean archiveSteps, boolean medicalReference) throws IOException, InterruptedException {
        return submit(Operation.ANALYZE, source, "", projectId, key, token, language, model, instruction,
                fantasy, violence, intimacy, archiveSteps, medicalReference);
    }

    public String submit(Operation operation, Source source, String contextId, String projectId, String key,
                         String token, String language, String model, String instruction, boolean fantasy,
                         boolean violence, boolean intimacy, boolean archiveSteps, boolean medicalReference)
            throws IOException, InterruptedException {
        return submit(operation, source, contextId, projectId, key, token, language, model, instruction,
                fantasy, violence, intimacy, archiveSteps, medicalReference, false);
    }

    public String submit(Operation operation, Source source, String contextId, String projectId, String key,
                         String token, String language, String model, String instruction, boolean fantasy,
                         boolean violence, boolean intimacy, boolean archiveSteps, boolean medicalReference, boolean moralAnalysis)
            throws IOException, InterruptedException {
        if (moralAnalysis && operation != Operation.ANALYZE) throw new IOException("Das Moralmodul ist nur für die Quellenanalyse verfügbar.");
        if (!projectId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,95}")) throw new IOException("Ungültige Projektkennung.");
        if (!contextId.isEmpty() && (operation != Operation.CONTINUE || !contextId.matches("[0-9a-f]{64}"))) {
            throw new IOException("Die Fortsetzung benötigt eine gültige Kontextkennung mit 64 Hexadezimalzeichen.");
        }
        boolean writing = operation == Operation.CONTINUE;
        if (writing && instruction.isBlank()) throw new IOException("Bitte einen Auftrag für die Fortsetzung eingeben.");
        List<Map<String,String>> modules = new ArrayList<>();
        if (operation != Operation.INDEX) {
            modules.add(Map.of("id","story-fantasy","mode",fantasy ? "on" : "off"));
            modules.add(Map.of("id","story-gewalt","mode",violence ? (writing ? "writing" : "analysis") : "off"));
            modules.add(Map.of("id","story-intimitaet","mode",intimacy ? (writing ? "writing-non-explicit" : "analysis") : "off"));
            if (medicalReference) modules.add(Map.of("id", "humanmedizin", "mode", "reference"));
            if (moralAnalysis) modules.add(Map.of("id", "story-moral", "mode", "analysis"));
        }
        Map<String,Object> spec = new LinkedHashMap<>();
        spec.put("project_id", projectId);
        spec.put("request_key", key);
        spec.put("operation", operation.wire);
        spec.put("model_id", model);
        spec.put("language", language);
        if (!instruction.isBlank()) spec.put("instruction", instruction);
        if (contextId.isEmpty()) {
            if (source == null) throw new IOException("Bitte eine gespeicherte Quelle wählen oder eine Kontextkennung eingeben.");
            spec.put("sources", List.of(Map.of("path", source.path(), "text", source.text(), "sha256", source.hash())));
        } else {
            spec.put("context_id", contextId);
        }
        spec.put("modules", modules);
        spec.put("archive_mode", archiveSteps ? "full" : "results");
        String body = StoryReviewStore.json(spec);
        if (body.getBytes(StandardCharsets.UTF_8).length > 1048576) throw new IOException("Der kodierte Auftrag überschreitet 1 MiB.");
        return checkedId(SimpleJson.asString(request("", body, token).get("id")));
    }

    public Map<String,Object> state(String id, String token) throws IOException, InterruptedException {
        return request("/" + checkedId(id), null, token);
    }

    public String report(String id, String token, Source source) throws IOException, InterruptedException {
        return render(request("/" + checkedId(id) + "/result", null, token), source);
    }

    public Report report(String id, String token, Source source, Operation operation, String expectedContext)
            throws IOException, InterruptedException {
        Map<String,Object> result = request("/" + checkedId(id) + "/result", null, token);
        if (operation == Operation.ANALYZE) return new Report(render(result, source), "");
        if (!"story.result.v1".equals(result.get("schema")) || !operation.wire.equals(result.get("operation"))) {
            throw new IOException("Die Auftragsart des Berichts stimmt nicht mit der Auswahl überein.");
        }
        var index = SimpleJson.asObject(result.get("context_index"));
        var termination = SimpleJson.asObject(result.get("termination"));
        var manifest = SimpleJson.asArray(result.get("source_manifest"));
        if (index.isEmpty() && !termination.isEmpty()) {
            return new Report("Auftrag beendet · " + termination.get("state") + "\n" + termination.get("error"), "");
        }
        String contextId = SimpleJson.asString(index.get("context_id"));
        if (!contextId.matches("[0-9a-f]{64}") || !manifest.equals(index.get("source_manifest")) || manifest.isEmpty()
                || (!expectedContext.isEmpty() && !contextId.equals(expectedContext))) {
            throw new IOException("Der Bericht passt nicht zur gebundenen Kontextkennung.");
        }
        for (Object entry : manifest) {
            var descriptor = SimpleJson.asObject(entry);
            if (!(descriptor.get("path") instanceof String path) || path.isBlank()
                    || !(descriptor.get("revision") instanceof String revision) || revision.isBlank()
                    || !SimpleJson.asString(descriptor.get("sha256")).matches("[0-9a-f]{64}")) {
                throw new IOException("Die Quellrevision im Kontextmanifest ist ungültig.");
            }
        }
        var first = SimpleJson.asObject(manifest.getFirst());
        if (expectedContext.isEmpty() && (source == null || manifest.size() != 1 || !source.hash().equals(first.get("sha256"))
                || !source.path().equals(first.get("path")))) {
            throw new IOException("Der Auftrag verwendet eine andere Quelldatei oder Revision.");
        }
        StringBuilder out = new StringBuilder("Kontextkennung · ").append(contextId).append("\n")
                .append(index.get("points")).append(" gespeicherte Abschnitte\n");
        if (!termination.isEmpty()) out.append("Teilbericht · ").append(termination.get("state")).append(" · ").append(termination.get("error")).append("\n");
        var draft = SimpleJson.asObject(result.get("draft"));
        String correctionMessage = "";
        if (!draft.isEmpty()) {
            String text = SimpleJson.asString(draft.get("text"));
            out.append("\nVorschlag\n").append(text).append("\n");
            var review = SimpleJson.asObject(draft.get("review"));
            if (!review.isEmpty()) {
                String verdict = switch (SimpleJson.asString(review.get("verdict"))) {
                    case "supported" -> "Erfüllt";
                    case "partial" -> "Teilweise erfüllt";
                    case "open" -> "Offen";
                    case "not_reviewed" -> "Keine fachliche Wertung";
                    default -> "Unbekanntes Urteil";
                };
                out.append("\nFachprüfung · ").append(verdict).append("\n")
                        .append(SimpleJson.asString(review.get("reason"))).append("\n");
                for (Object rawIssue : SimpleJson.asArray(review.get("issues"))) {
                    var issue = SimpleJson.asObject(rawIssue);
                    if (!"unexplained_object".equals(issue.get("code")) || !(issue.get("sentence") instanceof Number number)) continue;
                    String evidence = SimpleJson.asString(issue.get("quote"));
                    if (evidence.isBlank()) continue;
                    if (number.intValue() < 1 || number.doubleValue() != number.intValue() || !text.contains(evidence)) {
                        throw new IOException("Der beanstandete Gegenstandsbeleg fehlt im Entwurf.");
                    }
                    out.append("Beanstandeter Satz ").append(number.intValue()).append(" · ").append(evidence).append("\n");
                }
                var qualification = SimpleJson.asObject(review.get("qualification"));
                String quote = SimpleJson.asString(qualification.get("quote"));
                if (!quote.isBlank()) {
                    if (!text.contains(quote)) throw new IOException("Der Beleg für das Teilurteil fehlt im Entwurf.");
                    String sourceQuote = SimpleJson.asString(qualification.get("source_quote"));
                    if ("local_source_comparison".equals(qualification.get("method")) && !sourceQuote.isBlank()) {
                        if (manifest.size() == 1 && source != null && source.path().equals(first.get("path"))
                                && source.hash().equals(first.get("sha256")) && !source.text().contains(sourceQuote)) {
                            throw new IOException("Der Originalbeleg für das Teilurteil fehlt in der gebundenen Quelle.");
                        }
                        out.append("Prüfmethode · Lokaler Quellenabgleich des Storyagenten\n")
                                .append("Originalbeleg · ").append(sourceQuote).append("\n")
                                .append("Entwurfsbeleg · ").append(quote).append("\n");
                    } else {
                        out.append("Beleg · ").append(quote).append("\n");
                    }
                }
            }
            var correction = SimpleJson.asObject(draft.get("correction_outcome"));
            if ("unchanged_correction".equals(correction.get("code")) || "unchanged_invalid_replacement".equals(correction.get("code"))) {
                correctionMessage = SimpleJson.asString(correction.get("message"));
                if (!correctionMessage.isBlank()) out.append("Selbstkorrektur · ").append(correctionMessage).append("\n");
            }
        }
        for (Object raw : SimpleJson.asArray(result.get("continuation_context"))) {
            var hit = SimpleJson.asObject(raw);
            boolean bound = manifest.stream().map(SimpleJson::asObject).anyMatch(entry ->
                    entry.get("path").equals(hit.get("path")) && entry.get("revision").equals(hit.get("revision"))
                            && entry.get("sha256").equals(hit.get("sha256")));
            String excerpt = SimpleJson.asString(hit.get("text"));
            if (!bound || !(hit.get("start") instanceof Number start) || !(hit.get("end") instanceof Number end)
                    || excerpt.isEmpty() || start.doubleValue() < 0 || start.intValue() != start.doubleValue()
                    || end.intValue() != end.doubleValue() || (long)end.intValue() - start.intValue() != excerpt.codePointCount(0, excerpt.length())) {
                throw new IOException("Der verwendete Kontextabschnitt hat keine passende Quellbindung.");
            }
            if (source != null && source.hash().equals(hit.get("sha256")) && source.path().equals(hit.get("path"))) {
                if (end.intValue() > source.text().codePointCount(0, source.text().length())
                        || !source.text().substring(source.text().offsetByCodePoints(0,start.intValue()),
                        source.text().offsetByCodePoints(0,end.intValue())).equals(excerpt)) {
                    throw new IOException("Der Kontextabschnitt stimmt nicht mit der lokalen Quelle überein.");
                }
            }
            out.append("\n").append("ending".equals(hit.get("purpose")) ? "Manuskriptende" : "Fundstelle")
                    .append(" · ").append(hit.get("path")).append(" [").append(start).append("–").append(end)
                    .append("]\n").append(excerpt).append("\n");
        }
        for (Object question : SimpleJson.asArray(result.get("open_questions"))) {
            if (!correctionMessage.equals(question)) out.append("\nOffen · ").append(question);
        }
        return new Report(out.toString(), contextId);
    }

    private static String checkedId(String id) throws IOException {
        if (!id.matches("[0-9a-f]{32}")) throw new IOException("Ungültige Auftrags-ID.");
        return id;
    }

    private Map<String,Object> request(String suffix, String payload, String token) throws IOException, InterruptedException {
        if (!token.matches("[!-~]{32,1024}")) throw new IOException("Der Projektschlüssel fehlt oder hat ein ungültiges Format.");
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url + suffix)).timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json").header("Authorization", "Bearer " + token);
        if (payload == null) req.GET();
        else req.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(payload));
        var response = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() / 100 != 2) {
            String code = "";
            try {
                code = SimpleJson.asString(SimpleJson.asObject(SimpleJson.parse(response.body())).get("error"));
            } catch (IllegalArgumentException ignored) { /* proxy or service unavailable */ }
            if (!code.matches("[a-z0-9_]{1,96}")) code = "";
            throw new IOException("Storyagent HTTP " + response.statusCode() + (code.isEmpty() ? "" : " (" + code + ")"));
        }
        return SimpleJson.asObject(SimpleJson.parse(response.body()));
    }

    public static String render(Map<String,Object> result, Source source) throws IOException {
        var manifest = SimpleJson.asArray(result.get("source_manifest"));
        var termination = SimpleJson.asObject(result.get("termination"));
        boolean originalOffsets = "unicode-codepoint-half-open".equals(result.get("offset_unit"));
        // Early v1 partial reports omitted offset_unit. Each individual span is still verified against the original.
        boolean earlyPartial = !termination.isEmpty() && !result.containsKey("offset_unit");
        if (!"story.result.v1".equals(result.get("schema")) || !"analyze".equals(result.get("operation"))
                || manifest.size() != 1 || !(originalOffsets || earlyPartial)) {
            throw new IOException("Der Bericht gehört nicht zu einem Einzelquellen-Analyseauftrag.");
        }
        var revision = SimpleJson.asObject(manifest.getFirst());
        if (!(revision.get("revision") instanceof String) || !source.hash().equals(revision.get("sha256"))
                || !source.path().equals(revision.get("path"))) {
            throw new IOException("Der Auftrag verwendet eine andere Quelle oder Revision.");
        }
        StringBuilder out = new StringBuilder("Analyse · ").append(result.get("status")).append("\n")
                .append(source.path()).append(" · SHA-256 ").append(source.hash()).append("\n");
        if (!termination.isEmpty()) {
            out.append("\nTeilbericht · ").append(termination.get("state")).append("\n");
            if (termination.get("error") != null) out.append("Abbruchgrund · ").append(termination.get("error")).append("\n");
            var last = SimpleJson.asObject(termination.get("last_attempt"));
            if (!last.isEmpty()) {
                out.append("Letzter Modellschritt · ").append(last.get("step")).append(" · ").append(last.get("state")).append("\n");
                if (last.get("gateway_error") != null) out.append("Gateway · ").append(last.get("gateway_error")).append("\n");
            }
        }
        var coverage = SimpleJson.asObject(result.get("coverage"));
        if (!coverage.isEmpty()) out.append("Abschnitte · ").append(coverage.get("processed_chunks")).append(" verarbeitet, ")
                .append(coverage.get("verified_chunks")).append(" geprüft\n");
        for (Object item : SimpleJson.asArray(result.get("findings"))) {
            var f = SimpleJson.asObject(item);
            out.append("\n").append(f.get("category")).append(" · ").append(f.get("status")).append("\n").append(f.get("claim")).append("\n");
            var evidence = SimpleJson.asArray(f.get("evidence"));
            if (evidence.isEmpty()) throw new IOException("Ein Befund enthält keine Originalstelle.");
            for (Object mark : evidence) {
                var span = SimpleJson.asObject(mark);
                if (!source.hash().equals(span.get("source_sha256")) || !source.path().equals(span.get("path"))
                        || !revision.get("revision").equals(span.get("source_revision"))
                        || !(span.get("start") instanceof Number start) || !(span.get("end") instanceof Number end)) {
                    throw new IOException("Beleg und Originalrevision passen nicht zusammen.");
                }
                int n = source.text().codePointCount(0, source.text().length());
                double a = start.doubleValue(), b = end.doubleValue();
                if (!(0 <= a && a < b && b <= n && a == Math.rint(a) && b == Math.rint(b))) {
                    throw new IOException("Die Belegposition ist ungültig.");
                }
                String quote = source.text().substring(source.text().offsetByCodePoints(0, (int)a), source.text().offsetByCodePoints(0, (int)b));
                if (!quote.equals(span.get("quote"))) throw new IOException("Der Beleg stimmt nicht mit dem Original überein.");
                out.append("[").append((int)a).append("–").append((int)b).append("] „").append(quote).append("“\n");
            }
        }
        for (Object question : SimpleJson.asArray(result.get("open_questions"))) out.append("\nOffen · ").append(question);
        if (!SimpleJson.asArray(result.get("issues")).isEmpty()) out.append("\n\nPrüfbefunde\n").append(StoryReviewStore.json(result.get("issues")));
        return out.toString();
    }
}
