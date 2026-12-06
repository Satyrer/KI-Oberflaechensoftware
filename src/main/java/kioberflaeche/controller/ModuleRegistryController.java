package kioberflaeche.controller;

import javafx.fxml.FXML;
import javafx.animation.PauseTransition;
import javafx.scene.control.*;
import kioberflaeche.admin.ModuleRegistry;
import kioberflaeche.admin.ModuleRegistry.Entry;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class ModuleRegistryController {
    @FXML private ListView<Entry> moduleList;
    @FXML private TextField moduleFilter;
    @FXML private Label registerStatus;
    @FXML private Label moduleTitle, runtimeStatus;
    @FXML private TextArea moduleDetails;
    @FXML private TextArea documentation;
    @FXML private Button queueButton;

    private final ModuleRegistry registry = new ModuleRegistry(Path.of(
            System.getProperty("ki.moduleRegistryBackend", "../eigene-ai-rag")));
    private List<Entry> entries = List.of();
    private final PauseTransition expiry = new PauseTransition();

    @FXML private void initialize() {
        moduleList.setPlaceholder(new Label("Keine passenden Module"));
        moduleList.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(Entry entry, boolean empty) {
                super.updateItem(entry, empty);
                setText(empty || entry == null ? null : entry.name());
            }
        });
        moduleList.getSelectionModel().selectedItemProperty().addListener((obs, old, entry) -> show(entry));
        moduleFilter.textProperty().addListener((obs, old, query) -> filter());
        reload();
    }

    public void setOpenQueue(Runnable openQueue) {
        queueButton.setOnAction(event -> openQueue.run());
    }

    @FXML private void reload() {
        try {
            entries = registry.load();
            registerStatus.setText(entries.size() + " registrierte Module");
        } catch (IOException | IllegalArgumentException ex) {
            entries = List.of();
            registerStatus.setText("Register kann nicht geladen werden: " + ex.getMessage());
        }
        filter();
    }

    private void filter() {
        Entry previous = moduleList.getSelectionModel().getSelectedItem();
        String query = moduleFilter.getText().strip().toLowerCase(Locale.ROOT);
        List<Entry> visible = entries.stream().filter(entry ->
                (entry.name() + " " + entry.id()).toLowerCase(Locale.ROOT).contains(query)).toList();
        moduleList.getItems().setAll(visible);
        Entry next = visible.stream().filter(entry -> previous != null && entry.id().equals(previous.id()))
                .findFirst().orElse(visible.isEmpty() ? null : visible.get(0));
        if (moduleList.getSelectionModel().getSelectedItem() == next) show(next);
        else moduleList.getSelectionModel().select(next);
    }

    private void show(Entry entry) {
        expiry.stop();
        runtimeStatus.setText("");
        if (entry == null) {
            moduleTitle.setText("Kein Modul ausgewählt");
            moduleDetails.clear();
            documentation.clear();
            return;
        }
        moduleTitle.setText(entry.name());
        showObservation(entry);
        String state = switch (entry.state()) {
            case "external" -> "Extern";
            case "ready" -> "Integrationsbereit";
            case "integrated" -> "Integriert";
            default -> entry.state();
        };
        String dependencies = entry.dependencies().stream()
                .map(dep -> dep.id() + " (API " + dep.apiVersion() + ")" + (dep.optional() ? " · optional" : "")).collect(Collectors.joining("\n"));
        moduleDetails.setText(entry.description() + "\n\nKennung: " + entry.id() + "\nModulversion: "
                + entry.version() + "\nAPI-Version: " + entry.apiVersion() + "\nIntegrationsstand: " + state
                + "\nQuelle: " + entry.source() + "\nDokumentation: " + entry.documentation()
                + "\n\nAbhängigkeiten\n" + (dependencies.isEmpty() ? "Keine eingetragen" : dependencies)
                + "\n\nSchnittstellen\n" + String.join("\n", entry.interfaces())
                + "\n\nFähigkeiten\n" + String.join("\n", entry.capabilities())
                + "\n\nBerechtigungen\n" + (entry.permissions().isEmpty() ? "Keine eingetragen" : String.join("\n", entry.permissions())));
        try {
            documentation.setText(registry.documentation(entry));
        } catch (IOException | IllegalArgumentException ex) {
            documentation.setText("Dokumentation kann nicht geladen werden: " + ex.getMessage());
        }
    }

    private void showObservation(Entry entry) {
        var reading = entry.observation();
        if (reading == null) {
            runtimeStatus.setText("Betriebszustand unbekannt");
            return;
        }
        Instant now = Instant.now();
        if (!reading.currentAt(now)) {
            runtimeStatus.setText("Betriebszustand unbekannt · Messzeit " + reading.observedAt());
            return;
        }
        runtimeStatus.setText("Betriebszustand " + reading.state() + " · " + reading.observedAt()
                + (reading.detail().isBlank() ? "" : "\n" + reading.detail()));
        long millis = Duration.between(now, reading.observedAt().plus(ModuleRegistry.Observation.LIFETIME)).toMillis();
        expiry.setDuration(javafx.util.Duration.millis(Math.max(1, millis + 1)));
        expiry.setOnFinished(event -> showObservation(entry));
        expiry.playFromStart();
    }
}
