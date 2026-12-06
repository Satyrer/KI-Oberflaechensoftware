import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.*;
import javafx.scene.control.*;
import kioberflaeche.agent.AgentJson;
import kioberflaeche.controller.WorkQueueController;
import kioberflaeche.queue.RunArchive;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class RunArchiveUiRegression extends AgentUiRegression {
    public static void main(String[] args)throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((t,e)->{e.printStackTrace();System.exit(1);});
        Path audit=Path.of(args[0]).toAbsolutePath();Files.createDirectories(audit);
        Path root=Files.createTempDirectory(audit,"archive-ui-");Files.createDirectories(root.resolve(".ablage"));
        System.setProperty("ki.runArchiveDirectory",root.toString());
        Path monitor=Files.createDirectory(root.resolve("monitor"));System.setProperty("ki.queueMonitorDirectory",monitor.toString());
        Files.writeString(root.resolve(".ablage/einstellungen.json"),AgentJson.encode(Map.of("schemaVersion","schreibai.run-archive-settings.v1",
                "mode","full","since",Instant.now().toString(),"includeExistingIds",List.of(),"overrides",Map.of())));
        Files.writeString(root.resolve(".ablage/status.json"),AgentJson.encode(Map.of("updatedAt",Instant.now().toString(),"archivedRecords",0,"errors",List.of())));
        var record=new LinkedHashMap<String,Object>();record.put("id","agent-job:"+"a".repeat(32));record.put("title","Pruefauftrag");
        record.put("status","running");record.put("createdAt",Instant.now().toString());record.put("updatedAt",Instant.now().toString());
        Files.writeString(monitor.resolve("monitor-snapshot.json"),AgentJson.encode(Map.of("schemaVersion","schreibai.work-monitor.v1",
                "generatedAt",Instant.now().toString(),"source",Map.of("id","fixture","readOnly",true),"records",List.of(record))));
        CountDownLatch started=new CountDownLatch(1);Platform.startup(started::countDown);started.await();
        try {
            FXMLLoader loader=new FXMLLoader(RunArchiveUiRegression.class.getResource("/fxml/work_queue.fxml"));
            loader.setControllerFactory(type->new WorkQueueController(new kioberflaeche.ai.EphemeralTextClient("","")));
            AtomicReference<Parent> view=new AtomicReference<>();
            fx(()->{view.set(loader.load());new Scene(view.get(),1100,720);view.get().getStylesheets().add(RunArchiveUiRegression.class.getResource("/css/chat.css").toExternalForm());
                ((TabPane)field(loader,"sources")).getSelectionModel().select(1);((WorkQueueController)loader.getController()).startMonitoring();});
            waitFor(()->!((CheckBox)field(loader,"archiveResults")).isDisabled() && ((Label)field(loader,"archiveStatus")).getText().contains("aktiv"));
            RunArchive archive=new RunArchive(root);
            fx(()->{
                CheckBox results=field(loader,"archiveResults"),iterations=field(loader,"archiveIterations");
                check(results.isSelected() && iterations.isSelected(),"configured full mode appears in UI");
                iterations.fire();check(archive.settings().get("mode").equals("results"),"iteration checkbox writes results mode");
                results.fire();check(archive.settings().get("mode").equals("none") && iterations.isDisabled(),"result checkbox disables archive and step control");
                results.fire();iterations.fire();check(archive.settings().get("mode").equals("full"),"both options reenable full mode");
                ((TableView<?>)field(loader,"serverTable")).getSelectionModel().selectFirst();
                var method=WorkQueueController.class.getDeclaredMethod("includeSelectedArchive");method.setAccessible(true);method.invoke(loader.getController());
                check(((List<?>)archive.settings().get("includeExistingIds")).contains(record.get("id")),"selected durable job is requested by stable ID");
                ((TitledPane)field(loader,"archiveOptions")).setExpanded(true);
                shot(view.get(),1100,720,audit.resolve("archive-options.png"));
                shot(view.get(),640,600,audit.resolve("archive-options-small.png"));
            });
            System.out.println("PASS: "+checks+" archive UI checks; isolated settings only.");
        } finally {Platform.exit();}
    }
}
