package com.modhub.service;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 構造とサイズを確認する。JARを実行したり展開先に書き出したりしない。 */
public final class UploadContentValidator {
    private static final long MAX_EXPANDED_BYTES = 256L * 1024 * 1024;
    private static final int MAX_ENTRIES = 20_000;
    private static final long MAX_PIXELS = 4_194_304;

    private UploadContentValidator() {}

    public static void validate(Path file, String ext) {
        try {
            switch (ext) {
                case ".jar" -> validateJar(file);
                case ".png", ".jpg", ".jpeg" -> validateImage(file, ext);
                default -> throw invalid();
            }
        } catch (IOException e) {
            throw invalid();
        }
    }

    private static void validateJar(Path file) throws IOException {
        try (InputStream header = Files.newInputStream(file)) {
            byte[] magic = header.readNBytes(4);
            if (magic.length != 4 || magic[0] != 'P' || magic[1] != 'K' || magic[2] != 3 || magic[3] != 4) {
                throw invalid();
            }
        }
        try (ZipFile zip = new ZipFile(file.toFile())) {
            if (zip.size() == 0 || zip.size() > MAX_ENTRIES) throw invalid();
            Set<String> names = new HashSet<>();
            long total = 0;
            byte[] buffer = new byte[8192];
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith("/") || name.contains("\\") || name.contains(":")
                        || Set.of("..", ".").contains(name)
                        || java.util.Arrays.asList(name.split("/")).contains("..")
                        || !names.add(name) || entry.getSize() < 0
                        || entry.getSize() > MAX_EXPANDED_BYTES - total) throw invalid();
                CRC32 crc = new CRC32();
                long entryBytes = 0;
                try (InputStream stream = zip.getInputStream(entry)) {
                    int n;
                    while ((n = stream.read(buffer)) != -1) {
                        entryBytes += n;
                        total += n;
                        if (total > MAX_EXPANDED_BYTES || entryBytes > entry.getSize()) throw invalid();
                        crc.update(buffer, 0, n);
                    }
                }
                if (entryBytes != entry.getSize() || crc.getValue() != entry.getCrc()) throw invalid();
            }
        }
    }

    private static void validateImage(Path path, String ext) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(path.toFile())) {
            if (input == null) throw invalid();
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String expected = ".png".equals(ext) ? "PNG" : "JPEG";
                if (!expected.equalsIgnoreCase(reader.getFormatName())) throw invalid();
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || (long) w * h > MAX_PIXELS) throw invalid();
                if (reader.read(0) == null) throw invalid();
            } finally {
                reader.dispose();
            }
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("ファイルの形式が不正か、展開後のサイズ・画像サイズが上限を超えています。");
    }
}
