package kioberflaeche.queue;

import kioberflaeche.agent.AgentJson;
import kioberflaeche.util.SimpleJson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Controls only review copies; ephemeral run IDs never enter this store. */
public final class RunArchive {
    private final Path root;
    public RunArchive() { this(Path.of(System.getProperty("ki.runArchiveDirectory",
            "C:/KI Arbeitsbereich/00_Auswertungen und Ausgaben/00_Ausgaben"))); }
    public RunArchive(Path root) { this.root = root.toAbsolutePath().normalize(); }
    public Path root() { return root; }
    private Map<String,Object> read(Path file) throws IOException {
        checkPath(file);
        try (var stream=Files.newInputStream(file)) {
            byte[] raw=stream.readNBytes(8*1024*1024+1);
            if(raw.length>8*1024*1024)throw new IOException("Ablagedatei zu gross");
            return SimpleJson.asObject(SimpleJson.parse(new String(raw,StandardCharsets.UTF_8)));
        } catch(RuntimeException e) { throw new IOException("Ablagedatei ungueltig",e); }
    }
    private void checkPath(Path p) throws IOException {
        if(!p.toAbsolutePath().normalize().startsWith(root))throw new IOException("Pfad ausserhalb der Ablage");
        for(Path part=p;part!=null;part=part.getParent())if(Files.isSymbolicLink(part))throw new IOException("Verknuepfter Ablagepfad");
    }
    public Map<String,Object> settings() throws IOException {
        var c=read(root.resolve(".ablage/einstellungen.json"));
        if(!"schreibai.run-archive-settings.v1".equals(c.get("schemaVersion"))
                || !Set.of("full","results","none").contains(c.get("mode")))throw new IOException("Ablage nicht eingerichtet");
        return c;
    }
    private void save(Map<String,Object> config) throws IOException {
        Path file=root.resolve(".ablage/einstellungen.json");checkPath(file);
        Path temp=Files.createTempFile(file.getParent(),".settings-",".tmp");
        try {
            Files.writeString(temp,AgentJson.encode(config)+"\n",StandardCharsets.UTF_8);
            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {Files.deleteIfExists(temp);}
    }
    public void mode(String mode) throws IOException {
        if(!Set.of("full","results","none").contains(mode))throw new IllegalArgumentException("mode");
        var c=new LinkedHashMap<>(settings());c.put("mode",mode);save(c);
    }
    public void include(String identity) throws IOException {
        // Only durable, known queue namespaces can be requested for a historical export.
        if(identity==null || !identity.matches("(?:agent-job|figure-series|figure-run|joy-regional|joy-step|n8n-execution):[A-Za-z0-9_.-]{1,150}"))
            throw new IOException("Dieser Auftrag hat keine dauerhafte Ergebnisablage");
        var c=new LinkedHashMap<>(settings());
        var ids=new LinkedHashSet<>(SimpleJson.asArray(c.get("includeExistingIds")));
        ids.add(identity);c.put("includeExistingIds",new ArrayList<>(ids));save(c);
    }
    public Map<String,Object> index() throws IOException {
        Path path=root.resolve(".ablage/index.json");
        return Files.exists(path) ? SimpleJson.asObject(read(path).get("records")) : Map.of();
    }
    public Path directory(Map<String,Object> index,String identity) throws IOException {
        var entry=SimpleJson.asObject(index.get(identity));
        String name=SimpleJson.asString(entry.get("directory"));
        if(!name.matches("Auftrag_[A-Za-z0-9_.-]{1,180}"))throw new IOException("Noch keine Ablage fuer diesen Auftrag vorhanden");
        Path path=root.resolve(name);checkPath(path);return path;
    }
    public String status() throws IOException {
        var s=read(root.resolve(".ablage/status.json"));
        Instant time=Instant.parse(SimpleJson.asString(s.get("updatedAt")));
        boolean stale=time.isBefore(Instant.now().minusSeconds(120));
        return (stale?"Ablagedienst: Stand veraltet":"Ablagedienst: aktiv")
                + " · "+SimpleJson.asString(s.get("archivedRecords"))+" Auftrags-/Teilauftragsverweise"
                + (SimpleJson.asArray(s.get("errors")).isEmpty()?"":" · Fehler bei der Ablage; Statusdatei pruefen");
    }
}
