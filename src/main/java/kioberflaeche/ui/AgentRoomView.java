package kioberflaeche.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import kioberflaeche.system.AgentenraumClient;
import kioberflaeche.system.OperatorSettings;
import kioberflaeche.util.SimpleJson;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Systembereich „Agentenraum“: Zustand aller Agenten, Notaus mit Sperre, Einzelstopp und Start. */
public final class AgentRoomView {
    private final AgentenraumClient client;
    private final VBox root = new VBox(10);
    private final Label state = new Label("Zustand noch nicht abgefragt.");
    private final TextArea details = new TextArea();
    private final ComboBox<String> agent = new ComboBox<>();
    private final List<Button> buttons;

    public AgentRoomView(OperatorSettings settings) {
        client = new AgentenraumClient(settings.agentenraumScript());
        root.setPadding(new Insets(14));
        Label title = new Label("Agentenraum");
        title.getStyleClass().add("chat-title");
        Label help = new Label("Alle Agenten (Coding, Story, Sport) und Werkzeugläufe wie Blender arbeiten im Gast in der Gruppe "
                + "schreibai-agenten.slice mit Speicher- und CPU-Grenze, Netz nur lokal und schreibgeschütztem Wissensspeicher. "
                + "Notaus beendet sofort alles und verhindert jeden Neustart, bis „Freigeben“ gewählt wird.");
        help.setWrapText(true);
        help.getStyleClass().add("remote-admin-help");
        agent.getItems().addAll("alle", "coding", "story", "sport");
        agent.getSelectionModel().selectFirst();
        Button refresh = new Button("Zustand abfragen");
        Button notaus = new Button("NOTAUS – alle beenden und sperren");
        notaus.getStyleClass().add("danger-button");
        Button release = new Button("Sperre freigeben");
        Button start = new Button("Starten");
        Button stop = new Button("Geordnet stoppen");
        Button kill = new Button("Sofort beenden");
        buttons = List.of(refresh, notaus, release, start, stop, kill);
        refresh.setOnAction(e -> act("status", null));
        notaus.setOnAction(e -> confirm("Alle Agenten und Werkzeugläufe sofort beenden und Neustarts sperren?", () -> act("sperren", null)));
        release.setOnAction(e -> act("freigeben", null));
        start.setOnAction(e -> act("start", selected()));
        stop.setOnAction(e -> act("stop", selected()));
        kill.setOnAction(e -> confirm("Auswahl sofort (SIGKILL) beenden? Laufende Aufträge brechen ab.", () -> act("kill", selected())));
        HBox row1 = new HBox(8, refresh, notaus, release);
        HBox row2 = new HBox(8, new Label("Agent:"), agent, start, stop, kill);
        details.setEditable(false);
        details.setWrapText(true);
        VBox.setVgrow(details, Priority.ALWAYS);
        state.setWrapText(true);
        root.getChildren().addAll(title, help, row1, row2, state, details);
    }

    public Node node() { return root; }

    private String selected() {
        String a = agent.getValue();
        return a == null || a.equals("alle") ? null : a;
    }

    private void confirm(String text, Runnable action) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL);
        a.setHeaderText("Agentenraum");
        a.showAndWait().filter(b -> b == ButtonType.OK).ifPresent(b -> action.run());
    }

    private void act(String action, String which) {
        buttons.forEach(b -> b.setDisable(true));
        state.setText("Aktion „" + action + "“ läuft …");
        background(() -> {
            try {
                Map<String, Object> r = client.run(action, which);
                Map<String, Object> s = action.equals("status") ? r : client.run("status", null);
                Platform.runLater(() -> show(action, r, s));
            } catch (Exception ex) {
                Platform.runLater(() -> state.setText("Fehler: " + ex.getMessage()));
            } finally {
                Platform.runLater(() -> buttons.forEach(b -> b.setDisable(false)));
            }
        });
    }

    private void show(String action, Map<String, Object> result, Map<String, Object> status) {
        StringBuilder sb = new StringBuilder();
        boolean locked = Boolean.TRUE.equals(status.get("gesperrt"));
        sb.append(locked ? "GESPERRT (Notaus aktiv)" : "frei").append(" · Wissensspeicher ")
                .append(SimpleJson.asString(status.get("wissen"))).append('\n');
        Map<String, Object> agents = SimpleJson.asObject(status.get("agenten"));
        agents.forEach((name, v) -> {
            Map<String, Object> a = SimpleJson.asObject(v);
            sb.append("\n").append(name).append(": Gesundheit ").append(a.get("health") == null ? "–" : a.get("health"));
            SimpleJson.asObject(a.get("units")).forEach((unit, u) -> {
                Map<String, Object> m = SimpleJson.asObject(u);
                sb.append("\n   ").append(unit).append(" ").append(SimpleJson.asString(m.get("ActiveState")))
                        .append(" (").append(SimpleJson.asString(m.get("Slice"))).append(")");
            });
            if (a.containsKey("container")) sb.append("\n   Container ").append(SimpleJson.asString(a.get("container")));
        });
        List<Object> tools = SimpleJson.asArray(status.get("werkzeuglaeufe"));
        sb.append("\n\nLaufende Werkzeugeinheiten: ").append(tools.isEmpty() ? "keine" : tools);
        Map<String, Object> slice = SimpleJson.asObject(status.get("slice"));
        if (!slice.isEmpty()) {
            sb.append("\nGruppe: ").append(SimpleJson.asString(slice.get("ActiveState"))).append(", Speicher ")
                    .append(mb(slice.get("MemoryCurrent"))).append(" von ").append(mb(slice.get("MemoryMax")))
                    .append(", Prozesse ").append(SimpleJson.asString(slice.get("TasksCurrent")));
        }
        if (!action.equals("status")) sb.append("\n\nErgebnis „").append(action).append("“: ").append(result);
        details.setText(sb.toString());
        state.setText(locked ? "Notaus aktiv – Agenten bleiben gestoppt." : "Zustand aktualisiert.");
    }

    private static String mb(Object v) {
        try { return (Long.parseLong(SimpleJson.asString(v)) / (1024 * 1024)) + " MiB"; } catch (NumberFormatException e) { return "–"; }
    }

    static void background(Runnable r) {
        Thread t = new Thread(r, "agentenraum");
        t.setDaemon(true);
        t.start();
    }

    static void later(Consumer<String> sink, String text) { Platform.runLater(() -> sink.accept(text)); }
}
