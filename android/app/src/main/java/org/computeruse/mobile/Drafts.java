package org.computeruse.mobile;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;

final class Drafts {
    private final File folder;

    Drafts(File appPrivateDirectory) {
        folder = new File(appPrivateDirectory, "drafts");
    }

    File saveNew(String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length == 0 || bytes.length > 64000) throw new IOException("Draft must be 1–64,000 UTF-8 bytes.");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Couldn't create the drafts folder.");
        File file = File.createTempFile("Draft-", ".txt", folder);
        try {
            Files.write(file.toPath(), bytes);
        } catch (IOException failure) {
            file.delete();
            throw failure;
        }
        return file;
    }

    File importText(java.io.InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(64001);
        if (bytes.length > 64000) throw new IOException("Draft is too large.");
        return saveNew(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString());
    }

    File[] list() {
        File[] files = folder.listFiles(f -> f.isFile() && f.getName().startsWith("Draft-") && f.getName().endsWith(".txt"));
        if (files == null) return new File[0];
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
        return files;
    }

    String read(File file) throws IOException {
        if (file.length() > 64000) throw new IOException("Draft is too large.");
        return Files.readString(file.toPath(), StandardCharsets.UTF_8);
    }
}
