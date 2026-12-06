package kioberflaeche.queue;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Display source timestamps, never observation times, as execution boundaries. */
public final class JobTimes {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss z").withZone(ZoneId.systemDefault());
    private JobTimes() {}
    public static String date(Instant value) { return value == null ? "nicht belegt" : DATE.format(value); }
    public static String start(Instant value, String status) {
        return value != null ? date(value) : java.util.Set.of("queued", "held").contains(status)
                ? "noch nicht gestartet" : "nicht belegt / nicht gestartet";
    }
    public static String finish(Instant value, String status) {
        return value != null ? date(value) : java.util.Set.of("completed", "failed", "cancelled", "exhausted", "awaiting_review").contains(status)
                ? "nicht belegt" : "noch offen";
    }
    public static String details(Instant created, Instant started, Instant finished, String status) {
        return "Angelegt: " + date(created) + "\nBeginn: " + start(started, status) + "\nAbschluss: " + finish(finished, status);
    }
}
