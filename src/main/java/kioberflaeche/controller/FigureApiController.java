package kioberflaeche.controller;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import kioberflaeche.media.FigureApiClient;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public final class FigureApiController {
    @FXML private TextField endpoint, jobId, query;
    @FXML private PasswordField collectionToken;
    @FXML private TextArea details;
    @FXML private ComboBox<FigureApiClient.Hit> hits;
    @FXML private Button connectButton, disconnectButton, uploadButton, retryButton, statusButton, searchButton;
    private FigureApiClient client;
    private boolean busy;
    private Path source;
    private String uploadKey;

    @FXML private void initialize() {
        hits.valueProperty().addListener((obs, old, hit) -> { if (hit != null) jobId.setText(hit.jobId()); });
        controls();
    }
    @FXML private void connect() {
        try {
            client = new FigureApiClient(endpoint.getText(), collectionToken.getText());
            collectionToken.clear(); details.setText("Dienstadresse und Sammlungstoken für diese Sitzung gesetzt."); controls();
        } catch (IOException e) { details.setText(e.getMessage()); }
    }
    @FXML private void disconnect() {
        client = null; source = null; uploadKey = null; busy = false;
        collectionToken.clear(); hits.getItems().clear(); jobId.clear(); query.clear(); details.clear(); controls();
    }
    @FXML private void chooseUpload() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Bild an die ausgewählte Sammlung übergeben");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG, JPEG, WebP","*.png","*.jpg","*.jpeg","*.webp"));
        File selected = chooser.showOpenDialog(endpoint.getScene().getWindow());
        if (selected != null) submitFile(selected.toPath());
    }
    void submitFile(Path path) {
        source = path; uploadKey = UUID.randomUUID().toString(); upload();
    }
    @FXML private void upload() {
        FigureApiClient connection = client; Path file = source; String key = uploadKey;
        run(() -> connection.upload(file,key), report -> {
            jobId.setText(report.jobId()); details.setText(report.toString()); source = null; uploadKey = null;
        });
    }
    @FXML private void status() {
        var connection = client; String id = jobId.getText().strip();
        run(() -> connection.status(id), rows -> details.setText(rows.stream().map(Object::toString).collect(Collectors.joining("\n\n"))));
    }
    @FXML private void search() {
        var connection = client; String term = query.getText().strip();
        hits.getItems().clear();
        run(() -> connection.search(term), rows -> {
            hits.getItems().setAll(rows); hits.getSelectionModel().selectFirst();
            details.setText(rows.size() + " freigegebene Befunde gefunden.");
        });
    }
    private <T> void run(Callable<T> action, Consumer<T> accept) {
        if (client == null || busy) return;
        var bound = client; busy = true; controls(); details.setText("Anfrage läuft …");
        Thread.startVirtualThread(() -> {
            try {
                T result = action.call();
                Platform.runLater(() -> { if (client == bound) { busy = false; accept.accept(result); controls(); } });
            } catch (Exception ex) {
                Platform.runLater(() -> { if (client == bound) { busy = false; details.setText(ex instanceof IOException
                        ? ex.getMessage() : "Anfrage fehlgeschlagen."); controls(); } });
            }
        });
    }
    private void controls() {
        boolean disabled = client == null || busy;
        endpoint.setDisable(client != null); collectionToken.setDisable(client != null); connectButton.setDisable(client != null);
        disconnectButton.setDisable(client == null); uploadButton.setDisable(disabled); retryButton.setDisable(disabled || source == null);
        statusButton.setDisable(disabled); searchButton.setDisable(disabled); jobId.setDisable(disabled); query.setDisable(disabled); hits.setDisable(disabled);
    }
}
