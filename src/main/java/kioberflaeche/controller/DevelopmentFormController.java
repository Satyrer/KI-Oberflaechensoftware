package kioberflaeche.controller;

import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import kioberflaeche.agent.AgentClient.Improvement;
import kioberflaeche.agent.AgentClient.Proposal;
import kioberflaeche.agent.AgentJson;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;

public final class DevelopmentFormController {
    private enum Mode {
        LEGACY("", "Standardauftrag"), A("extend", "A · Bestehendes Projekt erweitern"),
        B("module", "B · Neues Modul"), C("application", "C · Neue Anwendung");
        final String id;
        final String label;
        Mode(String id, String label) { this.id = id; this.label = label; }
        @Override public String toString() { return label; }
    }

    @FXML private TitledPane developmentForm;
    @FXML private ComboBox<Mode> mode;
    @FXML private ComboBox<String> applicationProfile;
    @FXML private VBox contractFields, externalFields, profileFields;
    @FXML private TextField projectName, priorId;
    @FXML private TextArea requirements, decisions, questions, examples;
    @FXML private ComboBox<Improvement> findings;
    @FXML private Label previewResult;
    @FXML private Button previewButton, findingsButton;
    @FXML private Button proposeButton, useProposalButton;
    @FXML private TextArea proposalText;
    private Runnable changed = () -> {};

    @FXML private void initialize() {
        applicationProfile.getItems().setAll("JSON-Kommandozeilenanwendung", "Lokale Webanwendung mit SQLite");
        applicationProfile.getSelectionModel().selectFirst();
        applicationProfile.valueProperty().addListener((obs, old, value) -> previewResult.setText(""));
        mode.valueProperty().addListener((obs, old, value) -> {
            boolean enabled = value != null && value != Mode.LEGACY;
            contractFields.setVisible(enabled); contractFields.setManaged(enabled);
            externalFields.setVisible(external()); externalFields.setManaged(external());
            profileFields.setVisible(value == Mode.C); profileFields.setManaged(value == Mode.C);
            previewResult.setText(""); changed.run();
        });
        for (TextArea field : List.of(requirements, decisions, questions, examples)) {
            field.textProperty().addListener((obs, old, value) -> previewResult.setText(""));
        }
        for (TextField field : List.of(projectName, priorId)) {
            field.textProperty().addListener((obs, old, value) -> previewResult.setText(""));
        }
        findings.valueProperty().addListener((obs, old, value) -> {
            if (value != null) priorId.setText(value.latestJobId());
        });
        configureModes(List.of());
    }

    public void configureActions(Runnable update, Runnable preview, Runnable improvements) {
        changed = update;
        previewButton.setOnAction(event -> preview.run());
        findingsButton.setOnAction(event -> improvements.run());
    }

    public void configureModes(List<String> allowed) {
        resetProposal();
        mode.getItems().setAll(Arrays.stream(Mode.values())
                .filter(option -> option == Mode.LEGACY || allowed.contains(option.id)).toList());
        mode.setValue(Mode.LEGACY);
        findings.getItems().clear(); priorId.clear(); previewResult.setText("");
        developmentForm.setVisible(!allowed.isEmpty()); developmentForm.setManaged(!allowed.isEmpty());
    }

    public void configurePlanning(Runnable propose, Runnable use) {
        proposeButton.setOnAction(event -> propose.run());
        useProposalButton.setOnAction(event -> use.run());
    }
    public String proposedMode() { return mode.getValue() == Mode.LEGACY ? "auto" : mode.getValue().id; }
    public void resetProposal() {
        useProposalButton.setDisable(true);
        proposalText.clear(); proposalText.setVisible(false); proposalText.setManaged(false);
    }
    public void showProposal(String summary, boolean available) {
        proposalText.setText(summary); proposalText.setVisible(true); proposalText.setManaged(true);
        useProposalButton.setDisable(!available);
    }
    public void useProposal(Proposal proposal) throws IOException {
        Map<String,Object> data = proposal.development();
        Mode supported = mode.getItems().stream().filter(value -> value.id.equals(data.get("mode")))
                .findFirst().orElseThrow(() -> new IOException("Der Entwicklungsmodus ist für dieses Projekt nicht freigegeben."));
        mode.setValue(supported);
        requirements.setText(proposalLines(data, "requirements")); decisions.setText(proposalLines(data, "decisions"));
        questions.setText(proposalLines(data, "openQuestions"));
        projectName.setText(Objects.toString(data.get("name"), ""));
        examples.setText(AgentJson.encode(data.getOrDefault("cases", List.of())));
        applicationProfile.getSelectionModel().select("local-web".equals(data.get("applicationProfile")) ? 1 : 0);
        draft();
        showPreview("Entwurf übernommen. Anforderungen und Abnahmefälle vor der Einreichung prüfen.");
    }
    private static String proposalLines(Map<String,Object> data, String name) throws IOException {
        if (!(data.get(name) instanceof List<?> rows) || rows.stream().anyMatch(value -> !(value instanceof String))) {
            throw new IOException("Der Modellentwurf enthält ungültige Textfelder.");
        }
        return rows.stream().map(String.class::cast).collect(java.util.stream.Collectors.joining("\n"));
    }

