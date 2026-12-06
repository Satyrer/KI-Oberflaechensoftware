package kioberflaeche.document;

import kioberflaeche.story.StoryReviewStore;
import kioberflaeche.system.PowerShellScript;
import kioberflaeche.util.SimpleJson;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

/**
 * Dokumentstrecke (UI-02): Original prüfen (Dokumentworker im netzlosen VM-Container), seitenweise Textfassung
 * wählen, Sichtentscheidung binden und daraus Index- und Fortsetzungsauftrag für den Storyagenten erzeugen.
 * Verwendet unverändert den Runner unter 00_Testumgebung/Runner/Storydokument.
 */
public final class DocumentPipeline {
    public static final Set<String> FORMATS = Set.of("txt", "md", "pdf", "png", "jpg", "jpeg", "tif", "tiff");
    public static final String CONFIRMATION = "release-reviewed-text";

    public record PageView(int page, String view, String text) {}
    public record Inspection(Path packageDir, Path original, String sourceSha256, int pageCount,
                             Map<Integer, List<PageView>> pages, List<String> limitations, List<Object> findings) {}
    public record Orders(Path packageDir, String indexBody, String continueBody, Map<String, Object> binding) {}

    private final Path runner;
    private final Path store;
    private final String python;

    public DocumentPipeline(Path runner, Path store, String python) {
        this.runner = runner; this.store = store; this.python = python;
    }

