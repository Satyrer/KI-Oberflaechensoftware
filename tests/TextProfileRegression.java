import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import kioberflaeche.textprofile.TextProfileAnalysis;
import kioberflaeche.admin.N8nWebChatClient;
import kioberflaeche.ai.N8nChatWebhookClient;
import kioberflaeche.controller.ChatController;
import kioberflaeche.controller.StoryPaneController;
import kioberflaeche.storage.ChatStore;
import kioberflaeche.story.SchreibAiWorkflowClient;
import kioberflaeche.textprofile.TextProfileAnalysis.SectionKind;
import kioberflaeche.ui.TextProfilePane;

import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class TextProfileRegression {
    public static final class IsolatedStoryController extends StoryPaneController {
        @Override public void configure(SchreibAiWorkflowClient client) {
            // Loading the main window must not inspect the user's Story workspace.
        }
    }

    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(12, TimeUnit.SECONDS);
    }

    private static void startAndWait(TextProfilePane pane, Path file) throws Exception {
        var loaded = new CountDownLatch(1);
        fx(() -> {
            Label status = (Label) pane.lookup("#text-profile-status");
            status.textProperty().addListener((o, a, b) -> {
                if (!b.equals("Lese Text…")) loaded.countDown();
            });
            pane.loadText(file);
            return null;
        });
        check(loaded.await(12, TimeUnit.SECONDS), "background import completed");
    }

    public static void main(String[] args) throws Exception {
        Path audit = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(audit);
        Path fixture = Files.writeString(audit.resolve("synthetic-profile.txt"),
                "\uFEFFMara fand blau. Taro fand rot?\\r\\n\\r\\nTaro fand grün.\\n\\nKeks\\n\\nKakao"
                .replace("\\r","\r").replace("\\n","\n"));
        var result = TextProfileAnalysis.read(fixture);
        check(result.total() == 11 && result.distinct() == 8, "UTF-8 BOM, exact total and distinct");
        check(result.neighbors(" FAND ").before().getFirst().word().equals("taro"), "ranked preceding");
        check(result.neighbors("fand").after().size()==3, "ranked outgoing options");
        check(result.neighbors("blau").after().isEmpty(), "no crossing sentences");
        check(result.neighbors("keks").after().isEmpty(), "no crossing blank messages with no punctuation");
        check(result.neighbors("kakao").before().isEmpty(), "blank message reset");
        var marked = TextProfileAnalysis.analyze("(A (B)) „Ich geh’“ und »Du« / \"ja\" und 'unterwegs'");
        check(marked.sections().stream().filter(x -> x.kind() == SectionKind.PARENTHESES).count() == 2, "nested parentheses");
        check(marked.sections().stream().filter(x -> x.kind() == SectionKind.QUOTED).count() == 3, "quote marks and apostrophe");
        check(TextProfileAnalysis.analyze("Äpfel a\u0308pfel ÄPFEL").distinct()==1, "Unicode NFC and case");
        check(TextProfileAnalysis.analyze("—! 123").total()==0, "no punctuation/numeric tokens");
        Path bad = Files.write(audit.resolve("invalid-encoding.txt"), new byte[]{(byte)0xC3, 0x28});
        try {
            TextProfileAnalysis.read(bad); throw new AssertionError("reject malformed UTF-8");
        } catch (CharacterCodingException expected) { }
        Path large = Files.write(audit.resolve("too-large.txt"), new byte[TextProfileAnalysis.MAX_BYTES+1]);
        try {
            TextProfileAnalysis.read(large); throw new AssertionError("reject over limit");
        } catch (java.io.IOException expected) { }
        Files.delete(large);

        Path config = Files.writeString(audit.resolve("test-config.properties"),
                "n8n.schreibAi.baseUrl=http://127.0.0.1:1\n");
        System.setProperty("ki.config", config.toString());
        System.setProperty("n8n.schreibAi.baseUrl", "http://127.0.0.1:1");
        System.setProperty("ki.modelPreferences", audit.resolve("test-preferences.properties").toString());
        var started = new CountDownLatch(1);
        Platform.startup(started::countDown);
        check(started.await(12, TimeUnit.SECONDS), "JavaFX started");
        try {
            AtomicReference<Parent> root = new AtomicReference<>();
            TextProfilePane pane = fx(() -> {
                var loader = new FXMLLoader(TextProfileRegression.class.getResource("/fxml/chat_window.fxml"));
                String base = "http://127.0.0.1:1";
                loader.setControllerFactory(type -> {
                    try {
                        if (type == ChatController.class) return new ChatController(
                                new N8nChatWebhookClient(base + "/webhook/ki/chat", "", 2),
                                new ChatStore(audit.resolve("chats")), new N8nWebChatClient("", "", "", 2),
                                new SchreibAiWorkflowClient(base, 2));
                        if (type == StoryPaneController.class) return new IsolatedStoryController();
                        return type.getDeclaredConstructor().newInstance();
                    } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
                });
                Parent view = loader.load();
                new Scene(view, 1000, 700).getStylesheets().add(
                        TextProfileRegression.class.getResource("/css/chat.css").toExternalForm());
                root.set(view);
                TabPane main = (TabPane) loader.getNamespace().get("mainTabs");
                var tab = main.getTabs().stream().filter(t -> "textProfileTab".equals(t.getId())).findFirst().orElseThrow();
                main.getSelectionModel().select(tab);
                view.applyCss();
                view.layout();
                return (TextProfilePane) tab.getContent();
            });
            startAndWait(pane, fixture);
            fx(() -> {
                Label count = (Label) pane.lookup("#text-profile-counts");
                check(count.getText().contains("Wörter: 11") && count.getText().contains("Verschiedene Wörter: 8"), "UI counts");
                FlowPane cloud = (FlowPane) pane.lookup("#text-profile-cloud");
                check(cloud.getChildren().size() == 8, "cloud word count");
                var top = (Button) cloud.getChildren().getFirst();
                var last = (Button) cloud.getChildren().getLast();
                check(!top.getStyle().equals(last.getStyle()), "cloud varied typography");
                top.fire();
                root.get().applyCss(); root.get().layout();
                check("fand".equals(((Label)pane.lookup("#text-profile-pivot")).getText()), "click cloud to lock");
                Label after = (Label) pane.lookup("#word-after-word");
                check("blau".equals(after.getText()), "lock top incoming variant");
                ((Button)pane.lookup("#word-after-next")).fire();
                check("grün".equals(after.getText()), "rotate next");
                ((Button)pane.lookup("#word-after-previous")).fire();
                ((Button)pane.lookup("#word-after-previous")).fire();
                check("rot".equals(after.getText()), "rotate wraps");
                var nested = (TabPane) pane.lookup(".tab-pane");
                nested.getSelectionModel().select(1);
                root.get().applyCss(); root.get().layout();
                var table = (TableView<?>)pane.lookup("#text-profile-frequency");
                check(table.getItems().size()==8 && table.getColumns().size()==3, "three-column frequency table");
                ((TextField)pane.lookup("#text-profile-search")).setText("G R".replace(" ", ""));
                check(table.getItems().size()==1, "case-insensitive filter");
                return null;
            });
            startAndWait(pane, bad);
            fx(() -> {
                check(((Label)pane.lookup("#text-profile-status")).getText().contains("UTF-8"), "UI reports invalid encoding");
                check(((Label)pane.lookup("#text-profile-counts")).getText().contains("11"), "last good analysis retained");
                ((Button)pane.lookup("#text-profile-clear")).fire();
                check(((Label)pane.lookup("#text-profile-counts")).getText().contains("—"), "clear resets data");
                return null;
            });
        } finally { Platform.exit(); }
        System.out.println("PASS: UTF-8, counts, boundaries, delimiters, FXML, cloud, table, cyclic neighbors and clear.");
    }
}
