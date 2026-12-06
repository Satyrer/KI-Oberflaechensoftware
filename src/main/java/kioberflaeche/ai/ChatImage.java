package kioberflaeche.ai;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** Prepare the actual selected image in memory for the chat gateway. */
public final class ChatImage {
    private static final int MAX_EDGE = 1536;
    private static final int MAX_BYTES = 3 * 1024 * 1024;
    private ChatImage() {}

    public static String encode(Path path) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(path.toFile())) {
            if (input == null) throw new IOException("Die Bilddatei kann nicht geöffnet werden.");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Die Datei enthält kein lesbares PNG- oder JPEG-Bild.");
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName();
                boolean png = format.equalsIgnoreCase("png");
                if (!png && !format.equalsIgnoreCase("jpeg"))
                    throw new IOException("Bitte ein PNG- oder JPEG-Bild auswählen.");
                reader.setInput(input, true, true);
                int edge = Math.max(reader.getWidth(0), reader.getHeight(0));
                int step = Math.max(1, edge / MAX_EDGE);
                ImageReadParam params = reader.getDefaultReadParam();
                params.setSourceSubsampling(step, step, 0, 0);
                BufferedImage source = reader.read(0, params);
                int target = Math.min(MAX_EDGE, Math.max(source.getWidth(), source.getHeight()));
                while (target > 0) {
                    double ratio = (double)target / Math.max(source.getWidth(), source.getHeight());
                    var scaled = new BufferedImage(Math.max(1,(int)Math.round(source.getWidth()*ratio)),
                            Math.max(1,(int)Math.round(source.getHeight()*ratio)),
                            png && source.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = scaled.createGraphics();
                    try {
                        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                        g.drawImage(source, 0, 0, scaled.getWidth(), scaled.getHeight(), null);
                    } finally { g.dispose(); }
                    var bytes = new ByteArrayOutputStream();
                    try (var output = new MemoryCacheImageOutputStream(bytes)) {
                        if (!ImageIO.write(scaled, png ? "png" : "jpeg", output))
                            throw new IOException("Die Bildansicht konnte nicht kodiert werden.");
                    }
                    if (bytes.size() <= MAX_BYTES) return Base64.getEncoder().encodeToString(bytes.toByteArray());
                    target = target * 3 / 4;
                }
                throw new IOException("Die Bildansicht überschreitet die zulässige Größe.");
            } finally { reader.dispose(); }
        }
    }
}
