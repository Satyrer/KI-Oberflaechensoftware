package kioberflaeche.controller;

import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import kioberflaeche.media.ImageCatalogPlanner;
import kioberflaeche.media.ImageCatalogPlanner.Geometry;
import kioberflaeche.media.ImageCatalogPlanner.Model;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

public final class ImageCatalogController {
    @FXML private VBox form, joyOptions;
    @FXML private ComboBox<Model> imageModel;
    @FXML private Label joyNotice, geometrySummary, prepareStatus;
    @FXML private TextField seriesId, resultPath;
    @FXML private CheckBox adultReview;
    @FXML private Button prepareButton;
    private Geometry geometry;
    private final Path preparationRoot;

    public ImageCatalogController() { this(ImageCatalogPlanner.SHARED_RUNS); }
    ImageCatalogController(Path preparationRoot) { this.preparationRoot=preparationRoot; }

    @FXML private void initialize() {
        imageModel.getItems().setAll(Model.values());
        imageModel.setValue(Model.QWEN);
        joyNotice.setText(ImageCatalogPlanner.JOY_NOTICE);
        seriesId.setText(newSeriesId());
        imageModel.valueProperty().addListener((o,a,b)->selectionChanged());
        seriesId.textProperty().addListener((o,a,b)->selectionChanged());
        adultReview.selectedProperty().addListener((o,previous,confirmed)->{
            if (!confirmed) return;
            try {
                if (geometry!=null && geometry.equals(ImageCatalogPlanner.inspect(geometry.file()))) return;
            } catch (IOException ignored) { /* The selection must be loaded again. */ }
            geometry=null;
            selectionChanged();
            geometrySummary.setText("Die Bildauswahl hat sich geändert. Bitte neu wählen und prüfen.");
        });
        selectionChanged();
    }
    private static String newSeriesId() { return "bild-"+UUID.randomUUID().toString().substring(0,12); }

    private void selectionChanged() {
        adultReview.setSelected(false);
        boolean joy=imageModel.getValue()==Model.JOY;
        joyOptions.setManaged(joy);joyOptions.setVisible(joy);
        adultReview.setDisable(geometry==null || !ImageCatalogPlanner.validId(seriesId.getText()));
        prepareButton.setDisable(geometry==null || !ImageCatalogPlanner.validId(seriesId.getText()));
    }

    @FXML private void chooseGeometry() {
        var chooser=new FileChooser();
        chooser.setTitle("Geometriedatei der Bildauswahl");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Bildauswahl (*.json)","*.json"));
        File file=chooser.showOpenDialog(form.getScene().getWindow());
        if (file!=null) selectGeometry(file.toPath());
    }
    void selectGeometry(Path path) {
        geometry=null;selectionChanged();
        try {
            geometry=ImageCatalogPlanner.inspect(path);
            geometrySummary.setText(geometry.file().getFileName()+" · Bilder: "+geometry.images()+" · Figuren: "+geometry.figures());
            prepareStatus.setText("");
        } catch (IOException | RuntimeException e) {
            geometrySummary.setText("Keine gültige Bildauswahl geladen.");
            prepareStatus.setText(e instanceof IOException ? e.getMessage() : "Die Geometriedatei konnte nicht gelesen werden.");
        }
        selectionChanged();
    }

    @FXML private void prepare() {
        if (geometry==null || form.isDisabled()) return;
        Geometry selected=geometry;Model model=imageModel.getValue();String id=seriesId.getText();
        boolean adultScope=model==Model.JOY && adultReview.isSelected();
        form.setDisable(true);resultPath.clear();prepareStatus.setText("Plan, Bildausschnitte und Prüfsummen werden vorbereitet …");
        var task=new Task<Path>() {
            @Override protected Path call() throws Exception {
                return ImageCatalogPlanner.prepare(selected,model,id,adultScope,preparationRoot);
            }
        };
        task.setOnSucceeded(e->{
            form.setDisable(false);
            resultPath.setText(task.getValue().toString());
            prepareStatus.setText("Der Auftrag ist für die VM vorbereitet. Im Laufordner liegt catalog-results.html. Die Ausführung erfolgt über den Katalog-Worker.");
            seriesId.setText(newSeriesId());
        });
        task.setOnFailed(e->{
            form.setDisable(false);
            geometry=null;geometrySummary.setText("Bildauswahl für einen neuen Versuch erneut laden.");selectionChanged();
            Throwable cause=task.getException();
            prepareStatus.setText(cause instanceof IOException ? cause.getMessage() : "Der Katalogauftrag konnte nicht vorbereitet werden.");
        });
        Thread thread=new Thread(task,"bildkatalog-vorbereiten");
        thread.setDaemon(false);thread.start();
    }
}
