package kioberflaeche.system;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Führt ein festes lokales PowerShell-Skript mit benannten Parametern aus und liefert die UTF-8-Ausgabe. */
public final class PowerShellScript {
    public record Result(int exitCode, String stdout, String stderr) {
        public boolean ok() { return exitCode == 0; }
    }

    private PowerShellScript() {}

    static String quote(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    /** Baut den Befehlstext; Werte werden als PowerShell-Literale eingesetzt, nie als Code. */
    public static String command(Path script, List<String[]> parameters) {
        StringBuilder sb = new StringBuilder("[Console]::OutputEncoding=[Text.Encoding]::UTF8; $ProgressPreference='SilentlyContinue'; & ");
        sb.append(quote(script.toString()));
        for (String[] p : parameters) {
            if (!p[0].matches("[A-Za-z]{1,32}")) throw new IllegalArgumentException("Ungültiger Parametername");
            sb.append(" -").append(p[0]);
            if (p.length > 1 && p[1] != null) sb.append(' ').append(quote(p[1]));
        }
        sb.append("; exit $LASTEXITCODE");
        return sb.toString();
    }

    public static Result run(Path script, List<String[]> parameters, long timeoutSeconds) throws IOException, InterruptedException {
        if (!Files.isRegularFile(script)) throw new IOException("Skript fehlt: " + script);
        String encoded = Base64.getEncoder().encodeToString(command(script, parameters).getBytes(StandardCharsets.UTF_16LE));
        List<String> cmd = new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-NonInteractive",
                "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded));
        Process process = new ProcessBuilder(cmd).directory(script.getParent().toFile()).start();
        process.getOutputStream().close();
        ByteArrayOutputStream out = new ByteArrayOutputStream(), err = new ByteArrayOutputStream();
        Thread a = pump(process.getInputStream(), out), b = pump(process.getErrorStream(), err);
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            throw new IOException("Zeitlimit überschritten (" + timeoutSeconds + " s).");
        }
        a.join(5000); b.join(5000);
        return new Result(process.exitValue(), out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private static Thread pump(InputStream in, ByteArrayOutputStream target) {
        Thread t = new Thread(() -> {
            try (in) { in.transferTo(target); } catch (IOException ignored) { /* Prozess beendet */ }
        }, "powershell-pump");
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** Erste JSON-Struktur in der Ausgabe (PowerShell kann Warnzeilen davor schreiben). */
    public static String jsonPart(String stdout) throws IOException {
        int i = stdout.indexOf('{');
        int j = stdout.lastIndexOf('}');
        if (i < 0 || j < i) throw new IOException("Keine JSON-Antwort erhalten.");
        return stdout.substring(i, j + 1);
    }
}
