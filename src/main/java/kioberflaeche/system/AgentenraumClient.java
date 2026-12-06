package kioberflaeche.system;

import kioberflaeche.util.SimpleJson;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bedienung des Agentenraums im Gast über tools/agentenraum/Agentenraum.ps1. */
public final class AgentenraumClient {
    public static final Set<String> ACTIONS = Set.of("status", "stop", "kill", "start", "sperren", "freigeben");
    public static final List<String> AGENTS = List.of("coding", "story", "sport");
    private final Path script;

    public AgentenraumClient(Path script) { this.script = script; }

    public Map<String, Object> run(String action, String agent) throws IOException, InterruptedException {
        if (!ACTIONS.contains(action)) throw new IllegalArgumentException("Unbekannte Aktion");
        if (agent != null && !AGENTS.contains(agent)) throw new IllegalArgumentException("Unbekannter Agent");
        List<String[]> p = new ArrayList<>();
        p.add(new String[]{"Aktion", action});
        if (agent != null) p.add(new String[]{"Agent", agent});
        PowerShellScript.Result r = PowerShellScript.run(script, p, 960);
        if (!r.ok()) throw new IOException("Agentenraum: " + lastLine(r.stderr() + r.stdout()));
        Map<String, Object> result = SimpleJson.asObject(SimpleJson.parse(PowerShellScript.jsonPart(r.stdout())));
        if (result.containsKey("fehler")) throw new IOException("Agentenraum: " + SimpleJson.asString(result.get("fehler")));
        return SimpleJson.asObject(result.get("ergebnis"));
    }

    static String lastLine(String text) {
        String[] lines = text.strip().split("\\R");
        String line = lines.length == 0 ? "" : lines[lines.length - 1];
        return line.length() > 300 ? line.substring(0, 300) : line;
    }
}
