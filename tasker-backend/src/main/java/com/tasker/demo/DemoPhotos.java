package com.tasker.demo;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.multipart.support.StandardMultipartHttpServletRequest;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;

/** The demo keeps nobody's photos. Whatever is sent, a drawing takes its place before any other code sees it. */
@Component("multipartResolver")
@Profile("demo")
public class DemoPhotos extends StandardServletMultipartResolver {

    private final byte[] drawing = draw();

    @Override
    public MultipartHttpServletRequest resolveMultipart(HttpServletRequest request) {
        return new StandardMultipartHttpServletRequest(request, false) {
            @Override
            protected MultiValueMap<String, MultipartFile> getMultipartFiles() {
                MultiValueMap<String, MultipartFile> drawings = new LinkedMultiValueMap<>();
                super.getMultipartFiles().keySet().forEach(name -> drawings.add(name, new Drawing(name, drawing)));
                return drawings;
            }
        };
    }

    /** A room with a window. */
    private static byte[] draw() {
        BufferedImage room = new BufferedImage(480, 360, BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = room.createGraphics();
        fill(pen, 0xDCEFEB, 0, 0, 480, 250);
        fill(pen, 0xC9B79C, 0, 250, 480, 110);
        fill(pen, 0xFFFFFF, 60, 50, 130, 120);
        fill(pen, 0x9CCFE0, 68, 58, 114, 104);
        fill(pen, 0x0B3B3C, 250, 170, 180, 90);
        fill(pen, 0x0FA98F, 262, 150, 156, 50);
        pen.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(room, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void fill(Graphics2D pen, int color, int x, int y, int width, int height) {
        pen.setColor(new Color(color));
        pen.fillRect(x, y, width, height);
    }

    private record Drawing(String name, byte[] bytes) implements MultipartFile {
        @Override public String getName() { return name; }
        @Override public String getOriginalFilename() { return "drawing.png"; }
        @Override public String getContentType() { return "image/png"; }
        @Override public boolean isEmpty() { return false; }
        @Override public long getSize() { return bytes.length; }
        @Override public byte[] getBytes() { return bytes.clone(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public void transferTo(File file) throws IOException { Files.write(file.toPath(), bytes); }
    }
}
