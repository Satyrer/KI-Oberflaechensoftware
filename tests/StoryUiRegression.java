import com.sun.net.httpserver.HttpServer;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
import kioberflaeche.controller.StoryPaneController;
import kioberflaeche.story.*;
import kioberflaeche.util.SimpleJson;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

public class StoryUiRegression {
    static final String QUALITY_WARNING="Die Abschlussprüfung verwendet zusammengefassten Kontext. Bitte mit den Originalen vergleichen.";
    static void check(boolean test,String message) { if(!test) throw new AssertionError(message); }
    static void expectFailure(Throwing action,String name) throws Exception {
        try { action.run(); throw new AssertionError("Expected rejection: "+name); }
        catch(java.io.IOException expected) { }
    }
    interface Throwing { void run() throws Exception; }
    static void fx(Throwing action) throws Exception {
        FutureTask<Void> call=new FutureTask<>(()-> {action.run();return null;}); Platform.runLater(call); call.get(30,TimeUnit.SECONDS);
    }
    @SuppressWarnings("unchecked") static <T> T control(FXMLLoader loader,String id) { return (T)loader.getNamespace().get(id); }
    static void waitIdle(FXMLLoader loader) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
        while(System.nanoTime()<deadline) {
            AtomicReference<Boolean> idle=new AtomicReference<>(); fx(()->idle.set(!((VBox)control(loader,"projectPane")).isDisabled()));
            if(idle.get()) return; Thread.sleep(25);
        }
        throw new AssertionError("UI task did not finish");
    }
    static String response(String project,String path,String content) {
        return StoryReviewStore.json(Map.of("ok",true,"status","pending_review","projectId",project,
                "summary","Eine Szene und die vorhandenen Fakten wurden abgeglichen. Bitte den Vorschlag pruefen.",
                "file_changes",List.of(Map.of("action","upsert","path",path,"content",content)),
                "analysis",Map.of("sourceManifest",List.of("sources/story-briefing.md","sources/full-source.txt"),"completedChunks",4,"coverage","all_supplied_inputs")));
    }
    static String warningResponse(String response,String warning) {
        var root=new java.util.LinkedHashMap<>(SimpleJson.asObject(SimpleJson.parse(response)));
        root.put("warning",warning); return StoryReviewStore.json(root);
    }
    static void image(Parent root,int width,int height,Path path) throws Exception {
        root.resize(width,height); root.applyCss(); root.layout();
        WritableImage screenshot=root.snapshot(null,new WritableImage(width,height));
        BufferedImage output=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<height;y++) for(int x=0;x<width;x++) output.setRGB(x,y,screenshot.getPixelReader().getArgb(x,y));
        ImageIO.write(output,"png",path.toFile());
    }
    static void verifyAgentAnalysis(HttpServer server, FXMLLoader loader, StoryAgentClient.Source source, Path audit) throws Exception {
        String route = "/webhook/schreib-ai/story-agent/jobs", id = "a".repeat(32);
        String credential = UUID.randomUUID().toString();
        String quote = source.text().substring(0, source.text().offsetByCodePoints(0, 6));
        Map<String,Object> span = Map.of("path", source.path(), "source_sha256", source.hash(), "source_revision", "r1",
                "start", 0, "end", 6, "quote", quote);
        var report = new java.util.LinkedHashMap<String,Object>(Map.of("schema","story.result.v1", "operation","analyze",
                "status","analyzed", "offset_unit", "unicode-codepoint-half-open",
                "source_manifest",List.of(Map.of("path",source.path(),"sha256",source.hash(),"revision","r1")),
                "findings",List.of(Map.of("category","Handlung","status","supported","claim","Geprüfter Testbefund","evidence",List.of(span)))));
        AtomicReference<Map<String,Object>> submitted = new AtomicReference<>();
        AtomicReference<Map<String,String>> qualification = new AtomicReference<>(Map.of(
                "quote","fand das Salzsiegel","method","local_source_comparison","source_quote",quote));
        AtomicReference<Map<String,Object>> correctedDraft = new AtomicReference<>();
        AtomicReference<String> servedState = new AtomicReference<>("completed");
        String contextId = "c".repeat(64);
        server.createContext(route, exchange -> {
            try {
                if (!("Bearer " + credential).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401,-1); return;
                }
                String path = exchange.getRequestURI().getPath();
                String body;
                if (path.equals(route) && exchange.getRequestMethod().equals("POST")) {
                    submitted.set(SimpleJson.asObject(SimpleJson.parse(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8))));
                    body = StoryReviewStore.json(Map.of("id",id,"state","queued"));
                } else if (path.equals(route + "/" + id)) body = StoryReviewStore.json(Map.of("id",id,"state",servedState.get()));
                else if (path.equals(route + "/" + id + "/result")) {
                    var result = new java.util.LinkedHashMap<>(report);
                    var operation = submitted.get().get("operation");
                    if ("index_context".equals(operation) || "continue".equals(operation)) {
                        result.put("operation", operation);
                        result.put("context_index", Map.of("context_id",contextId,"points",1,"source_manifest",report.get("source_manifest")));
                        if ("continue".equals(operation)) {
                            result.put("draft",Map.of("text","Sie fand das Salzsiegel wieder.", "review",Map.of(
                                    "verdict","partial","reason","Der Fund gelingt. Wie sie ihn erkennt, bleibt offen.",
                                    "qualification",qualification.get())));
                            if (correctedDraft.get() != null) result.put("draft", correctedDraft.get());
                            result.put("continuation_context",List.of(Map.of("path",source.path(),"sha256",source.hash(),
                                    "revision","r1","purpose","retrieved","text",quote,"start",0,"end",6)));
                            if ("story-abnahme".equals(submitted.get().get("project_id"))) {
                                result.put("continuation_context", List.of());
                                result.put("draft", Map.of("text", "Mara öffnete die Schublade."));
                            }
                        }
                    }
                    if (!"completed".equals(servedState.get())) {
                        result.put("status","needs_review");
                        result.put("termination",Map.of("state",servedState.get(),"error","synthetic_stop",
                                "last_attempt",Map.of("step","analyze.chunk-2.0","state","error","gateway_error","synthetic_timeout")));
                        result.put("coverage", Map.of("processed_chunks",1,"verified_chunks",1));
                    }
                    body = StoryReviewStore.json(result);
                }
                else { exchange.sendResponseHeaders(404,-1); return; }
                byte[] response = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200,response.length); exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        AtomicReference<javafx.stage.Stage> window = new AtomicReference<>();
        fx(() -> {
            Platform.setImplicitExit(false);
            ((Button)control(loader,"storyAnalysisButton")).fire();
            var stage = javafx.stage.Window.getWindows().stream().filter(w -> w instanceof javafx.stage.Stage s
                    && s.getTitle().equals("Storyagent · Analyse und Fortsetzung")).findFirst()
                    .orElseThrow(() -> new AssertionError(((Label)control(loader,"statusLabel")).getText()));
            window.set((javafx.stage.Stage)stage);
            check(!((CheckBox)stage.getScene().lookup("#storyMedicalReference")).isSelected(), "medical reference defaults off");
            var moral = (CheckBox)stage.getScene().lookup("#storyMoralAnalysis");
            check(moral.isVisible() && !moral.isSelected(), "moral module is optional in source analysis");
            ((PasswordField)stage.getScene().lookup("#storyAnalysisKey")).setText(credential);
            ((Button)stage.getScene().lookup("#storyAnalysisSubmit")).fire();
        });
        AtomicReference<String> visible = new AtomicReference<>("");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline && !visible.get().contains("Geprüfter Testbefund")) {
            fx(() -> visible.set(((TextArea)window.get().getScene().lookup("#storyAnalysisReport")).getText()));
            Thread.sleep(20);
        }
        check(visible.get().contains(quote), "new analysis displays original passage");
        for (String state : List.of("interrupted", "cancelled", "failed", "exhausted")) {
            servedState.set(state);
            fx(() -> ((Button)window.get().getScene().lookup("#storyAnalysisFetch")).fire());
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline && !visible.get().contains("Teilbericht · " + state)) {
                fx(() -> visible.set(((TextArea)window.get().getScene().lookup("#storyAnalysisReport")).getText()));
                Thread.sleep(20);
            }
            check(visible.get().contains("Teilbericht · " + state) && visible.get().contains("synthetic_timeout")
                    && visible.get().contains(quote), "UI retrieved terminal partial report and grounded findings for " + state);
        }
        check(submitted.get() != null && "Alpha".equals(submitted.get().get("project_id"))
                && "analyze".equals(submitted.get().get("operation")), "new analysis is solely project-bound analyze");
        var sources = SimpleJson.asArray(submitted.get().get("sources"));
        check(sources.size() == 1 && SimpleJson.asObject(sources.getFirst()).get("sha256").equals(source.hash()), "only selected source submitted");
        check(!StoryReviewStore.json(submitted.get()).contains(credential), "credential absent from job body");
        var defaultModules = SimpleJson.asArray(submitted.get().get("modules"));
        check(defaultModules.size() == 3 && defaultModules.stream().allMatch(m ->
                "off".equals(SimpleJson.asObject(m).get("mode")) && !"humanmedizin".equals(SimpleJson.asObject(m).get("id"))),
                "original three modules only in default payload");
        Object defaultKey = submitted.get().get("request_key");
        var legacy = new StoryAgentClient("http://127.0.0.1:" + server.getAddress().getPort());
        legacy.submit(source, "Alpha", "compatibility-check", credential, "de", "test", "", false, false, false, true);
        check(defaultModules.equals(SimpleJson.asArray(submitted.get().get("modules"))), "existing client signature retains wire format");
        servedState.set("completed");
        fx(() -> {
            ((CheckBox)window.get().getScene().lookup("#storyMoralAnalysis")).fire();
            ((Button)window.get().getScene().lookup("#storyAnalysisSubmit")).fire();
        });
        awaitAgentReport(window.get(), "Geprüfter Testbefund");
        var withMoral = new java.util.ArrayList<>(defaultModules);
        withMoral.add(Map.of("id", "story-moral", "mode", "analysis"));
        check(withMoral.equals(SimpleJson.asArray(submitted.get().get("modules")))
                && !defaultKey.equals(submitted.get().get("request_key")), "independent moral opt-in changes module and job key");
        fx(() -> {
            ((CheckBox)window.get().getScene().lookup("#storyMoralAnalysis")).fire();
            ((Button)window.get().getScene().lookup("#storyAnalysisSubmit")).fire();
        });
        awaitAgentReport(window.get(), "Geprüfter Testbefund");
        check(defaultModules.equals(SimpleJson.asArray(submitted.get().get("modules")))
                && defaultKey.equals(submitted.get().get("request_key")), "clearing moral module restores previous analysis request");
        fx(() -> {
            ((CheckBox)window.get().getScene().lookup("#storyMedicalReference")).fire();
            ((Button)window.get().getScene().lookup("#storyAnalysisSubmit")).fire();
        });
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        do {
            fx(() -> visible.set(((TextArea)window.get().getScene().lookup("#storyAnalysisReport")).getText()));
            if (visible.get().contains("Geprüfter Testbefund")) break;
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        check(visible.get().contains("Geprüfter Testbefund"), "selected medical source submission completed");
        var chosen = new java.util.ArrayList<>(defaultModules);
        chosen.add(Map.of("id", "humanmedizin", "mode", "reference"));
        check(chosen.equals(SimpleJson.asArray(submitted.get().get("modules"))), "selected medical source reaches HTTP as a reference");
        check(!defaultKey.equals(submitted.get().get("request_key")), "module selection changes the idempotency key");
        fx(() -> {
            var scene = window.get().getScene();
            var moral = (CheckBox)scene.lookup("#storyMoralAnalysis");
            moral.fire();
            ((ComboBox<StoryAgentClient.Operation>)scene.lookup("#storyAgentOperation")).setValue(StoryAgentClient.Operation.INDEX);
            check(!moral.isVisible() && !moral.isManaged(), "index view hides moral analysis");
            ((Button)scene.lookup("#storyAnalysisSubmit")).fire();
        });
        awaitAgentReport(window.get(), "gespeicherte Abschnitte");
        check("index_context".equals(submitted.get().get("operation")) && submitted.get().containsKey("sources")
                && SimpleJson.asArray(submitted.get().get("modules")).isEmpty(),
                "index sends original and uses index_context");
        fx(() -> {
            var scene = window.get().getScene();
            check(contextId.equals(((TextField)scene.lookup("#storyContextId")).getText()), "published context ID available");
            ((ComboBox<StoryAgentClient.Operation>)scene.lookup("#storyAgentOperation")).setValue(StoryAgentClient.Operation.CONTINUE);
            check(!scene.lookup("#storyMoralAnalysis").isVisible(), "writing view hides moral analysis");
            ((TextField)scene.lookup("#storyAgentInstruction")).setText("Lass sie das Salzsiegel finden.");
            ((Button)scene.lookup("#storyAnalysisSubmit")).fire();
        });
        awaitAgentReport(window.get(), "Sie fand das Salzsiegel wieder.");
        awaitAgentReport(window.get(), "Fachprüfung · Teilweise erfüllt");
        awaitAgentReport(window.get(), "Prüfmethode · Lokaler Quellenabgleich des Storyagenten");
        awaitAgentReport(window.get(), "Originalbeleg · " + quote);
        awaitAgentReport(window.get(), "Entwurfsbeleg · fand das Salzsiegel");
        check(contextId.equals(submitted.get().get("context_id")) && !submitted.get().containsKey("sources"),
                "continue sends stored binding without resending source");
        check(SimpleJson.asArray(submitted.get().get("modules")).contains(Map.of("id","humanmedizin","mode","reference")),
                "continuation forwards selected medical reference");
        check(!SimpleJson.asArray(submitted.get().get("modules")).contains(Map.of("id", "story-moral", "mode", "analysis")),
                "continuation skips the previously selected moral module");
        expectFailure(() -> legacy.report(id,credential,source,StoryAgentClient.Operation.CONTINUE,"d".repeat(64)),
                "different snapshot rejected");
        legacy.submit(StoryAgentClient.Operation.CONTINUE, null, contextId, "Alpha","context-only",credential,"Deutsch","test",
                "Schreibe weiter", false,false,false,true,false);
        check(!submitted.get().containsKey("sources")
                && legacy.report(id,credential,null,StoryAgentClient.Operation.CONTINUE,contextId).text().contains("Originalbeleg · " + quote),
                "a local source file is optional for a stored snapshot");
        qualification.set(Map.of("quote","fand das Salzsiegel","method","local_source_comparison","source_quote","Ein erfundener Originalbeleg."));
        expectFailure(() -> legacy.report(id,credential,source,StoryAgentClient.Operation.CONTINUE,contextId),
                "source comparison rejects a fabricated original quote against the bound local source");
        qualification.set(Map.of("quote","fand das Salzsiegel"));
        String historicReport = legacy.report(id,credential,source,StoryAgentClient.Operation.CONTINUE,contextId).text();
        check(historicReport.contains("Beleg · fand das Salzsiegel") && !historicReport.contains("Lokaler Quellenabgleich"),
                "historical qualification displays its draft quote without attributing an original");
        System.out.println("PASS: source comparison identifies original and draft in the story dialog, rejects an incorrect original, and preserves historical draft-only reports.");
        String cupSentence = "Sie hob den Becher mit der linken Hand.";
        String cupText = "Mara antwortete. " + cupSentence + " Der Wächter nickte.";
        String unchanged = "Der Autor hat den beanstandeten Satz 2 unverändert erneut eingereicht.";
        Map<String,Object> issue = Map.of("code","unexplained_object","item","Becher","sentence",2,"quote",cupSentence);
        var correction = Map.of("code","unchanged_correction","step","draft.continue.replace.2","sentence",2,"message",unchanged);
        correctedDraft.set(Map.of("text",cupText,"review",Map.of("verdict","open","reason","Der Übergang fehlt.",
                        "issues",List.of(issue)),"correction_outcome",correction));
        String cupReport = legacy.report(id,credential,source,StoryAgentClient.Operation.CONTINUE,contextId).text();
        check(cupReport.contains("Beanstandeter Satz 2 · " + cupSentence)
                && cupReport.contains("Selbstkorrektur · " + unchanged), "target sentence and unchanged correction are displayed");
        String repeated = "Der Autor hat den abgelehnten Ersatz für Satz 2 mit 2 Sätzen unverändert eingereicht.";
        correctedDraft.set(Map.of("text",cupText,"review",Map.of("verdict","open"),
                "correction_outcome",Map.of("code","unchanged_invalid_replacement","message",repeated)));
        check(legacy.report(id,credential,source,StoryAgentClient.Operation.CONTINUE,contextId).text().contains("Selbstkorrektur · " + repeated),
                "repeated invalid replacement is shown without treating it as an accepted draft");
        correctedDraft.set(Map.of("text","Anderer Text.", "review",Map.of("verdict","open","issues",List.of(issue))));
        expectFailure(() -> legacy.report(id,credential,source,StoryAgentClient.Operation.CONTINUE,contextId),
                "an object finding must identify a passage in the actual draft");
        correctedDraft.set(null);
        System.out.println("PASS: corrected story report identifies the disputed prop sentence and an unchanged submission.");
        legacy.submit(StoryAgentClient.Operation.CONTINUE, source, "", "Alpha","first-continue",credential,"Deutsch","test",
                "Schreibe weiter",true,true,true,true,false);
        check(submitted.get().containsKey("sources") && !submitted.get().containsKey("context_id")
                && SimpleJson.asArray(submitted.get().get("modules")).contains(Map.of("id","story-gewalt","mode","writing")),
                "direct continuation from source with explicit writing module");
        System.out.println("PASS: normal Story UI indexes original, reuses returned snapshot without resending source, shows linked draft and rejects wrong snapshot.");
        fx(() -> window.get().close());
        System.out.println("PASS: Humanmedizin defaults absent, old client compatible, UI opt-in sends reference mode and changes the job key");
        System.out.println("PASS: Moral analysis is independent and opt-in; disabling it restores the original request and key; index and continuation omit it.");
        expectFailure(() -> StoryAgentClient.render(report, new StoryAgentClient.Source(source.project(), source.path(), "alt", StoryWorkspace.hash("alt"))),
                "stale report rejected");
        var badSpan = new java.util.LinkedHashMap<>(span); badSpan.put("quote","falsch");
        report.put("findings",List.of(Map.of("evidence",List.of(badSpan))));
        expectFailure(() -> StoryAgentClient.render(report, source), "fabricated quote rejected");
        servedState.set("completed");
        String sample = "Der Messingschlüssel liegt in der Schublade.";
        String sampleHash = StoryWorkspace.hash(sample);
        String path = "sources/story-test.txt";
        report.put("source_manifest", List.of(Map.of("path", path, "sha256", sampleHash, "revision", "r1")));
        var evidence = Map.of("path", path, "source_sha256", sampleHash, "source_revision", "r1",
                "start", 0, "end", 3, "quote", "Der");
        report.put("findings", List.of(Map.of("category", "Handlung", "status", "supported", "claim", "Testquelle geprüft",
                "evidence", List.of(evidence))));
        Path keyFile = Files.createTempFile("story-ui-fixture-", ".token");
        try {
            Files.writeString(keyFile, credential);
            var s = kioberflaeche.system.OperatorSettings.load();
            var settings = new kioberflaeche.system.OperatorSettings(s.agentenraumScript(), s.blenderScript(),
                    s.documentRunner(), s.documentStore(), s.blenderStore(), s.python(), keyFile, null);
            fx(() -> {
                var center = new kioberflaeche.ui.AgentCenterView("http://127.0.0.1:" + server.getAddress().getPort(), settings);
                var tabs = (TabPane) center.node();
                check(tabs.getSelectionModel().getSelectedItem().getText().equals("Story-Test"), "Story-Test erreichbar");
                var scene = new Scene(tabs, 1080, 740);
                var stage = new javafx.stage.Stage();
                stage.setScene(scene);
                stage.show();
                window.set(stage);
                ((TextArea)scene.lookup("#storyTestSource")).setText(sample);
                ((Button)scene.lookup("#storyAnalysisSubmit")).fire();
            });
            awaitAgentReport(window.get(), "Testquelle geprüft");
            fx(() -> image(window.get().getScene().getRoot(), 1080, 740, audit.resolve("story-direkttest.png")));
            var testRequest = submitted.get();
            var sent = SimpleJson.asObject(SimpleJson.asArray(testRequest.get("sources")).getFirst());
            check(testRequest.get("project_id").equals("story-abnahme") && sent.get("text").equals(sample)
                    && sent.get("sha256").equals(sampleHash), "Direkter Story-Test mit lokaler Testquelle und hinterlegtem Schlüssel");
            var previousKey = testRequest.get("request_key");
            fx(() -> ((Button)window.get().getScene().lookup("#storyAnalysisSubmit")).fire());
            awaitAgentReport(window.get(), "Testquelle geprüft");
            check(!previousKey.equals(submitted.get().get("request_key")), "Wiederholung erzeugt einen eigenen Testauftrag");
            fx(() -> {
                var scene = window.get().getScene();
                ((ComboBox<StoryAgentClient.Operation>)scene.lookup("#storyAgentOperation")).setValue(StoryAgentClient.Operation.CONTINUE);
                ((TextField)scene.lookup("#storyAgentInstruction")).setText("Schreibe einen weiteren Satz.");
                ((Button)scene.lookup("#storyAnalysisSubmit")).fire();
            });
            awaitAgentReport(window.get(), "Mara öffnete die Schublade.");
            fx(() -> ((Button)window.get().getScene().lookup("#storyAnalysisSubmit")).fire());
            awaitAgentReport(window.get(), "Mara öffnete die Schublade.");
            check(submitted.get().get("operation").equals("continue") && submitted.get().containsKey("sources")
                    && !submitted.get().containsKey("context_id"), "Fortsetzung bindet weiterhin die sichtbare Testquelle");
        } finally {
            fx(() -> window.get().close());
            Files.deleteIfExists(keyFile);
        }
        System.out.println("PASS: Story-Test in der Auftragszentrale, Analyse mit Projektschlüssel, belegtes Ergebnis und getrennte Wiederholung.");
        System.out.println("PASS: dedicated story-agent GUI, project credential, single frozen source, opt-in modules, original spans, stale and fabricated evidence");
        System.out.println("PASS: completed, interrupted, cancelled, failed and exhausted reports opened through JavaFX submit/reload controls");
    }

    private static void awaitAgentReport(javafx.stage.Stage stage, String expected) throws Exception {
        var visible = new AtomicReference<String>("");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        do {
            fx(() -> visible.set(((TextArea)stage.getScene().lookup("#storyAnalysisReport")).getText()));
            if (visible.get().contains(expected)) return;
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Missing Story report: " + expected);
    }

    public static void main(String[] args) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((thread,error)-> { error.printStackTrace(); System.exit(1); });
        Path audit=Path.of(args[0]); Path workspace=Files.createDirectory(audit.resolve("test-workspace-"+UUID.randomUUID()));
        String briefing="Eine Forschungsreise zwischen zwei Kuesten.\n\nFiguren sollen sich widersprechen duerfen; Motive und Ereignisse nachvollziehbar erhalten.\n";
        Path alpha=StoryWorkspace.createProject(workspace,"Alpha",briefing);
        Path beta=StoryWorkspace.createProject(workspace,"Beta","Ein zweites, getrenntes Projekt.");
        String briefingOriginal=Files.readString(alpha.resolve("sources/story-briefing.md"));
        expectFailure(()->StoryWorkspace.createProject(workspace,"Alpha","replacement"),"existing project");
        check(Files.readString(alpha.resolve("sources/story-briefing.md")).equals(briefingOriginal),"existing briefing unchanged");
        expectFailure(()->StoryWorkspace.createProject(workspace,"../outside","briefing"),"project traversal");
        expectFailure(()->StoryWorkspace.resolve(alpha,"../outside.md"),"file traversal");
        check(StoryWorkspace.sceneTarget(alpha,"manuscript\\part\\scene.md").equals("manuscript/part/scene.md"),"Windows scene separator");
        for(String invalid:List.of("manuscript/a.txt","overview/story.md","manuscript/../outside.md","manuscript//a.md",
                " manuscript/a.md","manuscript/a.md ","manuscript/CON.md","manuscript/COM¹.md","manuscript/a./s.md","manuscript/imported-draft.md")) {
            expectFailure(()->StoryWorkspace.sceneTarget(alpha,invalid),"invalid scene target "+invalid);
        }
        check(!StoryWorkspace.automaticCopy("manuscript/imported-material/draft-notes.txt"),"ordinary manuscript with imported/draft words retained");
        check(StoryWorkspace.automaticCopy("manuscript/IMPORTED-DRAFT.md") && StoryWorkspace.internal(".SCHREIB-AI-backups/a.md"),"known generated copy and case-insensitive private directory excluded");
        StoryWorkspace.validateInstruction("a".repeat(1200));
        expectFailure(()->StoryWorkspace.validateInstruction("ä".repeat(601)),"UTF8 bytes rather than characters");
        expectFailure(()->StoryWorkspace.validateInstruction(StoryWorkspace.instruction("a".repeat(1200),"sources/story.md")),"source reference counted in instruction budget");
        StoryWorkspace.writeText(alpha,"manuscript/szene-001.md","Unveraenderte bestehende Szene.");
        check(StoryWorkspace.freshSceneTarget(alpha).equals("manuscript/szene-002.md"),"fresh scene avoids existing manuscript");
        Files.delete(alpha.resolve("manuscript/szene-001.md"));
        String fullSource="Anfang.\n"+"Vollstaendige Quelle mit eindeutiger Aussage.\n".repeat(2600)+"ENDE-DER-QUELLE";
        StoryWorkspace.writeText(alpha,"sources/full-source.txt",fullSource);
        StoryWorkspace.writeText(alpha,"overview/context.md","Vorhandener Kontext.");
        StoryWorkspace.writeText(alpha,"timeline/events.md","Vollstaendige Zeitfolge.");
        StoryWorkspace.writeText(alpha,"overview/source-map.md","Automatische Quellenkopie.");
        StoryWorkspace.writeText(alpha,"system/ki-synthesis-raw.md","Alter roher Modelltext.");
        var snapshot=StoryWorkspace.snapshot(alpha,Map.of("sources/story-briefing.md",briefingOriginal+"Editorzusatz."));
        check(snapshot.documents().size()==2 && snapshot.contextDocuments().size()==2 && snapshot.excludedFiles()==2,"source/context classification");
        check(snapshot.documents().stream().anyMatch(d->d.content().equals(fullSource)),"long source untruncated");
        check(snapshot.documents().stream().noneMatch(d->d.path().contains("#changed")),"no changed-only passages");
        check(snapshot.originals().get("sources/story-briefing.md").equals(briefingOriginal),"baseline distinct from editor overlay");
        System.out.println("PASS: safe new project, exact briefing, full sources/context, exclusions and immutable baseline");

        var initial=SchreibAiWorkflowClient.parseResult(warningResponse(response("Alpha","overview/context.md","Verbesserter Kontext."),QUALITY_WARNING),"Alpha");
        check(initial.warning().equals(QUALITY_WARNING),"explicit server quality warning parsed");
        var longWarning=SchreibAiWorkflowClient.parseResult(warningResponse(response("Alpha","overview/context.md","x"),"🌊".repeat(750)),"Alpha");
        check(longWarning.warning().codePointCount(0,longWarning.warning().length())==700 && longWarning.warning().endsWith("..."),"warning display bounded without broken Unicode");
        check(longWarning.raw().contains("🌊".repeat(750)),"full warning retained in raw evidence");
        for(String flag:List.of("fallback","degraded")) {
            var flagged=new java.util.LinkedHashMap<>(SimpleJson.asObject(SimpleJson.parse(response("Alpha","overview/context.md","x"))));
            flagged.put(flag,true); flagged.put("warning","   ");
            check(SchreibAiWorkflowClient.parseResult(StoryReviewStore.json(flagged),"Alpha").warning().contains("eingeschraenktes Ergebnis"),"legacy warning flag "+flag);
        }
        var review=StoryReviewStore.create(snapshot,"Kontext","Alle Fakten erhalten",initial);
        String raw=review.raw;
        review.changes.get(0).content="Von Hand gepruefter Kontext."; StoryReviewStore.save(review);
        var reopened=StoryReviewStore.open(alpha,review.file);
        check(reopened.summary.contains(QUALITY_WARNING),"quality warning persists in recovered review summary");
        check(reopened.raw.equals(raw) && reopened.changes.get(0).content.equals("Von Hand gepruefter Kontext."),"full evidence and manual edits persisted");
        Files.writeString(alpha.resolve("overview/context.md"),"Zwischenzeitliche Fremdaenderung.");
        expectFailure(()->StoryReviewStore.apply(reopened,reopened.changes.get(0)),"concurrent file change");
        check(Files.readString(alpha.resolve("overview/context.md")).equals("Zwischenzeitliche Fremdaenderung."),"conflict file preserved");
        check(Files.isRegularFile(reopened.file) && reopened.pending().size()==1,"conflict proposal preserved");
        Files.writeString(alpha.resolve("overview/context.md"),"Vorhandener Kontext.");
        StoryReviewStore.apply(reopened,reopened.changes.get(0));
        check(Files.readString(alpha.resolve("overview/context.md")).equals("Von Hand gepruefter Kontext."),"edited proposal applied");
        check(Files.readString(alpha.resolve(".schreib-ai-backups/"+reopened.id+"/overview/context.md")).equals("Vorhandener Kontext."),"targeted original backup");
        StoryReviewStore.archiveCompleted(reopened);
        check(!Files.exists(reopened.file) && Files.isRegularFile(alpha.resolve(".schreib-ai-history/"+reopened.file.getFileName())),"only completed task archived");

        var crashResult=SchreibAiWorkflowClient.parseResult(response("Alpha","manuscript/crash-scene.md","Nach Unterbrechung erhalten."),"Alpha");
        var beforeWrite=StoryReviewStore.create(StoryWorkspace.snapshot(alpha,Map.of()),"Szene","Crash vor Schreiben",crashResult);
        var beforeChange=beforeWrite.changes.get(0); beforeChange.writeIntent=beforeChange.content; StoryReviewStore.save(beforeWrite);
        var recoveredBefore=StoryReviewStore.open(alpha,beforeWrite.file);
        StoryReviewStore.apply(recoveredBefore,recoveredBefore.changes.get(0));
        check(StoryReviewStore.open(alpha,beforeWrite.file).complete(),"prepared journal resumes before file write");
        StoryReviewStore.archiveCompleted(recoveredBefore);

        var crashAfterResult=SchreibAiWorkflowClient.parseResult(response("Alpha","manuscript/crash-scene.md","Ersetzter Inhalt nach Unterbrechung."),"Alpha");
        var afterWrite=StoryReviewStore.create(StoryWorkspace.snapshot(alpha,Map.of()),"Szene","Crash nach Schreiben",crashAfterResult);
        var afterChange=afterWrite.changes.get(0); afterChange.writeIntent=afterChange.content; StoryReviewStore.save(afterWrite);
        StoryWorkspace.backup(alpha,afterChange.path,afterWrite.id); StoryWorkspace.writeText(alpha,afterChange.path,afterChange.content);
        Path pendingBackup=afterWrite.file.resolveSibling("saved-intent.bak");
        Files.move(afterWrite.file,pendingBackup); Files.createDirectory(afterWrite.file);
        var markApplied=StoryReviewStore.class.getDeclaredMethod("markApplied",StoryReviewStore.Review.class,StoryReviewStore.Change.class);
        markApplied.setAccessible(true);
        try { markApplied.invoke(null,afterWrite,afterChange); throw new AssertionError("journal save unexpectedly succeeded"); }
        catch(java.lang.reflect.InvocationTargetException expected) { check(expected.getCause() instanceof java.io.IOException,"actual journal IO error"); }
        check(!afterChange.applied && !afterWrite.complete(),"failed completion save does not mark in-memory applied");
        Files.delete(afterWrite.file); Files.move(pendingBackup,afterWrite.file);
        var recoveredAfter=StoryReviewStore.open(alpha,afterWrite.file);
        StoryReviewStore.apply(recoveredAfter,recoveredAfter.changes.get(0));
        check(StoryReviewStore.open(alpha,afterWrite.file).complete(),"prepared journal recognizes already written content without original-hash conflict");
        check(Files.readString(alpha.resolve(".schreib-ai-backups/"+afterWrite.id+"/manuscript/crash-scene.md")).equals("Nach Unterbrechung erhalten."),"retry preserves original backup");
        StoryReviewStore.archiveCompleted(recoveredAfter);
        Files.delete(alpha.resolve("manuscript/crash-scene.md"));
        System.out.println("PASS: exact scene target rules, fresh filename, UTF8 instruction budget and recoverable two-phase acceptance");

        snapshot=StoryWorkspace.snapshot(alpha,Map.of());
        var mixed=new SchreibAiWorkflowClient.Result("{\"analysis\":{\"completedChunks\":4}}","Teilpruefung",
                List.of(new SchreibAiWorkflowClient.ProposedChange("upsert","overview/context.md","Staler Vorschlag"),
                        new SchreibAiWorkflowClient.ProposedChange("upsert","manuscript/scene.md","Neue Szene.")),"");
        var mixedReview=StoryReviewStore.create(snapshot,"Szene","Pruefen",mixed);
        Files.writeString(alpha.resolve("overview/context.md"),"Erneut geaendert.");
        expectFailure(()->StoryReviewStore.apply(mixedReview,mixedReview.changes.get(0)),"partial apply conflict");
        StoryReviewStore.apply(mixedReview,mixedReview.changes.get(1)); StoryReviewStore.archiveCompleted(mixedReview);
        check(Files.exists(mixedReview.file) && mixedReview.pending().size()==1,"partial failure remains pending");
        check(Files.readString(alpha.resolve("manuscript/scene.md")).equals("Neue Szene."),"independent successful apply retained");
        var newest=StoryReviewStore.failure(alpha,"Fehlerbericht","Auftrag","{\"analysis\":{\"completedChunks\":7}}","Unterbrochen");
        Files.setLastModifiedTime(mixedReview.file,FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));
        check(StoryReviewStore.list(alpha).get(0).file().equals(newest.file),"newest task first, not mixed with older results");
        check(StoryReviewStore.open(alpha,newest.file).changes.isEmpty(),"failed partial analysis is not an acceptable proposal");
        System.out.println("PASS: journal roundtrip, source conflict, targeted backups, partial success, isolated recovery and failed analysis evidence");

        AtomicReference<Map<String,Object>> requestBody=new AtomicReference<>();
        AtomicReference<String> mockResponse=new AtomicReference<>(response("Alpha","overview/context.md","API-Vorschlag."));
        AtomicReference<CountDownLatch> entered=new AtomicReference<>();
        AtomicReference<CountDownLatch> release=new AtomicReference<>();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange-> {
            try {
                requestBody.set(SimpleJson.asObject(SimpleJson.parse(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8))));
                if(entered.get()!=null) entered.get().countDown();
                if(release.get()!=null) release.get().await(20,TimeUnit.SECONDS);
                byte[] bytes=mockResponse.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type","application/json"); exchange.sendResponseHeaders(200,bytes.length); exchange.getResponseBody().write(bytes);
            } catch(InterruptedException error) { Thread.currentThread().interrupt(); } finally { exchange.close(); }
        });
        server.start();
        var client=new SchreibAiWorkflowClient("http://127.0.0.1:"+server.getAddress().getPort(),1800);
        var taskSnapshot=StoryWorkspace.snapshot(alpha,Map.of());
        client.buildContext("Alpha","English","Auftrag mit eigenem Schwerpunkt",taskSnapshot.documents(),taskSnapshot.contextDocuments());
        check(requestBody.get().get("instruction").equals("Auftrag mit eigenem Schwerpunkt"),"synthesis instruction");
        check(requestBody.get().get("documents").toString().contains("ENDE-DER-QUELLE"),"full source survives HTTP contract");
        check(SimpleJson.asArray(requestBody.get().get("contextDocuments")).size()==3,"complete retained context passed separately");
        client.writeScene("Alpha","Deutsch","Neue Szene","manuscript/new-scene.md",taskSnapshot.documents(),taskSnapshot.contextDocuments());
        check(requestBody.get().get("prompt").equals("Neue Szene") && requestBody.get().get("target").equals("manuscript/new-scene.md"),"scene contract");
        check(!requestBody.get().containsKey("steps") && !requestBody.get().containsKey("chapter"),"no invented steps/chapter input");
        StringBuilder controls=new StringBuilder(); for(char c=0;c<32;c++) controls.append(c);
        String controlsText=controls+" quotation: \" slash: \\ umlaut: ä emoji: 🌊";
        client.buildContext("Alpha","English","Escaping",List.of(new SchreibAiWorkflowClient.StoryDocument("sources/control.txt",controlsText)),List.of());
        check(SimpleJson.asString(SimpleJson.asObject(SimpleJson.asArray(requestBody.get().get("documents")).get(0)).get("content")).equals(controlsText),"all control characters roundtrip through HTTP JSON");
        mockResponse.set("{\"ok\":false,\"status\":\"error\",\"projectId\":\"Alpha\",\"error\":{\"message\":\"Teilauftrag unterbrochen\"},\"analysis\":{\"completedChunks\":7},\"file_changes\":[]}");
        try { client.buildContext("Alpha","English","Test",taskSnapshot.documents(),taskSnapshot.contextDocuments()); throw new AssertionError("HTTP200 error accepted"); }
        catch(SchreibAiWorkflowClient.WorkflowFailure expected) { check(expected.response().contains("completedChunks"),"typed failure retains partial evidence"); }
        expectFailure(()->SchreibAiWorkflowClient.parseResult(response("Beta","test.md","x"),"Alpha"),"project mismatch");
        expectFailure(()->SchreibAiWorkflowClient.parseResult("{\"file_changes\":[{\"path\":\"a.md\",\"content\":\"x\"},{\"path\":\"a.md\",\"content\":\"y\"}]}","Alpha"),"duplicate targets");
        System.out.println("PASS: actual HTTP contract, full long input, project identity, duplicate rejection and typed HTTP200 failures");

        Platform.startup(()->{});
        AtomicReference<FXMLLoader> loaded=new AtomicReference<>(); AtomicReference<Parent> pane=new AtomicReference<>();
        fx(()-> {
            FXMLLoader loader=new FXMLLoader(StoryUiRegression.class.getResource("/fxml/story_tab.fxml")); Parent root=loader.load();
            ((TextField)control(loader,"workspaceField")).setText(workspace.toString());
            ((StoryPaneController)loader.getController()).configure(client);
            Scene scene=new Scene(root,1280,860); scene.getStylesheets().add(StoryUiRegression.class.getResource("/css/chat.css").toExternalForm());
            loaded.set(loader); pane.set(root);
            check(((ComboBox<?>)control(loader,"languageCombo")).getValue().equals("Englisch"),"English default preserved");
            check(!((VBox)control(loader,"targetRow")).isManaged(),"target hidden for context mode");
            @SuppressWarnings("unchecked") ListView<StoryFile> files=control(loader,"sourceList");
            files.getSelectionModel().select(files.getItems().stream().filter(f->f.path().equals("sources/story-briefing.md")).findFirst().orElseThrow());
            ((TextArea)control(loader,"instructionArea")).setText("Kontext ordnen, widerspruechliche Aussagen sichtbar halten.");
        });
        FXMLLoader loader=loaded.get();
        verifyAgentAnalysis(server, loader, StoryAgentClient.Source.load(alpha, "sources/story-briefing.md"), audit);
        mockResponse.set(warningResponse(response("Alpha","overview/context.md","UI-Vorschlag: Alle belegten Motive bleiben sichtbar."),QUALITY_WARNING));
        entered.set(new CountDownLatch(1)); release.set(new CountDownLatch(1));
        fx(()->((Button)control(loader,"runTaskButton")).fire());
        check(entered.get().await(10,TimeUnit.SECONDS),"UI request reached server");
        fx(()-> { check(((VBox)control(loader,"projectPane")).isDisabled() && ((VBox)control(loader,"taskPane")).isDisabled(),"project and task inputs locked while running"); image(pane.get(),1280,860,audit.resolve("story-ui-running-1280.png")); });
        release.get().countDown(); waitIdle(loader); entered.set(null);release.set(null);
        fx(()-> {
            check(((Label)control(loader,"resultLabel")).getText().contains(QUALITY_WARNING),"quality warning visible in review");
            ((Button)control(loader,"recoverTaskButton")).fire();
            check(((Label)control(loader,"resultLabel")).getText().contains(QUALITY_WARNING),"quality warning visible after real UI recovery");
            check(((Label)control(loader,"sourcePathLabel")).getText().equals("sources/story-briefing.md"),"proposal did not replace editor path");
            check(((TextArea)control(loader,"sourceEditor")).getText().equals(briefingOriginal),"proposal did not replace source text");
            check(((ListView<?>)control(loader,"proposalList")).getItems().size()==1,"visible proposal list");
            ((TextArea)control(loader,"proposedArea")).setText("UI-gepruefter Kontext.");
            image(pane.get(),1280,860,audit.resolve("story-ui-1280.png"));
            image(pane.get(),920,530,audit.resolve("story-ui-920.png"));
            for(String id:List.of("recoverTaskButton","refreshProjectsButton")) {
                Button button=control(loader,id); check(button.getWidth()+.5>=button.prefWidth(-1),"button label not clipped at 920px: "+id);
            }
            image(pane.get(),620,530,audit.resolve("story-ui-620.png"));
            for(String id:List.of("recoverTaskButton","refreshProjectsButton")) {
                Button button=control(loader,id); check(button.getWidth()+.5>=button.prefWidth(-1),"button label not clipped at 620px story area: "+id);
            }
            ((Button)control(loader,"applyOneButton")).fire();
            check(Files.readString(alpha.resolve("overview/context.md")).equals("UI-gepruefter Kontext."),"explicit edited proposal applied");
            check(Files.readString(alpha.resolve("sources/story-briefing.md")).equals(briefingOriginal),"source untouched by proposal selection/apply");
        });
        mockResponse.set("{\"ok\":false,\"status\":\"error\",\"projectId\":\"Alpha\",\"error\":{\"message\":\"Test-Unterbrechung\"},\"analysis\":{\"completedChunks\":9},\"file_changes\":[]}");
        fx(()->((Button)control(loader,"runTaskButton")).fire()); waitIdle(loader);
        fx(()-> {
            check(((Button)control(loader,"applyAllButton")).isDisabled(),"failed task cannot be accepted");
            check(((TextArea)control(loader,"detailsArea")).getText().contains("completedChunks"),"failed analysis retained in details");
            var saved=StoryReviewStore.list(alpha).get(0); var failure=StoryReviewStore.open(alpha,saved.file());
            check(failure.failed && failure.raw.contains("completedChunks"),"failed analysis persisted on disk");
            ((ComboBox<StoryPaneController.Mode>)control(loader,"modeCombo")).setValue(StoryPaneController.Mode.WRITE);
            check(((VBox)control(loader,"targetRow")).isManaged(),"scene mode exposes labelled target");
            check(((TextField)control(loader,"targetPathField")).getText().equals("manuscript/szene-001.md"),"UI fresh target default");
            ((TextField)control(loader,"targetPathField")).setText("manuscript/scene.md");
            check(((Label)control(loader,"targetHintLabel")).getText().contains("gesamten Inhalt"),"existing target replacement warning");
            var beforeRequest=requestBody.get();
            ((TextArea)control(loader,"instructionArea")).setText("a".repeat(1200));
            ((Button)control(loader,"runTaskButton")).fire();
            check(requestBody.get()==beforeRequest && !((VBox)control(loader,"projectPane")).isDisabled(),"overbudget UI task rejected before request");
            check(((Label)control(loader,"statusLabel")).getText().contains("einschliesslich Dateiverweis"),"UI budget error explains source reference");
            ((TextArea)control(loader,"instructionArea")).setText("Die naechste Szene aus Sicht der Forscherin schreiben. Bestehende Fakten erhalten.");
            ((TextField)control(loader,"targetPathField")).setText("manuscript/szene-001.md");
        });
        mockResponse.set(response("Alpha","manuscript/szene-001.md","Am anderen Ufer bemerkte die Forscherin das schwache Licht im alten Bootshaus. Sie hielt an und verglich es mit ihrer letzten Notiz."));
        fx(()->((Button)control(loader,"runTaskButton")).fire()); waitIdle(loader);
        fx(()-> {
            check(requestBody.get().get("target").equals("manuscript/szene-001.md"),"real UI scene target payload");
            check(((ListView<?>)control(loader,"proposalList")).getItems().size()==1,"scene proposal ready for manual review");
            image(pane.get(),1280,860,audit.resolve("story-ui-scene-1280.png"));
            image(pane.get(),920,530,audit.resolve("story-ui-scene-920.png"));
            var columns=(SplitPane)pane.get().lookup(".content-split");
            ((ScrollPane)columns.getItems().get(1)).setVvalue(1);
            image(pane.get(),1280,860,audit.resolve("story-ui-review-1280.png"));
            ((TextField)control(loader,"projectNameField")).setText("Meine neue Story");
            ((TextArea)control(loader,"briefingArea")).setText("Eine Stadt an zwei Kuesten. Zwei Figuren beurteilen dasselbe Ereignis unterschiedlich.\n\nDas Briefing haelt Motive, Welt, offene Fragen und besondere Anforderungen als Quelle fest.");
            for(var node:pane.get().lookupAll(".titled-pane")) if(node instanceof TitledPane titled && titled.getText().equals("Neues Projekt anlegen")) titled.setExpanded(true);
            ((ScrollPane)columns.getItems().get(0)).setVvalue(0);
            image(pane.get(),1280,860,audit.resolve("story-ui-new-project-1280.png"));
        });
        System.out.println("PASS: real FXML/controller, locked task inputs, independent source/proposal editors, manual acceptance and persisted failure evidence");
        System.out.println("PASS: explicit bounded server warning, legacy warning flags and visible quality warning after journal/UI recovery");
        System.out.println("PASS: PNG snapshots at ordinary and minimum window size; raw details collapsed by default");
        server.stop(0); Platform.exit(); System.out.println("ALL STORY UI REGRESSIONS PASSED");
    }
}
