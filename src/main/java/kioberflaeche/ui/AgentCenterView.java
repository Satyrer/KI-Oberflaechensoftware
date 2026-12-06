package kioberflaeche.ui;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import kioberflaeche.agent.N8nJobClient;
import kioberflaeche.document.DocumentPipeline;
import kioberflaeche.story.StoryAgentClient;
import kioberflaeche.story.StoryReviewStore;
import kioberflaeche.system.BlenderWerkzeugClient;
import kioberflaeche.system.OperatorSettings;
import kioberflaeche.util.SimpleJson;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Auftragszentrale: Story mit Dokumentstrecke, Auftragsliste für Story und Sport (Status, Ergebnis, Abbruch),
 * Sportauftrag und Blender-Werkzeug. Der Programmieragent behält seinen eigenen Bereich.
 */
public final class AgentCenterView {
    private final OperatorSettings settings;
    private final N8nJobClient story, sport;
    private final TabPane root = new TabPane();
    private final PasswordField storyToken = new PasswordField(), sportToken = new PasswordField();

    public AgentCenterView(String n8nBase, OperatorSettings settings) {
        this.settings = settings;
        story = new N8nJobClient(n8nBase, N8nJobClient.Agent.STORY);
        sport = new N8nJobClient(n8nBase, N8nJobClient.Agent.SPORT);
        preload(storyToken, settings.storyTokenFile());
        preload(sportToken, settings.sportTokenFile());
        root.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        root.getTabs().addAll(new Tab("Story-Test", StoryAnalysisDialog.testPane(new StoryAgentClient(n8nBase), storyTokenMirror())),
                new Tab("Story mit Dokument", documentTab()), new Tab("Aufträge", jobsTab()),
                new Tab("Sportauftrag", sportTab()), new Tab("Blender-Werkzeug", blenderTab()));
    }

    public Node node() { return root; }

    private static void preload(PasswordField field, Path file) {
        try { field.setText(OperatorSettings.readToken(file)); } catch (IOException ignored) { /* manuell eintragen */ }
        field.setPromptText("Projektschlüssel (wird nicht gespeichert)");
    }

    private static Label help(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().add("remote-admin-help");
        return l;
    }

    private static void run(Label status, List<? extends Node> lock, String busy, Task task) {
        lock.forEach(b -> b.setDisable(true));
        status.setText(busy);
        AgentRoomView.background(() -> {
            try {
                String done = task.call();
                Platform.runLater(() -> status.setText(done));
            } catch (Exception ex) {
                Platform.runLater(() -> status.setText("Fehler: " + ex.getMessage()));
            } finally {
                Platform.runLater(() -> lock.forEach(b -> b.setDisable(false)));
            }
        });
    }

    @FunctionalInterface private interface Task { String call() throws Exception; }

