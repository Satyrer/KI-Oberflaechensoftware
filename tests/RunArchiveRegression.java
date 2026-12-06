import kioberflaeche.queue.RunArchive;
import kioberflaeche.agent.AgentJson;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

public class RunArchiveRegression {
    private static int checks;
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);checks++;}
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]).toAbsolutePath().resolve("archive-fixture");Files.createDirectories(root.resolve(".ablage"));
        Path config=root.resolve(".ablage/einstellungen.json");
        Files.writeString(config,AgentJson.encode(Map.of("schemaVersion","schreibai.run-archive-settings.v1","mode","full",
                "since",Instant.now().toString(),"includeExistingIds",List.of(),"overrides",Map.of("agent-job:old","results"))));
        RunArchive archive=new RunArchive(root);
        archive.mode("results");check(archive.settings().get("mode").equals("results"),"iterations can be disabled");
        check(archive.settings().get("overrides").equals(Map.of("agent-job:old","results")),"mode update preserves per-job settings");
        archive.mode("none");check(archive.settings().get("mode").equals("none"),"archive can be disabled");
        archive.mode("full");check(archive.settings().get("mode").equals("full"),"archive can be reenabled");
        archive.include("figure-series:fixture");archive.include("figure-series:fixture");
        check(((List<?>)archive.settings().get("includeExistingIds")).size()==1,"historical request idempotent");
        byte[] before=Files.readAllBytes(config);
        for(String id:new String[]{"ephemeral:0123","dolphin:0123","figure-series:../escape"}) {
            try{archive.include(id);throw new AssertionError("private or invalid ID accepted");}catch(java.io.IOException expected){checks++;}
            check(Arrays.equals(before,Files.readAllBytes(config)),"rejected ID must leave no disk evidence");
        }
        check(archive.directory(Map.of("x",Map.of("directory","Auftrag_x_123")),"x").equals(root.resolve("Auftrag_x_123")),"archive path resolves");
        try{archive.directory(Map.of("x",Map.of("directory","../escape")),"x");throw new AssertionError("escape accepted");}
        catch(java.io.IOException expected){checks++;}
        Files.writeString(root.resolve(".ablage/status.json"),AgentJson.encode(Map.of("updatedAt",Instant.now().minusSeconds(121).toString(),"archivedRecords",1,"errors",List.of())));
        check(archive.status().contains("veraltet"),"stopped service is not shown healthy");
        System.out.println("PASS: "+checks+" archive control checks; synthetic files only.");
    }
}