    public boolean external() { return mode.getValue() == Mode.B || mode.getValue() == Mode.C; }
    public void showPreview(String text) { previewResult.setText(text); }
    public void showFindings(List<Improvement> list) {
        findings.getItems().setAll(list);
        previewResult.setText(list.isEmpty() ? "Keine Verbesserungsvorschläge vorhanden." : list.size() + " Verbesserungsvorschläge verfügbar.");
    }

    public Map<String,Object> draft() throws IOException {
        Mode selected = mode.getValue();
        if (selected == null || selected == Mode.LEGACY) return Map.of();
        List<String> criteria = entries(requirements);
        if (criteria.isEmpty()) throw new IOException("Mindestens eine Anforderung angeben.");
        Map<String,Object> data = new LinkedHashMap<>();
        data.put("mode", selected.id);
        data.put("requirements", criteria);
        data.put("decisions", entries(decisions));
        data.put("openQuestions", entries(questions));
        String previous = priorId.getText().strip();
        if (!previous.isEmpty()) {
            if (!previous.matches("[0-9a-f]{32}")) throw new IOException("Ungültige Kennung des früheren Auftrags.");
            data.put("improvementOf", previous);
        }
        if (external()) {
            String name = projectName.getText().strip();
            if (!name.matches("[a-z][a-z0-9-]{0,39}")) throw new IOException("Projektkennung mit Kleinbuchstaben beginnen und höchstens 40 Zeichen verwenden.");
            data.put("name", name);
            data.put("cases", cases(examples.getText(), criteria.size()));
            if (selected == Mode.C) data.put("applicationProfile", applicationProfile.getSelectionModel().getSelectedIndex() == 1 ? "local-web" : "json-cli");
        }
        return Map.copyOf(data);
    }

    private static List<String> entries(TextArea field) throws IOException {
        List<String> list = field.getText().lines().map(String::strip).filter(value -> !value.isEmpty()).toList();
        if (list.size() > 8 || list.stream().anyMatch(value -> value.length() > 250) || new HashSet<>(list).size() != list.size()) {
            throw new IOException("Höchstens acht unterschiedliche Einträge mit je 250 Zeichen pro Feld verwenden.");
        }
        return list;
    }

    private static List<?> cases(String text, int requirements) throws IOException {
        Object decoded;
        try { decoded = AgentJson.parse(text); }
        catch (IllegalArgumentException ex) { throw new IOException("Abnahmefälle als gültige JSON-Liste eingeben."); }
        if (!(decoded instanceof List<?> list) || list.isEmpty() || list.size() > 24) {
            throw new IOException("Ein bis 24 Abnahmefälle angeben.");
        }
        Set<Integer> covered = new HashSet<>();
        for (Object item : list) {
            if (!(item instanceof Map<?,?> row) || !row.keySet().equals(Set.of("requirement","input","expected"))
                    || !(row.get("requirement") instanceof BigDecimal number) || number.scale() != 0
                    || number.compareTo(BigDecimal.ONE) < 0 || number.compareTo(BigDecimal.valueOf(requirements)) > 0) {
                throw new IOException("Jeder Fall braucht eine gültige Anforderungsnummer, input und expected.");
            }
            covered.add(number.intValueExact());
        }
        if (covered.size() != requirements) throw new IOException("Für jede Anforderung mindestens einen Abnahmefall eintragen.");
        return list;
    }
}