    // ---------------------------------------------------------------- Story mit Dokument (UI-02)
    private Node documentTab() {
        TextField file = new TextField(); file.setEditable(false); file.setPromptText("PDF, Bild (PNG/JPEG/TIFF) oder UTF-8-Text (TXT/MD)");
        Button choose = new Button("Datei wählen …");
        Button inspect = new Button("Dokument prüfen");
        Label hash = new Label();
        ListView<Integer> pages = new ListView<>();
        pages.setPrefWidth(150);
        ComboBox<String> view = new ComboBox<>();
        TextArea text = new TextArea(); text.setEditable(false); text.setWrapText(true);
        Label limits = help("");
        TextField reviewer = new TextField(); reviewer.setPromptText("Name der prüfenden Person");
        TextField project = new TextField("story-abnahme");
        TextField key = new TextField(); key.setPromptText("eindeutiger Anfrageschlüssel, z. B. kapitel3-r1");
        TextArea instruction = new TextArea("Setze die Geschichte am Ende des Dokuments in zwei Sätzen fort.");
        instruction.setPrefRowCount(2); instruction.setWrapText(true);
        Button prepare = new Button("Sichtentscheidung binden und Aufträge erzeugen");
        Button sendIndex = new Button("Indexauftrag senden");
        Button sendContinue = new Button("Fortsetzungsauftrag senden");
        sendIndex.setDisable(true); sendContinue.setDisable(true);
        Label status = new Label("Noch kein Dokument geprüft."); status.setWrapText(true);
        TextArea log = new TextArea(); log.setEditable(false); log.setWrapText(true); log.setPrefRowCount(6);
        List<Node> lock = List.of(choose, inspect, prepare, reviewer, project, key, instruction, pages, view);

        final DocumentPipeline pipeline = new DocumentPipeline(settings.documentRunner(), settings.documentStore(), settings.python());
        final Map<Integer, String> chosen = new LinkedHashMap<>();
        final DocumentPipeline.Inspection[] current = new DocumentPipeline.Inspection[1];
        final DocumentPipeline.Orders[] orders = new DocumentPipeline.Orders[1];
        Runnable invalidateOrders = () -> {
            if (orders[0] != null) status.setText("Eingabe geändert. Bitte die Sichtentscheidung und Aufträge erneut binden.");
            orders[0] = null;
            sendIndex.setDisable(true);
            sendContinue.setDisable(true);
        };
        for (var field : List.of(reviewer, project, key, instruction)) {
            field.textProperty().addListener((obs, before, after) -> invalidateOrders.run());
        }
        Runnable clearInspection = () -> {
            invalidateOrders.run();
            current[0] = null;
            chosen.clear();
            pages.getItems().clear();
            view.getItems().clear();
            text.clear();
            limits.setText("");
            log.clear();
        };
        file.textProperty().addListener((obs, before, after) -> {
            clearInspection.run();
            hash.setText("");
            status.setText("Datei gewählt. Bitte das Dokument prüfen.");
        });

        choose.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Dokumente", "*.pdf", "*.png", "*.jpg", "*.jpeg", "*.tif", "*.tiff", "*.txt", "*.md"));
            File f = fc.showOpenDialog(root.getScene().getWindow());
            if (f != null) {
                file.setText(f.getAbsolutePath());
                AgentRoomView.background(() -> {
                    try {
                        String h = DocumentPipeline.sha256(f.toPath());
                        Platform.runLater(() -> { if (file.getText().equals(f.getAbsolutePath())) hash.setText("Original SHA-256 " + h); });
                    } catch (IOException ex) {
                        Platform.runLater(() -> { if (file.getText().equals(f.getAbsolutePath())) hash.setText("Hash nicht lesbar: " + ex.getMessage()); });
                    }
                });
            }
        });
        pages.getSelectionModel().selectedItemProperty().addListener((o, a, page) -> {
            view.getItems().clear(); text.clear();
            if (page == null || current[0] == null) return;
            for (DocumentPipeline.PageView v : current[0].pages().getOrDefault(page, List.of())) view.getItems().add(v.view());
            view.getSelectionModel().select(chosen.getOrDefault(page, view.getItems().isEmpty() ? null : view.getItems().getFirst()));
        });
        view.valueProperty().addListener((o, a, v) -> {
            Integer page = pages.getSelectionModel().getSelectedItem();
            if (page == null || v == null || current[0] == null) return;
            if (!v.equals(chosen.put(page, v))) invalidateOrders.run();
            current[0].pages().getOrDefault(page, List.of()).stream().filter(x -> x.view().equals(v)).findFirst()
                    .ifPresent(x -> text.setText(x.text()));
        });
        inspect.setOnAction(e -> {
            if (file.getText().isBlank()) { status.setText("Bitte zuerst eine Datei wählen."); return; }
            clearInspection.run();
            Path src = Path.of(file.getText());
            run(status, lock, "Dokumentworker prüft das Original im Gast (netzlos) …", () -> {
                String label = src.getFileName().toString().replaceAll("\\.[^.]*$", "");
                DocumentPipeline.Inspection ins = pipeline.inspect(src, label);
                Platform.runLater(() -> {
                    current[0] = ins;
                    chosen.clear();
                    ins.pages().forEach((p, views) -> chosen.put(p, views.stream().anyMatch(v -> v.view().equals("native")) ? "native" : views.getFirst().view()));
                    pages.setItems(FXCollections.observableArrayList(ins.pages().keySet()));
                    pages.getSelectionModel().selectFirst();
                    limits.setText("Einschränkungen laut Dokumentworker (werden mit der Freigabe ausdrücklich bestätigt): "
                            + String.join(", ", ins.limitations()) + (ins.findings().isEmpty() ? "" : " · Befunde: " + ins.findings().size()));
                    log.setText("Berichtspaket: " + ins.packageDir());
                });
                return "Geprüft: " + ins.pageCount() + " Seite(n). Je Seite die Textfassung wählen und prüfen.";
            });
        });
        prepare.setOnAction(e -> {
            if (current[0] == null) { status.setText("Bitte zuerst das Dokument prüfen."); return; }
            if (!key.getText().matches("[a-z0-9][a-z0-9-]{2,60}")) { status.setText("Anfrageschlüssel: Kleinbuchstaben, Ziffern, Bindestrich (3–61 Zeichen)."); return; }
            invalidateOrders.run();
            var inspection = current[0];
            var selections = Map.copyOf(chosen);
            String reviewerName = reviewer.getText(), projectId = project.getText().strip();
            String requestKey = key.getText().strip(), brief = instruction.getText().strip();
            run(status, lock, "Sichtentscheidung und Aufträge werden gebunden …", () -> {
                DocumentPipeline.Orders o = pipeline.prepare(inspection, selections, reviewerName, projectId, requestKey, brief);
                Platform.runLater(() -> {
                    orders[0] = o;
                    log.setText("Berichtspaket: " + o.packageDir() + "\nEingabebindung:\n" + StoryReviewStore.json(o.binding()));
                    sendIndex.setDisable(false); sendContinue.setDisable(false);
                });
                return "Aufträge erzeugt und an Original, Prüfbericht und Sichtentscheidung gebunden.";
            });
        });
        List<Node> sendLock = new ArrayList<>(lock);
        sendLock.addAll(List.of(sendIndex, sendContinue));
        sendIndex.setOnAction(e -> send(status, log, orders[0], true, sendLock));
        sendContinue.setOnAction(e -> send(status, log, orders[0], false, sendLock));

        GridPane form = new GridPane(); form.setHgap(8); form.setVgap(6);
        form.addRow(0, new Label("Prüfer/in"), reviewer);
        form.addRow(1, new Label("Storyprojekt"), project);
        form.addRow(2, new Label("Anfrageschlüssel"), key);
        form.addRow(3, new Label("Projektschlüssel"), storyToken);
        form.addRow(4, new Label("Anweisung"), instruction);
        GridPane.setHgrow(reviewer, Priority.ALWAYS);
        VBox right = new VBox(6, new HBox(6, new Label("Textfassung"), view), text, limits);
        VBox.setVgrow(text, Priority.ALWAYS);
        SplitPane split = new SplitPane(pages, right);
        split.setDividerPositions(0.18);
        split.setPrefHeight(320);
        VBox box = new VBox(8, help("Dokumentstrecke: Das Original wird kopiert und im netzlosen VM-Container geprüft (native Textschicht, OCR, Text). "
                + "Je Seite eine Textfassung wählen; Prüfbericht, Sichtentscheidung und beide Storyaufträge werden per SHA-256 gebunden "
                + "und im Berichtspaket unter 00_Ausgaben/Desktop-Dokumentstrecke abgelegt."),
                new HBox(6, file, choose, inspect), hash, split, form, new HBox(8, prepare, sendIndex, sendContinue), status, log);
        HBox.setHgrow(file, Priority.ALWAYS);
        box.setPadding(new Insets(12));
        ScrollPane sp = new ScrollPane(box); sp.setFitToWidth(true);
        return sp;
    }

    private void send(Label status, TextArea log, DocumentPipeline.Orders orders, boolean index, List<Node> sendLock) {
        if (orders == null) return;
        String body = index ? orders.indexBody() : orders.continueBody();
        String token = storyToken.getText();
        run(status, sendLock, "Auftrag wird an den Storyagenten übergeben …", () -> {
            N8nJobClient.Reply r = story.submit(body, token);
            String id = SimpleJson.asString(r.object().get("id"));
            Files.writeString(orders.packageDir().resolve((index ? "Index" : "Fortsetzung") + "-Annahme.json"),
                    StoryReviewStore.json(Map.of("status", r.status(), "antwort", r.body() == null ? Map.of() : r.body())));
            Platform.runLater(() -> log.appendText("\n" + (index ? "Index" : "Fortsetzung") + ": " + r.describe() + " ID " + id));
            if (!r.ok()) throw new IOException("Storyagent " + r.describe());
            return (index ? "Indexauftrag" : "Fortsetzungsauftrag") + " angenommen (HTTP " + r.status() + "), ID " + id
                    + ". Fortschritt im Reiter „Aufträge“.";
        });
    }

    // ---------------------------------------------------------------- Aufträge (UI-05)
    private Node jobsTab() {
        ComboBox<N8nJobClient.Agent> which = new ComboBox<>(FXCollections.observableArrayList(N8nJobClient.Agent.values()));
        which.getSelectionModel().selectFirst();
        Button list = new Button("Aufträge laden"), status = new Button("Status"), result = new Button("Ergebnis"),
                events = new Button("Ereignisse"), cancel = new Button("Abbrechen"), health = new Button("Dienst prüfen");
        cancel.getStyleClass().add("danger-button");
        ListView<String> jobs = new ListView<>();
        jobs.setPrefWidth(420);
        TextArea out = new TextArea(); out.setEditable(false); out.setWrapText(true);
        Label info = new Label("Auftragsliste über den n8n-Einstieg des gewählten Agenten."); info.setWrapText(true);
        List<Button> lock = List.of(list, status, result, events, cancel, health);
        Supplier<N8nJobClient> client = () -> which.getValue() == N8nJobClient.Agent.STORY ? story : sport;
        Supplier<String> token = () -> which.getValue() == N8nJobClient.Agent.STORY ? storyToken.getText() : sportToken.getText();
        Supplier<String> id = () -> {
            String s = jobs.getSelectionModel().getSelectedItem();
            return s == null ? "" : s.split(" ")[0];
        };
        health.setOnAction(e -> run(info, lock, "Prüfe Dienst …", () -> {
            N8nJobClient.Reply r = client.get().health(token.get());
            Platform.runLater(() -> out.setText(StoryReviewStore.json(r.body() == null ? Map.of() : r.body())));
            return which.getValue() + ": " + r.describe();
        }));
        list.setOnAction(e -> run(info, lock, "Lade Aufträge …", () -> {
            N8nJobClient.Reply r = client.get().list(token.get());
            if (!r.ok()) throw new IOException(r.describe());
            List<String> rows = new ArrayList<>();
            for (Object o : N8nJobClient.jobs(r)) {
                Map<String, Object> j = SimpleJson.asObject(o);
                rows.add(SimpleJson.asString(j.get("id")) + "  " + SimpleJson.asString(j.getOrDefault("state", j.get("status")))
                        + "  " + SimpleJson.asString(j.getOrDefault("operation", "")) + "  " + SimpleJson.asString(j.getOrDefault("request_key", "")));
            }
            Platform.runLater(() -> jobs.setItems(FXCollections.observableArrayList(rows)));
            return rows.size() + " Auftrag/Aufträge geladen.";
        }));
        status.setOnAction(e -> show(info, out, lock, () -> client.get().status(id.get(), token.get())));
        result.setOnAction(e -> show(info, out, lock, () -> client.get().result(id.get(), token.get())));
        events.setOnAction(e -> show(info, out, lock, () -> client.get().events(id.get(), token.get())));
        cancel.setOnAction(e -> show(info, out, lock, () -> client.get().cancel(id.get(), token.get())));
        GridPane tokens = new GridPane(); tokens.setHgap(8); tokens.setVgap(6);
        tokens.addRow(0, new Label("Schlüssel Story"), storyTokenMirror());
        tokens.addRow(1, new Label("Schlüssel Sport"), sportToken);
        SplitPane split = new SplitPane(jobs, out);
        split.setDividerPositions(0.4);
        VBox box = new VBox(8, help("Status, Ergebnis und Ereignisse werden vom Dienst über die stabile Auftrags-ID abgerufen. "
                + "Abbrechen sendet den Abbruch an den Dienst; der bestätigte Endstatus erscheint danach im Status."),
                tokens, new HBox(8, which, health, list, status, result, events, cancel), split, info);
        VBox.setVgrow(split, Priority.ALWAYS);
        box.setPadding(new Insets(12));
        return box;
    }

    /** Zweites Feld, das den Story-Schlüssel spiegelt (gleicher Wert in beiden Reitern). */
    private PasswordField storyTokenMirror() {
        PasswordField mirror = new PasswordField();
        mirror.textProperty().bindBidirectional(storyToken.textProperty());
        return mirror;
    }

    private interface Call { N8nJobClient.Reply call() throws Exception; }

    private static void show(Label info, TextArea out, List<Button> lock, Call call) {
        run(info, lock, "Abfrage läuft …", () -> {
            N8nJobClient.Reply r = call.call();
            Platform.runLater(() -> out.setText(r.describe() + "\n\n" + StoryReviewStore.json(r.body() == null ? Map.of() : r.body())));
            return r.describe();
        });
    }

    // ---------------------------------------------------------------- Sportauftrag
    private Node sportTab() {
        TextArea body = new TextArea("""
                {
                  "request_key": "desktop-sport-001",
                  "video": {"path": "/media/<datei>.mp4", "sha256": "<64 hexadezimale Zeichen>"},
                  "modules": [{"id": "sport", "revision": "0.3.1"}],
                  "model_id": "qwen3-vl-2b-instruct",
                  "budgets": {"max_calls": 40, "wall_seconds": 3600, "call_seconds": 120},
                  "archive_mode": "results",
                  "options": {}
                }""");
        body.setStyle("-fx-font-family: 'Consolas', monospace;");
        VBox.setVgrow(body, Priority.ALWAYS);
        Button submit = new Button("Sportauftrag einreichen");
        Label info = new Label(); info.setWrapText(true);
        submit.setOnAction(e -> run(info, List.of(submit), "Übergabe …", () -> {
            N8nJobClient.Reply r = sport.submit(body.getText(), sportToken.getText());
            if (!r.ok()) throw new IOException("Sportagent " + r.describe());
            return "Angenommen: " + r.describe() + " ID " + SimpleJson.asString(r.object().get("id"));
        }));
        VBox box = new VBox(8, help("Das Video muss im registrierten Medieneingang des Gasts liegen (/srv/schreibai-sport-input, im Dienst /media) "
                + "und die SHA-256 muss stimmen. Der Dienst prüft Pfad, Prüfsumme, Modul und Budgets und lehnt Abweichungen mit Fehlercode ab."),
                body, new HBox(8, new Label("Schlüssel Sport"), sportTokenMirror(), submit), info);
        box.setPadding(new Insets(12));
        return box;
    }

    private PasswordField sportTokenMirror() {
        PasswordField mirror = new PasswordField();
        mirror.textProperty().bindBidirectional(sportToken.textProperty());
        return mirror;
    }

    // ---------------------------------------------------------------- Blender-Werkzeug
    private Node blenderTab() {
        TextField model = new TextField(); model.setEditable(false); model.setPromptText("OBJ, GLB/GLTF, STL oder PLY");
        Button choose = new Button("Modell wählen …");
        List<CheckBox> ops = new ArrayList<>();
        for (String op : BlenderWerkzeugClient.OPERATIONS) {
            CheckBox c = new CheckBox(op);
            c.setSelected(!op.equals("export_gltf"));
            ops.add(c);
        }
        ComboBox<Integer> edge = new ComboBox<>(FXCollections.observableArrayList(512, 768, 1024, 1536));
        edge.getSelectionModel().select(Integer.valueOf(768));
        TextField purpose = new TextField("Modell prüfen, glätten, abwickeln und Vorschau rendern");
        Button start = new Button("Im Agentenraum ausführen");
        Label info = new Label("Kein Auftrag."); info.setWrapText(true);
        TextArea out = new TextArea(); out.setEditable(false); out.setWrapText(true); out.setPrefRowCount(10);
        FlowPane previews = new FlowPane(8, 8);
        BlenderWerkzeugClient client = new BlenderWerkzeugClient(settings.blenderScript(), settings.blenderStore());
        choose.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("3D-Modelle", "*.obj", "*.glb", "*.gltf", "*.stl", "*.ply"));
            File f = fc.showOpenDialog(root.getScene().getWindow());
            if (f != null) model.setText(f.getAbsolutePath());
        });
        start.setOnAction(e -> {
            if (model.getText().isBlank()) { info.setText("Bitte ein Modell wählen."); return; }
            List<String> selected = ops.stream().filter(CheckBox::isSelected).map(CheckBox::getText).toList();
            previews.getChildren().clear();
            run(info, List.of(start, choose), "Blender läuft im Agentenraum (jederzeit über „Agentenraum“ beendbar) …", () -> {
                BlenderWerkzeugClient.Run r = client.run(BlenderWerkzeugClient.order(selected, edge.getValue(), purpose.getText()), Path.of(model.getText()));
                StringBuilder sb = new StringBuilder("Ablage: " + r.folder() + "\n");
                for (Object o : SimpleJson.asArray(r.receipt().get("schritte"))) {
                    Map<String, Object> s = SimpleJson.asObject(o);
                    Map<String, Object> b = SimpleJson.asObject(s.get("bericht"));
                    Map<String, Object> k = SimpleJson.asObject(b.containsKey("nachher") ? b.get("nachher") : b.get("kennzahlen"));
                    sb.append("\n").append(s.get("schritt")).append(". ").append(s.get("operation")).append(": Exit ").append(s.get("exit"))
                            .append(", ").append(s.get("sekunden")).append(" s");
                    if (!k.isEmpty()) sb.append(" · Flächen ").append(k.get("flaechen")).append(", geschlossen ").append(k.get("geschlossen"))
                            .append(", Maße ").append(k.get("masse_m"));
                }
                List<Path> images = new ArrayList<>();
                if (Files.isDirectory(r.folder())) try (var s = Files.list(r.folder())) {
                    s.filter(p -> p.getFileName().toString().endsWith(".png")).sorted().forEach(images::add);
                }
                Platform.runLater(() -> {
                    out.setText(sb.toString());
                    for (Path p : images) {
                        ImageView iv = new ImageView(new Image(p.toUri().toString(), 320, 320, true, true));
                        previews.getChildren().add(new VBox(2, iv, new Label(p.getFileName().toString())));
                    }
                });
                return "Status: " + SimpleJson.asString(r.receipt().get("status")) + " · Auftrag " + SimpleJson.asString(r.receipt().get("auftrag_id"));
            });
        });
        HBox.setHgrow(model, Priority.ALWAYS);
        HBox opsRow = new HBox(10); opsRow.getChildren().addAll(ops);
        VBox box = new VBox(8, help("Blender 5.2.4 LTS im Gast mit festen Operationen (keine freien Skripte). Jeder Schritt läuft als eigene "
                + "Einheit im Agentenraum ohne Netz. Ergebnisse und Quittung landen unter 00_Ausgaben/Desktop-Blender."),
                new HBox(6, model, choose), opsRow, new HBox(8, new Label("Kantenlänge Vorschau"), edge, new Label("Zweck"), purpose),
                start, info, out, new ScrollPane(previews));
        HBox.setHgrow(purpose, Priority.ALWAYS);
        box.setPadding(new Insets(12));
        ScrollPane sp = new ScrollPane(box); sp.setFitToWidth(true);
        return sp;
    }
}