    public static String sha256(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (var in = Files.newInputStream(file)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** Legt ein Berichtspaket an, kopiert das Original hinein und lässt es vom Dokumentworker prüfen. */
    public Inspection inspect(Path source, String label) throws IOException, InterruptedException {
        String name = source.getFileName().toString();
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase() : "";
        if (!FORMATS.contains(ext)) throw new IOException("Dateityp außerhalb der Dokumentstrecke: " + ext);
        String safe = label.replaceAll("[^A-Za-z0-9_-]", "-").replaceAll("-+", "-");
        Path pkg = store.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")) + "-" + safe);
        Files.createDirectories(pkg);
        Path original = pkg.resolve(name.replaceAll("[^A-Za-z0-9._-]", "_"));
        Files.copy(source, original, StandardCopyOption.COPY_ATTRIBUTES);
        Path report = pkg.resolve("Pruefbericht.json");
        PowerShellScript.Result r = PowerShellScript.run(runner.resolve("Dokument-pruefen.ps1"),
                List.of(new String[]{"Eingabe", original.toString()}, new String[]{"Pruefbericht", report.toString()}), 900);
        if (!r.ok() || !Files.isRegularFile(report)) {
            throw new IOException("Dokumentprüfung fehlgeschlagen: " + tail(r.stderr() + r.stdout()));
        }
        return read(pkg, original);
    }

    public static Inspection read(Path pkg, Path original) throws IOException {
        Map<String, Object> proof = SimpleJson.asObject(SimpleJson.parse(Files.readString(pkg.resolve("Pruefbericht.json"), StandardCharsets.UTF_8)));
        if (proof.containsKey("error")) throw new IOException("Dokumentworker: " + SimpleJson.asString(proof.get("error")));
        Map<String, Object> ins = SimpleJson.asObject(proof.get("inspection"));
        String src = SimpleJson.asString(ins.get("sourceSha256"));
        if (!src.equals(sha256(original))) throw new IOException("Prüfbericht gehört nicht zu diesem Original.");
        Map<Integer, List<PageView>> pages = new TreeMap<>();
        for (Object o : SimpleJson.asArray(ins.get("views"))) {
            Map<String, Object> v = SimpleJson.asObject(o);
            int page = ((Number) v.get("page")).intValue();
            pages.computeIfAbsent(page, k -> new ArrayList<>()).add(
                    new PageView(page, SimpleJson.asString(v.get("view")), SimpleJson.asString(v.get("text"))));
        }
        List<String> limits = new ArrayList<>();
        for (Object g : SimpleJson.asArray(ins.get("gaps"))) limits.add(SimpleJson.asString(SimpleJson.asObject(g).get("code")));
        int count = ((Number) ins.get("pageCount")).intValue();
        return new Inspection(pkg, original, src, count, pages, limits, SimpleJson.asArray(ins.get("findings")));
    }

    /**
     * Schreibt die Sichtentscheidung aus der Vorlage des Runners und erzeugt die gebundenen Aufträge.
     * Offene Dokumentbefunde werden nicht automatisch entschieden: dann bricht der Vorgang mit Hinweis ab.
     */
    public Orders prepare(Inspection ins, Map<Integer, String> selection, String reviewer, String project,
                          String key, String instruction) throws IOException, InterruptedException {
        if (!ins.findings().isEmpty()) {
            throw new IOException("Der Prüfbericht enthält " + ins.findings().size()
                    + " Befund(e). Diese bitte im Berichtspaket in der Sichtentscheidung einzeln entscheiden.");
        }
        if (reviewer.isBlank()) throw new IOException("Bitte den Namen der prüfenden Person angeben.");
        for (int p = 1; p <= ins.pageCount(); p++) {
            String view = selection.get(p);
            int page = p;
            if (view == null || ins.pages().getOrDefault(p, List.of()).stream().noneMatch(v -> v.view().equals(view) && v.page() == page)) {
                throw new IOException("Für Seite " + p + " ist keine vorhandene Textfassung gewählt.");
            }
        }
        Path decision = ins.packageDir().resolve("Sichtentscheidung.json");
        if (!Files.exists(decision)) {
            Path staging = Files.createTempDirectory(ins.packageDir(), ".sichtentscheidung-");
            Path template = staging.resolve("Vorlage.json");
            try {
                python(List.of("vorlage", "--proof", ins.packageDir().resolve("Pruefbericht.json").toString(), "--output", template.toString()));
                fillDecision(template, ins, selection, reviewer);
                try {
                    Files.move(template, decision);
                } catch (java.nio.file.FileAlreadyExistsException concurrent) {
                    // Another submitter published its decision. Check the bound selection below.
                }
            } finally {
                Files.deleteIfExists(template);
                Files.deleteIfExists(staging);
            }
        }
        var stored = SimpleJson.asObject(SimpleJson.parse(Files.readString(decision, StandardCharsets.UTF_8)));
        var review = SimpleJson.asObject(stored.get("review"));
        var saved = new TreeMap<Integer, String>();
        for (var item : SimpleJson.asArray(review.get("selections"))) {
            var page = SimpleJson.asObject(item);
            if (page.get("page") instanceof Number n) saved.put(n.intValue(), SimpleJson.asString(page.get("view")));
        }
        if (!reviewer.strip().equals(review.get("reviewer")) || !selection.equals(saved)) {
            throw new IOException("Dieses Paket enthält eine andere Sichtentscheidung. Bitte für die geänderte Auswahl das Dokument erneut prüfen.");
        }
        String json = python(List.of("auftrag", "--original", ins.original().toString(),
                "--proof", ins.packageDir().resolve("Pruefbericht.json").toString(), "--review", decision.toString(),
                "--project", project, "--key", key, "--instruction", instruction, "--output", ins.packageDir().toString()));
        Map<String, Object> binding = SimpleJson.asObject(SimpleJson.parse(json));
        return new Orders(ins.packageDir(),
                Files.readString(ins.packageDir().resolve("Indexauftrag.json"), StandardCharsets.UTF_8),
                Files.readString(ins.packageDir().resolve("Fortsetzungsauftrag.json"), StandardCharsets.UTF_8), binding);
    }

    private static void fillDecision(Path template, Inspection ins, Map<Integer, String> selection, String reviewer) throws IOException {
        Map<String, Object> decision = SimpleJson.asObject(SimpleJson.parse(Files.readString(template, StandardCharsets.UTF_8)));
        Map<String, Object> review = new LinkedHashMap<>(SimpleJson.asObject(decision.get("review")));
        review.put("reviewer", reviewer.strip());
        review.put("confirmation", CONFIRMATION);
        review.put("acknowledgedLimitations", ins.limitations());
        List<Object> selections = new ArrayList<>();
        for (int page = 1; page <= ins.pageCount(); page++) {
            Map<String, Object> chosen = new LinkedHashMap<>();
            chosen.put("page", page);
            chosen.put("view", selection.get(page));
            chosen.put("suppressions", List.of());
            selections.add(chosen);
        }
        review.put("selections", selections);
        decision.put("review", review);
        Files.writeString(template, StoryReviewStore.json(decision), StandardCharsets.UTF_8);
    }

    private String python(List<String> args) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of(python, "-B", runner.resolve("auftrag.py").toString()));
        cmd.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().put("PYTHONIOENCODING", "utf-8");
        Process p = pb.start();
        p.getOutputStream().close();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var in = p.getInputStream()) { in.transferTo(out); }
        if (!p.waitFor(120, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new IOException("auftrag.py: Zeitlimit"); }
        String text = out.toString(StandardCharsets.UTF_8);
        if (p.exitValue() != 0) throw new IOException("auftrag.py: " + tail(text));
        return text;
    }

    static String tail(String text) {
        String t = text.strip();
        return t.length() > 400 ? t.substring(t.length() - 400) : t;
    }
}
