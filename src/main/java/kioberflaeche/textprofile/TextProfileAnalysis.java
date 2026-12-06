package kioberflaeche.textprofile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Local analysis of case-insensitive word forms and sentence-local neighbors. */
public record TextProfileAnalysis(int total, List<WordCount> frequencies,
                                  Map<String, Neighbors> neighborIndex, List<Section> sections) {
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Pattern WORD = Pattern.compile(
            "[\\p{L}\\p{M}]+(?:[-‐‑'’][\\p{L}\\p{M}]+)*");
    private static final Pattern BREAK = Pattern.compile("[.!?…]|\\R\\h*\\R");

    public enum SectionKind { PARENTHESES, QUOTED }
    public record Section(SectionKind kind, int start, int end) {}
    public record WordCount(String word, int count) {}
    public record Neighbors(List<WordCount> before, List<WordCount> after) {
        private static final Neighbors EMPTY = new Neighbors(List.of(), List.of());
    }
    private record Delimiter(SectionKind kind, char close, int start) {}

    public int distinct() { return frequencies.size(); }
    public Neighbors neighbors(String word) {
        return neighborIndex.getOrDefault(normalize(word), Neighbors.EMPTY);
    }

    public static String normalize(String word) {
        return Normalizer.normalize(word.strip(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    public static TextProfileAnalysis read(Path path) throws IOException {
        if (!Files.isRegularFile(path)) throw new IOException("Keine normale Textdatei.");
        try (var stream = Files.newInputStream(path)) {
            byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("Die Datei ist größer als 2 MiB.");
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return analyze(text.startsWith("\uFEFF") ? text.substring(1) : text);
        }
    }

    public static TextProfileAnalysis analyze(String text) {
        var words = WORD.matcher(text);
        var breaks = BREAK.matcher(text);
        var counts = new HashMap<String, Integer>();
        var before = new HashMap<String, Map<String, Integer>>();
        var after = new HashMap<String, Map<String, Integer>>();
        String previous = null;
        int previousEnd = 0;
        int total = 0;
        while (words.find()) {
            String word = normalize(words.group());
            if (previous != null && !breaks.region(previousEnd, words.start()).find()) {
                after.computeIfAbsent(previous, unused -> new HashMap<>()).merge(word, 1, Integer::sum);
                before.computeIfAbsent(word, unused -> new HashMap<>()).merge(previous, 1, Integer::sum);
            }
            counts.merge(word, 1, Integer::sum);
            previous = word;
            previousEnd = words.end();
            total++;
        }
        var result = new HashMap<String, Neighbors>();
        for (String word : counts.keySet()) {
            result.put(word, new Neighbors(rank(before.getOrDefault(word, Map.of())),
                    rank(after.getOrDefault(word, Map.of()))));
        }
        return new TextProfileAnalysis(total, rank(counts), Map.copyOf(result), sections(text));
    }

    private static List<WordCount> rank(Map<String, Integer> counts) {
        return counts.entrySet().stream().map(e -> new WordCount(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingInt(WordCount::count).reversed().thenComparing(WordCount::word)).toList();
    }

    /** Balanced marked spans, excluding the delimiters; no inference of speech or authorship. */
    private static List<Section> sections(String text) {
        var open = new ArrayDeque<Delimiter>();
        var result = new ArrayList<Section>();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!open.isEmpty() && c == open.peek().close()) {
                Delimiter d = open.pop();
                result.add(new Section(d.kind(), d.start(), i));
                continue;
            }
            char close = switch (c) {
                case '(' -> ')';
                case '„' -> '“';
                case '‚' -> '‘';
                case '“' -> '”';
                case '»' -> '«';
                case '›' -> '‹';
                case '«' -> '»';
                case '"' -> '"';
                default -> 0;
            };
            if (close != 0) open.push(new Delimiter(
                    c == '(' ? SectionKind.PARENTHESES : SectionKind.QUOTED, close, i + 1));
        }
        result.sort(Comparator.comparingInt(Section::start));
        return List.copyOf(result);
    }
}
