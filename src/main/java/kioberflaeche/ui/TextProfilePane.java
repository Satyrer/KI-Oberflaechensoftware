package kioberflaeche.ui;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import kioberflaeche.textprofile.TextProfileAnalysis;
import kioberflaeche.textprofile.TextProfileAnalysis.WordCount;

import java.nio.charset.CharacterCodingException;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

public final class TextProfilePane extends VBox {
    private static final NumberFormat NUMBER = NumberFormat.getIntegerInstance(Locale.GERMAN);
    private final Button open = new Button("TXT-Datei öffnen…");
    private final Button clear = new Button("Analyse leeren");
    private final Label status = new Label("Wähle eine UTF-8-Textdatei (maximal 2 MiB).");
    private final Label counts = new Label();
    private final Label sections = new Label();
    private final FlowPane cloud = new FlowPane(5, 5);
    private final TableView<WordCount> table = new TableView<>();
    private final javafx.collections.ObservableList<WordCount> rows = FXCollections.observableArrayList();
    private final FilteredList<WordCount> filtered = new FilteredList<>(rows);
    private final TextField search = new TextField();
    private final TextField pivot = new TextField();
    private final Label pivotWord = new Label("—");
    private final Label pivotInfo = new Label();
    private final Wheel before = new Wheel("Davor", "word-before");
    private final Wheel after = new Wheel("Danach", "word-after");
    private final Tab neighborTab = new Tab("Wortnachbarn");
    private final TabPane tabs = new TabPane();
    private TextProfileAnalysis profile;
    private Task<TextProfileAnalysis> importTask;

    public TextProfilePane() {
        setId("text-profile-pane");
        setPadding(new Insets(14));
        setSpacing(10);
        open.setId("text-profile-open");
        open.setOnAction(event -> chooseText());
        clear.setId("text-profile-clear");
        clear.setDisable(true);
        clear.setOnAction(event -> clearAnalysis());
        status.setId("text-profile-status");
        status.setWrapText(true);
        counts.setId("text-profile-counts");
        counts.setWrapText(true);
        counts.setStyle("-fx-font-weight: bold; -fx-font-size: 15px;");
        sections.setWrapText(true);
        sections.setId("text-profile-sections");
        cloud.setId("text-profile-cloud");
        cloud.setPadding(new Insets(10));
        ScrollPane cloudScroll = new ScrollPane(cloud);
        cloudScroll.setFitToWidth(true);
        VBox.setVgrow(cloudScroll, Priority.ALWAYS);
        Label cloudHelp = help("Häufigere Wörter erscheinen größer und kräftiger (bis zu 48 Wörter). Zum Erkunden anklicken.");
        VBox cloudPage = new VBox(8, cloudHelp, cloudScroll);
        cloudPage.setPadding(new Insets(10));
        setupTable();
        VBox tablePage = new VBox(8, search, table);
        tablePage.setPadding(new Insets(10));
        VBox.setVgrow(table, Priority.ALWAYS);
        setupNeighbors();
        tabs.getTabs().setAll(new Tab("Wortwolke", cloudPage), new Tab("Häufigkeitstabelle", tablePage), neighborTab);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        getChildren().addAll(new HBox(8, open, clear), status, counts, sections, tabs,
                help("Rein lokal: Kein Modellaufruf, kein Upload, keine Speicherung durch diese Ansicht."));
        render(null);
    }

    private static Label help(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        return label;
    }

