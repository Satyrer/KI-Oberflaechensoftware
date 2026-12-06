package kioberflaeche.media;

import kioberflaeche.agent.AgentJson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Prepare a portable worker run by calling the same local recipe as the operator CLI. */
public final class ImageCatalogPlanner {
    public static final String JOY_NOTICE = "Dieses Modell ist für freizügigere Bilder gedacht, auch ein etwaiger sichtbarer Intimbereich wird dabei erfasst und ausgewertet.";
    public static final String NOTICE_VERSION = "joy-selection-20261102-1";
    private static final Path WORK = Path.of("C:/KI Arbeitsbereich/Eigene AI");
    private static final Path RECIPE = WORK.resolve("Projekt/eigene-ai-rag/tools/figure-joycaption-test/joycaption_regions_v2.py");
    public static final Path SHARED_RUNS = WORK.resolve("Shared/bildkatalog-auftraege");

    public enum Model {
        QWEN("Qwen · Kleidung und Haltung", "qwen3-vl-2b-instruct", "afc393e3572c07db0bc84aa460d928a16c75f3fbb9ca9e0dccc4fbd2dafb573e"),
        JOY("JoyCaption · Haut und Körpermerkmale", "joycaption-beta-one-q4", "183f8a7d99e134d658cff0fe3288554eb6523fa4af7ec5403a611debb08dedd5");
        final String label, id, digest;
        Model(String label, String id, String digest) { this.label=label; this.id=id; this.digest=digest; }
        @Override public String toString() { return label; }
    }
    public record Geometry(Path file, String hash, int images, int figures) { }

    public static Geometry inspect(Path file) throws IOException {
        Path path = file.toAbsolutePath().normalize();
        byte[] bytes;
        try (var input = Files.newInputStream(path)) { bytes=input.readNBytes(4 * 1024 * 1024 + 1); }
        if (bytes.length > 4 * 1024 * 1024) throw new IOException("Die Bildauswahl überschreitet 4 MiB.");
        try {
            Object value=AgentJson.parse(new String(bytes, StandardCharsets.UTF_8));
            if (!(value instanceof Map<?,?> root) || !(root.get("sources") instanceof List<?> sources)
                    || sources.isEmpty() || sources.size()>8) throw new IllegalArgumentException();
            int count=0;
            for (Object source : sources) {
                if (!(source instanceof Map<?,?> row) || !(row.get("figures") instanceof List<?> figures)
                        || figures.isEmpty()) throw new IllegalArgumentException();
                count += figures.size();
            }
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return new Geometry(path,hash,sources.size(),count);
        } catch (RuntimeException e) { throw new IOException("Die Geometriedatei muss Bildquellen mit markierten Zielpersonen enthalten."); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    public static boolean validId(String id) {
        return id!=null && id.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}") &&
                !id.matches("(?i:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])");
    }

    private static String interpreter() throws IOException, InterruptedException {
        String configured=System.getProperty("ki.catalog.python");
        List<String> candidates=configured!=null ? List.of(configured) : List.of(
                "python.exe", Path.of(System.getProperty("user.home"),".cache","codex-runtimes","codex-primary-runtime",
                        "dependencies","python","python.exe").toString());
        for (String exe : candidates) {
            try {
                run(List.of(exe,"-I","-B","-c","from PIL import Image,ImageOps"),15,"Python prüfen");
                return exe;
            } catch (IOException ignored) { /* Try the next installed interpreter with Pillow. */ }
        }
        throw new IOException("Für die Vorbereitung wird ein lokaler Python-Interpreter mit Pillow benötigt. Der Pfad ist über ki.catalog.python einstellbar.");
    }

    private static void run(List<String> args, int seconds, String stage) throws IOException, InterruptedException {
        Process child=new ProcessBuilder(args).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!child.waitFor(seconds,TimeUnit.SECONDS)) throw new IOException(stage+" hat das Zeitlimit erreicht.");
            if (child.exitValue()!=0) throw new IOException(stage+" fehlgeschlagen. Bitte Bildpfade, Prüfsummen, Figuren und Regionsboxen prüfen.");
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                child.waitFor(5,TimeUnit.SECONDS);
            }
        }
    }

    private static void recipe(String python, String stage, List<String> flags) throws IOException, InterruptedException {
        // -E ignores Python environment overrides. The trusted script is addressed by absolute path.
        List<String> args=new ArrayList<>(List.of(python,"-E","-s","-B","-X","utf8",RECIPE.toString()));
        args.addAll(flags);run(args,180,stage);
    }

    public static Path prepare(Geometry selected, Model model, String seriesId, boolean adultScope, Path directory)
            throws IOException, InterruptedException {
        if (!validId(seriesId)) throw new IOException("Für die Kennung sind 1–80 Buchstaben, Ziffern, Bindestriche und Unterstriche erlaubt.");
        if (selected==null || model==null || (adultScope && model!=Model.JOY)) throw new IOException("Die Modellwahl ist ungültig.");
        if (!selected.equals(inspect(selected.file()))) throw new IOException("Die Bildauswahl wurde verändert. Bitte neu auswählen.");
        if (!Files.isRegularFile(RECIPE)) throw new IOException("Das Katalogrezept fehlt im aktiven Backendprojekt.");
        String python=interpreter();
        Files.createDirectories(directory);
        Path root=directory.toRealPath(), destination=root.resolve(seriesId);
        if (Files.exists(destination,LinkOption.NOFOLLOW_LINKS)) throw new IOException("Diese Auftragskennung existiert bereits. Bitte eine neue Kennung wählen.");
        Path staging=Files.createTempDirectory(root,".bildvorbereitung-");
        try {
            Path plan=staging.resolve("plan.json"), prepared=staging.resolve("run");
            List<String> flags=new ArrayList<>(List.of("catalog-plan","--geometry",selected.file().toString(),
                    "--series-id",seriesId,"--model",model.id,"--model-digest",model.digest,"--output",plan.toString()));
            if (model==Model.JOY) {
                Path choice=staging.resolve("modellauswahl.json");
                Files.writeString(choice,AgentJson.encode(Map.of("kind","figure_model_choice.v1","series_id",seriesId,
                        "model_id",model.id,"model_digest",model.digest,"geometry_sha256",selected.hash(),
                        "scope",adultScope?"adult_visible_only":"general_only","notice_version",NOTICE_VERSION)),
                        StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
                flags.addAll(List.of("--selection",choice.toString()));
            }
            recipe(python,"Planerstellung",flags);
            recipe(python,"Bildvorbereitung",List.of("prepare","--plan",plan.toString(),"--output",prepared.toString()));
            recipe(python,"Paketprüfung",List.of("verify","--run",prepared.toString()));
            if (!selected.equals(inspect(selected.file()))) throw new IOException("Die Bildauswahl wurde während der Vorbereitung verändert.");
            Files.move(staging,destination);
            return destination.resolve("run");
        } finally {
            // Only the private temporary directory created by this invocation may be removed.
            if (Files.exists(staging,LinkOption.NOFOLLOW_LINKS) && staging.getParent().equals(root) &&
                    staging.getFileName().toString().startsWith(".bildvorbereitung-") && !Files.isSymbolicLink(staging)) {
                Files.walkFileTree(staging,new SimpleFileVisitor<>() {
                    @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attrs) throws IOException {
                        Files.delete(file);return FileVisitResult.CONTINUE;
                    }
                    @Override public FileVisitResult postVisitDirectory(Path dir,IOException error) throws IOException {
                        if (error!=null) throw error;
                        Files.delete(dir);return FileVisitResult.CONTINUE;
                    }
                });
            }
        }
    }
}
