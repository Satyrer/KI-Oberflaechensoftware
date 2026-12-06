package kioberflaeche.controller;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.*;
import kioberflaeche.agent.AgentJson;
import kioberflaeche.media.FigureApiClient;
import java.io.*;
import java.nio.file.*;
import java.util.Map;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

public class FigureApiIntegration {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static void fx(Callable<Void> action) throws Exception {
        var task = new FutureTask<>(action); Platform.runLater(task); task.get(15,TimeUnit.SECONDS);
    }
    private static void waitFor(BooleanSupplier done) throws Exception {
        for (int n = 0; n < 100; n++) {
            var task = new FutureTask<>(done::getAsBoolean); Platform.runLater(task);
            if (task.get(10,TimeUnit.SECONDS)) return;
            Thread.sleep(50);
        }
        throw new AssertionError("Zeitlimit beim Warten auf Bilddienst");
    }
    public static void main(String[] args) throws Exception {
        Path project = Path.of(args[1]).toAbsolutePath();
        var process = new ProcessBuilder(args[0], "-IB", project.resolve("tests/figure_api_fixture.py").toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            String ready = process.inputReader().readLine();
            if (ready == null) throw new IOException("Lokaler Python-Testdienst fehlt.");
            var config = (Map<?,?>)AgentJson.parse(ready);
            String endpoint = config.get("endpoint").toString(), token = "x".repeat(40);
            var client = new FigureApiClient(endpoint, token);
            Path source = Path.of(config.get("source").toString());
            var first = client.upload(source,"test-retry"); var next = client.upload(source,"test-retry");
            check(first.equals(next) && client.status(first.jobId()).getFirst().equals(first),"Wiederholung und Auftragsbindung");
            try { client.status(config.get("foreign").toString()); throw new AssertionError("Fremde Sammlung sichtbar"); }
            catch(IOException expected) { check(expected.getMessage().contains("404"),"Sammlungsgrenze"); }
            try { new FigureApiClient(endpoint,"y".repeat(40)).search("black"); throw new AssertionError("Token ignoriert"); }
            catch(IOException expected) { check(expected.getMessage().contains("401"),"Authentifizierung"); }
            try { new FigureApiClient("http://192.0.2.1:8094",token); throw new AssertionError("Klartext erlaubt"); }
            catch(IOException expected) { check(true,"Klartext nur lokal"); }
            CountDownLatch started = new CountDownLatch(1); Platform.startup(started::countDown); started.await();
            var loader = new FXMLLoader(FigureApiIntegration.class.getResource("/fxml/figure_api.fxml"));
            fx(() -> {
                new Scene(loader.load()); var ns=loader.getNamespace();
                ((TextField)ns.get("endpoint")).setText(endpoint); ((PasswordField)ns.get("collectionToken")).setText(token);
                ((Button)ns.get("connectButton")).fire();
                check(((PasswordField)ns.get("collectionToken")).getText().isEmpty(),"Tokenfeld nach Einrichtung leeren");
                ((FigureApiController)loader.getController()).submitFile(source); return null;
            });
            var ns=loader.getNamespace();
            waitFor(() -> !((TextField)ns.get("jobId")).getText().isEmpty());
            fx(() -> { ((Button)ns.get("statusButton")).fire(); return null; });
            waitFor(() -> ((TextArea)ns.get("details")).getText().contains(first.sha256()));
            fx(() -> { ((TextField)ns.get("query")).setText("black"); ((Button)ns.get("searchButton")).fire(); return null; });
            waitFor(() -> ((ComboBox<?>)ns.get("hits")).getItems().size()==1);
            fx(() -> {
                check(((TextField)ns.get("jobId")).getText().equals(config.get("reviewed")),"Suchtreffer bindet richtige geprüfte Quelle");
                ((Button)ns.get("disconnectButton")).fire();
                check(((TextField)ns.get("jobId")).getText().isEmpty() && ((Button)ns.get("statusButton")).isDisabled(),"Trennung");
                return null;
            });
            System.out.println("PASS: actual Python figures-worker + JavaFX: image/upload SHA, retry key, bound job status, reviewed finding, foreign collection, token rejection and disconnect");
        } finally {
            try { process.getOutputStream().close(); } finally {
                if (!process.waitFor(5,TimeUnit.SECONDS)) process.destroyForcibly();
                Platform.exit();
            }
        }
    }
}
