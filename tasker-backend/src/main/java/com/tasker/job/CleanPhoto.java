package com.tasker.job;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Optional;

/**
 * Draws a photo again as a new JPEG, so nothing hidden comes along. Phones often write the exact GPS position
 * into a photo, and a provider may not know the address before payment (BOOK-06).
 */
final class CleanPhoto {

    private static final int LONGEST_SIDE = 1600;
    private static final long MOST_PIXELS = 50_000_000;

    private CleanPhoto() {}

    /** Empty when this is not a photo we can read. */
    static Optional<byte[]> from(byte[] file) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(file))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return Optional.empty();
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                if (!format.equals("jpeg") && !format.equals("png")) return Optional.empty();
                reader.setInput(in, true, true);
                // The size is checked before unpacking: a tiny file can claim to be a huge picture.
                long width = reader.getWidth(0), height = reader.getHeight(0);
                if (width * height > MOST_PIXELS) return Optional.empty();
                ImageReadParam param = reader.getDefaultReadParam();
                int skip = (int) Math.max(1, Math.max(width, height) / LONGEST_SIDE);
                param.setSourceSubsampling(skip, skip, 0, 0);
                return Optional.of(draw(reader.read(0, param), format.equals("jpeg") ? orientation(file) : 1));
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException unreadable) { // broken files make the reader fail in many ways
            return Optional.empty();
        }
    }

    private static byte[] draw(BufferedImage photo, int orientation) throws IOException {
        int w = photo.getWidth(), h = photo.getHeight();
        double scale = Math.min(1, (double) LONGEST_SIDE / Math.max(w, h));
        boolean onItsSide = orientation >= 5;
        int width = Math.max(1, (int) Math.round((onItsSide ? h : w) * scale));
        int height = Math.max(1, (int) Math.round((onItsSide ? w : h) * scale));
        BufferedImage clean = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = clean.createGraphics();
        pen.setColor(Color.WHITE);
        pen.fillRect(0, 0, width, height);
        pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        AffineTransform upright = AffineTransform.getScaleInstance(scale, scale);
        upright.concatenate(switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        });
        pen.drawImage(photo, upright, null);
        pen.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(clean, "jpeg", out);
        return out.toByteArray();
    }

    /** How the phone was held, 1 to 8. It is written in the hidden part that we throw away. */
    private static int orientation(byte[] jpeg) {
        for (int at = 2; at + 4 <= jpeg.length && (jpeg[at] & 0xff) == 0xFF; ) {
            int marker = jpeg[at + 1] & 0xff;
            int length = number(jpeg, at + 2, 2, false);
            if (marker == 0xDA || length < 2) break; // the picture itself starts here
            if (marker == 0xE1 && at + 18 <= jpeg.length && jpeg[at + 4] == 'E' && jpeg[at + 5] == 'x') {
                int start = at + 10;
                boolean littleFirst = jpeg[start] == 'I';
                int entries = start + number(jpeg, start + 4, 4, littleFirst);
                int count = number(jpeg, entries, 2, littleFirst);
                for (int i = 0; i < count; i++) {
                    int entry = entries + 2 + i * 12;
                    if (number(jpeg, entry, 2, littleFirst) == 0x0112) {
                        return number(jpeg, entry + 8, 2, littleFirst);
                    }
                }
                break;
            }
            at += 2 + length;
        }
        return 1;
    }

    /** 0 outside the file, so a broken photo is simply not turned. */
    private static int number(byte[] data, int at, int size, boolean littleFirst) {
        if (at < 0 || at + size > data.length) return 0;
        int value = 0;
        for (int i = 0; i < size; i++) {
            value = value << 8 | data[at + (littleFirst ? size - 1 - i : i)] & 0xff;
        }
        return value;
    }
}
