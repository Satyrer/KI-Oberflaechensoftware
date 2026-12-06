package kioberflaeche.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import kioberflaeche.story.StoryAgentClient;
import kioberflaeche.story.StoryAgentClient.Operation;
import kioberflaeche.story.StoryReviewStore;
import kioberflaeche.story.StoryWorkspace;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class StoryAnalysisDialog {
    private StoryAnalysisDialog() {}

    public static Stage open(Window owner, StoryAgentClient client, StoryAgentClient.Source source,
                             String language, String model, String initialInstruction) {
        return open(owner, client, source.project(), source, language, model, initialInstruction);
    }

    public static Stage open(Window owner, StoryAgentClient client, String projectName, StoryAgentClient.Source source,
                             String language, String model, String initialInstruction) {
        var stage = new Stage();
        if (owner != null) stage.initOwner(owner);
        stage.setTitle("Storyagent · Analyse und Fortsetzung");
        PasswordField token = new PasswordField();
        var form = form(client, projectName, source, language, model, initialInstruction, token, false);
        stage.setOnHidden(event -> token.clear());
        stage.setScene(new Scene(form, 960, 650));
        stage.show();
        return stage;
    }

    public static ScrollPane testPane(StoryAgentClient client, PasswordField projectKey) {
        var form = form(client, "story-abnahme", null, "Deutsch", "mistral-rag", "", projectKey, true);
        var scroll = new ScrollPane(form);
        scroll.setFitToHeight(true);
        scroll.setFitToWidth(true);
        return scroll;
    }

    private static VBox form(StoryAgentClient client, String projectName, StoryAgentClient.Source source,
                             String language, String model, String initialInstruction, PasswordField token, boolean test) {
        Label heading = new Label((test ? "" : projectName + (source == null ? "" : " / " + source.path()) + " · ")
                + model + " · " + language + (test ? " · bis zu 600 Sekunden je Modellaufruf" : ""));
        heading.setWrapText(true);
        TextArea original = new TextArea(test
                ? "Vor dem Gewitter legte Mara den Messingschlüssel in die blaue Schublade. Als der Strom ausfiel, kam Nilo mit einer Lampe in die Werkstatt."
                : source == null ? "" : source.text());
        original.setEditable(test);
        if (test) original.setId("storyTestSource");
        original.setPrefRowCount(5);
        original.setWrapText(true);
        TextArea analysis = new TextArea();
        analysis.setEditable(false);
        analysis.setWrapText(true);
        analysis.setId("storyAnalysisReport");
        TextField project = new TextField(projectName.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,95}") ? projectName : "");
        project.setPromptText("Serverseitig registrierte Projektkennung");
        token.setId("storyAnalysisKey");
        token.setPromptText("Zu dieser Projektkennung gehörender Schlüssel");
        TextField instruction = new TextField(initialInstruction);
        instruction.setId("storyAgentInstruction");
        instruction.setPromptText("Optionaler Analyseschwerpunkt");
        ComboBox<Operation> operation = new ComboBox<>();
        if (test) operation.getItems().setAll(Operation.ANALYZE, Operation.CONTINUE);
        else if (source == null) operation.getItems().setAll(Operation.CONTINUE);
        else operation.getItems().setAll(Operation.values());
        operation.setValue(Operation.ANALYZE);
        operation.setId("storyAgentOperation");
        TextField contextId = new TextField();
        contextId.setId("storyContextId");
        contextId.setPromptText("Kontextkennung einfügen oder leer lassen, um die lokale Quelle zu verwenden");
        contextId.setVisible(false);
        contextId.managedProperty().bind(contextId.visibleProperty());
        CheckBox fantasy = new CheckBox("Fantasy"), violence = new CheckBox("Gewalt"), intimacy = new CheckBox("Intimität");
        CheckBox medicalReference = new CheckBox("Humanmedizin als Fachquelle");
        medicalReference.setId("storyMedicalReference");
        CheckBox moralAnalysis = new CheckBox("Moralmodul · Absicht und Einvernehmen");
        moralAnalysis.setId("storyMoralAnalysis");
        moralAnalysis.visibleProperty().bind(operation.valueProperty().isEqualTo(Operation.ANALYZE));
        moralAnalysis.managedProperty().bind(moralAnalysis.visibleProperty());
        CheckBox archiveSteps = new CheckBox("Iterationsschritte ablegen");
        archiveSteps.setSelected(true);
        TextField jobId = new TextField();
        jobId.setId("storyAnalysisJobId");
        jobId.setPromptText("ID zum Wiederöffnen einer Analyse dieser Quellrevision");
        Label status = new Label(test ? "Der Test verwendet den Text im Feld Testquelle." :
                "Die Analyse verwendet den gespeicherten Stand der ausgewählten Datei.");
        status.setId("storyAnalysisStatus");
        status.setWrapText(true);
        Button submit = new Button("Analyse mit Speicherung starten"), fetch = new Button("Auftrag abrufen");
        if (test) submit.setText("Story-Test starten");
        submit.setId("storyAnalysisSubmit");
        fetch.setId("storyAnalysisFetch");
        FlowPane modules = new FlowPane(9,4,fantasy,violence,intimacy,medicalReference,moralAnalysis);
        VBox inputs = new VBox(5, new Label("Projektkennung und Projektschlüssel"), project, token, operation,
                contextId, instruction, modules, archiveSteps);
        operation.valueProperty().addListener((obs, old, selected) -> {
            boolean writing = selected == Operation.CONTINUE, index = selected == Operation.INDEX;
            contextId.setVisible(!test && selected != Operation.ANALYZE);
            contextId.setEditable(writing);
            contextId.setPromptText(index ? "Die Kontextkennung erscheint nach dem Speichern." :
                    "Kontextkennung einfügen oder leer lassen, um die lokale Quelle zu verwenden");
            instruction.setDisable(index);
            instruction.setPromptText(writing ? "Was soll als Nächstes geschehen?" : "Optionaler Analyseschwerpunkt");
            modules.setDisable(index);
            violence.setText(writing ? "Gewalt im Schreibauftrag" : "Gewalt");
            intimacy.setText(writing ? "Intimität im Schreibauftrag (nicht explizit)" : "Intimität");
            if (!test) submit.setText(selected.toString());
            jobId.setPromptText("Auftrags-ID zum Wiederöffnen");
        });
        project.textProperty().addListener((obs, old, value) -> contextId.clear());
        if (source == null && !test) {
            operation.setValue(Operation.CONTINUE);
            contextId.setPromptText("Kontextkennung des gespeicherten Textes eingeben");
            status.setText("Diese Fortsetzung verwendet den gespeicherten Kontext des Projekts.");
        }
        String[] session = {UUID.randomUUID().toString()};
        Thread[] worker = {null};
        java.util.function.Consumer<Boolean> execute = start -> {
            if (worker[0] != null) return;
            String id = jobId.getText().strip(), credential = token.getText(), projectId = project.getText().strip();
            if (credential.isBlank()) {
                status.setText("Bitte den Projektschlüssel eingeben oder agent.story.tokenFile in der lokalen Konfiguration setzen.");
                token.requestFocus();
                return;
            }
            String sample = original.getText();
            if (test && sample.isBlank()) {
                status.setText("Bitte einen Text als Testquelle eingeben.");
                return;
            }
            StoryAgentClient.Source boundSource = test
                    ? new StoryAgentClient.Source(projectId, "sources/story-test.txt", sample, StoryWorkspace.hash(sample))
                    : source;
            String brief = instruction.getText();
            Operation selected = operation.getValue();
            String binding = !test && selected == Operation.CONTINUE ? contextId.getText().strip() : "";
            boolean f = fantasy.isSelected(), v = violence.isSelected(), i = intimacy.isSelected(), full = archiveSteps.isSelected();
            boolean medicine = medicalReference.isSelected();
            boolean moral = selected == Operation.ANALYZE && moralAnalysis.isSelected();
            List<Object> keyFields = new ArrayList<>(List.of(session[0], projectId, selected.name(),
                    binding, boundSource == null ? "" : boundSource.hash(), brief, f, v, i, full, medicine));
            if (moral) keyFields.add("story-moral");
            String key = StoryWorkspace.hash(StoryReviewStore.json(keyFields));
            status.setText(start ? "Auftrag wird eingereicht …" : "Auftragsstand wird geladen …");
            analysis.clear();
            inputs.setDisable(true);
            original.setEditable(false);
            jobId.setEditable(false);
            submit.setDisable(true);
            fetch.setDisable(true);
            Window window = submit.getScene().getWindow();
            javafx.event.EventHandler<WindowEvent> onHidden = event -> {
                if (worker[0] != null) worker[0].interrupt();
            };
            window.addEventHandler(WindowEvent.WINDOW_HIDDEN, onHidden);
            worker[0] = Thread.startVirtualThread(() -> {
                try {
                    String job = start ? client.submit(selected, boundSource, binding, projectId, key, credential, language,
                            model, selected == Operation.INDEX ? "" : brief, f, v, i, full, medicine, moral) : id;
                    Platform.runLater(() -> { if (window.isShowing()) jobId.setText(job); });
                    while (!Thread.currentThread().isInterrupted()) {
                        var state = client.state(job, credential);
                        String current = String.valueOf(state.get("state"));
                        if (List.of("completed", "failed", "cancelled", "interrupted", "exhausted").contains(current)) {
                            var result = client.report(job, credential, boundSource, selected, binding);
                            String title = "completed".equals(current) ? "Bericht geladen." : "Teilbericht geladen · " + current + ".";
                            Platform.runLater(() -> {
                                if (window.isShowing()) {
                                    if (test) session[0] = UUID.randomUUID().toString();
                                    analysis.setText(result.text());
                                    if (!test && !result.contextId().isEmpty()) contextId.setText(result.contextId());
                                    status.setText(selected == Operation.ANALYZE ? title + " Die vorhandenen Originalspannen sind abgeglichen." : title);
                                }
                            });
                            break;
                        }
                        String reason = state.get("error") == null ? "" : " · " + state.get("error");
                        Platform.runLater(() -> { if (window.isShowing()) status.setText("Auftrag " + job + " · " + current + reason); });
                        if (!"queued".equals(current) && !"running".equals(current)) break;
                        Thread.sleep(3000);
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (Exception error) {
                    Platform.runLater(() -> { if (window.isShowing()) status.setText("Abruf oder Einreichung fehlgeschlagen. " + error.getMessage()); });
                } finally {
                    Platform.runLater(() -> {
                        window.removeEventHandler(WindowEvent.WINDOW_HIDDEN, onHidden);
                        worker[0] = null;
                        inputs.setDisable(false);
                        original.setEditable(test);
                        jobId.setEditable(true);
                        submit.setDisable(false);
                        fetch.setDisable(false);
                    });
                }
            });
        };
        submit.setOnAction(e -> execute.accept(true));
        fetch.setOnAction(e -> execute.accept(false));
        VBox sourceBox = new VBox(5, new Label(test ? "Testquelle" : "Lokales Original · SHA-256 " + (source == null ? "" : source.hash())), original);
        VBox resultBox = new VBox(5, new Label("Auftragsergebnis und Quellen"), analysis);
        VBox.setVgrow(original, Priority.ALWAYS);
        VBox.setVgrow(analysis, Priority.ALWAYS);
        SplitPane comparison = new SplitPane();
        if (source != null && !test) comparison.getItems().add(sourceBox);
        comparison.getItems().add(resultBox);
        VBox root = new VBox(8, heading, inputs);
        if (test) root.getChildren().add(sourceBox);
        root.getChildren().addAll(new FlowPane(8, 6, submit, fetch), new Label("Auftrags-ID"), jobId, status, comparison);
        root.setPadding(new Insets(14));
        VBox.setVgrow(comparison, Priority.ALWAYS);
        return root;
    }
}
