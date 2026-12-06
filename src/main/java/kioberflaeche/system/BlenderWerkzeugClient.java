package kioberflaeche.system;

import kioberflaeche.story.StoryReviewStore;
import kioberflaeche.util.SimpleJson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Aufträge an das Blender-Werkzeug (feste Operationen) über tools/agentenraum/Blender.ps1. */
public final class BlenderWerkzeugClient {
    public static final List<String> OPERATIONS = List.of("pruefen", "glatten", "uv_abwickeln", "export_gltf", "rendern");
    public static final Set<String> FORMATS = Set.of("obj", "glb", "gltf", "stl", "ply");
    private final Path script;
    private final Path store;

    public BlenderWerkzeugClient(Path script, Path store) { this.script = script; this.store = store; }

    /** Auftrag aus gewählten Operationen; Parameter bleiben bei den Werkzeugstandards. */
    public static Map<String, Object> order(List<String> operations, int edgePx, String purpose) {
        if (operations.isEmpty()) throw new IllegalArgumentException("Mindestens eine Operation wählen.");
        List<Object> steps = new ArrayList<>();
        for (String op : operations) {
            if (!OPERATIONS.contains(op)) throw new IllegalArgumentException("Unbekannte Operation " + op);
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("operation", op);
            if (op.equals("rendern")) step.put("parameter", Map.of("kante_px", edgePx));
            steps.add(step);
        }
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("zweck", purpose.length() > 300 ? purpose.substring(0, 300) : purpose);
        order.put("schritte", steps);
        return order;
    }

    public record Run(Path folder, Map<String, Object> receipt) {}

    public Run run(Map<String, Object> order, Path model) throws IOException, InterruptedException {
        String name = model.getFileName().toString();
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase() : "";
        if (!FORMATS.contains(ext)) throw new IOException("Format nicht unterstützt: " + ext);
        Path folder = store.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")));
        Files.createDirectories(folder);
        Path orderFile = folder.resolve("auftrag.json");
        Files.writeString(orderFile, StoryReviewStore.json(order), StandardCharsets.UTF_8);
        PowerShellScript.Result r = PowerShellScript.run(script, List.of(
                new String[]{"Aktion", "auftrag"}, new String[]{"Auftrag", orderFile.toString()},
                new String[]{"Eingabe", model.toString()}, new String[]{"Ziel", folder.toString()}), 4 * 3600);
        Files.writeString(folder.resolve("lauf.json"), r.stdout(), StandardCharsets.UTF_8);
        Map<String, Object> outer = SimpleJson.asObject(SimpleJson.parse(PowerShellScript.jsonPart(r.stdout())));
        Map<String, Object> result = SimpleJson.asObject(outer.get("result"));
        if (result.containsKey("fehler")) throw new IOException("Werkzeug lehnt ab: " + SimpleJson.asString(result.get("fehler")));
        Map<String, Object> receipt = SimpleJson.asObject(result.get("quittung"));
        if (receipt.isEmpty()) throw new IOException("Keine Quittung vom Werkzeug.");
        String id = SimpleJson.asString(receipt.get("auftrag_id"));
        return new Run(id.isEmpty() ? folder : folder.resolve(id), receipt);
    }
}