    private void chooseText() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Text für die Profilanalyse auswählen");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Textdateien (*.txt)", "*.txt"));
        var result = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (result != null) loadText(result.toPath());
    }

    /** Entry point shared by the desktop file chooser and integration test. */
    public void loadText(Path path) {
        if (importTask != null) importTask.cancel();
        Task<TextProfileAnalysis> task = new Task<>() {
            @Override protected TextProfileAnalysis call() throws Exception {
                return TextProfileAnalysis.read(path);
            }
        };
        importTask = task;
        open.setDisable(true);
        clear.setDisable(false);
        status.setText("Lese Text…");
        task.setOnSucceeded(event -> {
            if (importTask != task) return;
            importTask = null;
            open.setDisable(false);
            render(task.getValue());
            status.setText(path.getFileName() + (profile.total() == 0 ? ": Keine Wörter gefunden." : ": Analyse fertig."));
        });
        task.setOnFailed(event -> {
            if (importTask != task) return;
            importTask = null;
            open.setDisable(false);
            clear.setDisable(profile == null);
            Throwable error = task.getException();
            String hint = error instanceof CharacterCodingException ? "Keine gültige UTF-8-Datei."
                    : "Datei nicht lesbar oder größer als 2 MiB.";
            status.setText(hint + (profile == null ? "" : " Die vorherige Analyse bleibt sichtbar."));
        });
        Thread.startVirtualThread(task);
    }

    private void clearAnalysis() {
        if (importTask != null) importTask.cancel();
        importTask = null;
        open.setDisable(false);
        clear.setDisable(true);
        status.setText("Analyse geleert. Wähle eine UTF-8-Textdatei.");
        render(null);
    }

    private void render(TextProfileAnalysis result) {
        profile = result;
        List<WordCount> words = result == null ? List.of() : result.frequencies();
        counts.setText(result == null ? "Wörter: —    Verschiedene Wörter: —" :
                "Wörter: " + NUMBER.format(result.total()) + "    Verschiedene Wörter: " + NUMBER.format(result.distinct()));
        if (result == null) sections.setText("");
        else {
            long parentheses = result.sections().stream()
                    .filter(s -> s.kind() == TextProfileAnalysis.SectionKind.PARENTHESES).count();
            sections.setText("Markierte Abschnitte: " + parentheses + " in Klammern, "
                    + (result.sections().size() - parentheses) + " in Anführungszeichen");
        }
        search.clear();
        rows.setAll(words);
        table.getSelectionModel().clearSelection();
        renderCloud(words);
        setPivot(words.isEmpty() ? "" : words.getFirst().word());
    }

    private void renderCloud(List<WordCount> words) {
        cloud.getChildren().clear();
        if (words.isEmpty()) return;
        int maximum = words.getFirst().count();
        for (WordCount word : words.stream().limit(48).toList()) {
            double ratio = Math.log1p(word.count()) / Math.log1p(maximum);
            int size = 12 + (int) Math.round(30 * ratio);
            int weight = ratio >= .72 ? 900 : ratio >= .48 ? 700 : ratio >= .30 ? 600 : 400;
            var item = new Button(word.word());
            item.setMaxWidth(360);
            item.setStyle("-fx-background-color: transparent; -fx-font-size: " + size
                    + "px; -fx-font-weight: " + weight + ";");
            item.setTooltip(new Tooltip(word.word() + ": " + NUMBER.format(word.count())));
            item.setOnAction(event -> selectForNeighbors(word.word()));
            cloud.getChildren().add(item);
        }
    }

    private void setupTable() {
        table.setId("text-profile-frequency");
        table.setPlaceholder(new Label("Keine passenden Wörter."));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<WordCount, String> word = new TableColumn<>("Wort");
        word.setCellValueFactory(e -> new ReadOnlyStringWrapper(e.getValue().word()));
        TableColumn<WordCount, Integer> count = new TableColumn<>("Anzahl");
        count.setCellValueFactory(e -> new ReadOnlyObjectWrapper<>(e.getValue().count()));
        TableColumn<WordCount, Double> share = new TableColumn<>("Anteil");
        share.setCellValueFactory(e -> new ReadOnlyObjectWrapper<>(profile == null || profile.total() == 0
                ? 0d : e.getValue().count() * 100d / profile.total()));
        share.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(Double value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty || value == null ? null : String.format(Locale.GERMAN, "%.2f %%", value));
            }
        });
        table.getColumns().add(word);
        table.getColumns().add(count);
        table.getColumns().add(share);
        var sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        count.setSortType(TableColumn.SortType.DESCENDING);
        table.getSortOrder().add(count);
        search.setPromptText("Wörter filtern; Doppelklick oder Eingabetaste öffnet Wortnachbarn");
        search.setId("text-profile-search");
        search.textProperty().addListener((v, oldValue, value) -> {
            String query = TextProfileAnalysis.normalize(value);
            filtered.setPredicate(row -> row.word().contains(query));
        });
        table.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) openSelectedWord();
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) { openSelectedWord(); event.consume(); }
        });
    }

    private void openSelectedWord() {
        var selected = table.getSelectionModel().getSelectedItem();
        if (selected != null) selectForNeighbors(selected.word());
    }

    private void setupNeighbors() {
        pivot.setPromptText("Wort eingeben");
        pivot.setId("text-profile-pivot-entry");
        pivot.setOnAction(event -> setPivot(pivot.getText()));
        var show = new Button("Wort anzeigen");
        show.setId("text-profile-pivot-show");
        show.setOnAction(event -> setPivot(pivot.getText()));
        HBox.setHgrow(pivot, Priority.ALWAYS);
        pivotWord.setId("text-profile-pivot");
        pivotWord.setWrapText(true);
        pivotWord.setStyle("-fx-font-weight: bold; -fx-font-size: 20px;");
        pivotInfo.setWrapText(true);
        var center = new VBox(8, new Label("Bezugswort"), pivotWord, pivotInfo);
        center.setAlignment(Pos.CENTER);
        center.setMinWidth(84);
        center.setPrefWidth(150);
        HBox.setHgrow(center, Priority.ALWAYS);
        var wheels = new HBox(8, before, center, after);
        wheels.setAlignment(Pos.CENTER);
        HBox.setHgrow(before, Priority.ALWAYS);
        HBox.setHgrow(after, Priority.ALWAYS);
        var page = new VBox(14, new HBox(8, pivot, show), wheels,
                help("Drehe die Seitenräder mit Pfeiltasten oder Mausrad. Treffer gelten je Seite, nicht für die Wortkette als Ganzes. Satz- und Leerzeilengrenzen werden nicht überbrückt."));
        page.setPadding(new Insets(10));
        var scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        neighborTab.setContent(scroll);
        neighborTab.setId("text-profile-neighbors-tab");
    }

    private void selectForNeighbors(String word) {
        setPivot(word);
        tabs.getSelectionModel().select(neighborTab);
    }

    private void setPivot(String value) {
        String word = TextProfileAnalysis.normalize(value);
        pivot.setText(word);
        pivotWord.setText(word.isEmpty() ? "—" : word);
        if (profile == null || word.isEmpty()) {
            pivotInfo.setText("Noch kein Wort gewählt.");
            before.show(List.of());
            after.show(List.of());
            return;
        }
        int count = profile.frequencies().stream().filter(w -> w.word().equals(word))
                .mapToInt(WordCount::count).findFirst().orElse(0);
        pivotInfo.setText(count == 0 ? "Nicht im Text." : NUMBER.format(count) + " Vorkommen");
        var neighbors = profile.neighbors(word);
        before.show(neighbors.before());
        after.show(neighbors.after());
    }

    private static final class Wheel extends VBox {
        private final Label word = new Label("—");
        private final Label index = new Label("Keine Nachbarn");
        private final Button previous = new Button("◀");
        private final Button next = new Button("▶");
        private List<WordCount> options = List.of();
        private int selected;

        Wheel(String heading, String id) {
            setAlignment(Pos.CENTER);
            setSpacing(6);
            setMinWidth(118);
            setPrefWidth(190);
            word.setId(id + "-word");
            word.setWrapText(true);
            word.setStyle("-fx-font-weight: bold;");
            index.setId(id + "-index");
            previous.setId(id + "-previous");
            next.setId(id + "-next");
            previous.setAccessibleText(heading + ": vorherige Wortvariante");
            next.setAccessibleText(heading + ": nächste Wortvariante");
            previous.setOnAction(event -> rotate(-1));
            next.setOnAction(event -> rotate(1));
            var buttons = new HBox(6, previous, next);
            buttons.setAlignment(Pos.CENTER);
            getChildren().addAll(new Label(heading), word, index, buttons);
            setFocusTraversable(true);
            setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.LEFT || event.getCode() == KeyCode.RIGHT) {
                    rotate(event.getCode() == KeyCode.RIGHT ? 1 : -1);
                    event.consume();
                }
            });
            setOnScroll(event -> {
                if (event.getDeltaY() != 0 && options.size() > 1) {
                    rotate(event.getDeltaY() < 0 ? 1 : -1);
                    event.consume();
                }
            });
            render();
        }

        void show(List<WordCount> values) {
            options = values;
            selected = 0;
            render();
        }

        private void rotate(int direction) {
            if (options.size() <= 1) return;
            selected = Math.floorMod(selected + direction, options.size());
            render();
        }

        private void render() {
            previous.setDisable(options.size() <= 1);
            next.setDisable(options.size() <= 1);
            word.setText(options.isEmpty() ? "—" : options.get(selected).word());
            index.setText(options.isEmpty() ? "Keine Nachbarn" : (selected + 1) + "/" + options.size()
                    + " · " + NUMBER.format(options.get(selected).count()) + " Treffer");
        }
    }
}
