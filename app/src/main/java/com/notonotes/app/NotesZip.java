package com.notonotes.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CheckedInputStream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class NotesZip {
    static final int MAX_ARCHIVE_BYTES = 64 * 1024 * 1024;
    private static final int MAX_NOTE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_NOTES = 10_000;
    private static final String MARKDOWN_PATH = "/notes.md";

    private NotesZip() {}

    public static void write(OutputStream output, List<Note> notes, String untitled) throws IOException {
        Set<String> folders = new HashSet<>();
        try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            for (Note note : notes) {
                String folder = NoteNames.unique(folderName(note.title), folders, untitled);
                zip.putNextEntry(new ZipEntry(folder + MARKDOWN_PATH));
                zip.write(note.body.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }

    public static List<Note> read(File archive) throws IOException {
        List<Note> notes = new ArrayList<>();
        int remaining = MAX_ARCHIVE_BYTES;
        try (ZipFile zip = new ZipFile(archive, StandardCharsets.UTF_8)) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String path = entry.getName();
                int slash = path.indexOf('/');
                if (entry.isDirectory() || slash < 1 || !path.substring(slash).equals(MARKDOWN_PATH)) continue;
                String title = path.substring(0, slash);
                if (!validFolder(title)) throw new IOException("Invalid note folder");
                if (notes.size() == MAX_NOTES) throw new IOException("Too many notes");
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                CRC32 checksum = new CRC32();
                try (CheckedInputStream input = new CheckedInputStream(zip.getInputStream(entry), checksum)) {
                    remaining -= copyLimited(input, body, Math.min(remaining, MAX_NOTE_BYTES));
                }
                if (checksum.getValue() != entry.getCrc() || body.size() != entry.getSize()) {
                    throw new IOException("Corrupt notes.md entry");
                }
                String markdown = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body.toByteArray())).toString();
                notes.add(Note.create(title, markdown));
            }
        }
        if (notes.isEmpty()) throw new IOException("No notes.md files");
        return notes;
    }

    static int copyLimited(InputStream input, OutputStream output, int limit) throws IOException {
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (read > limit - total) throw new IOException("ZIP size limit exceeded");
            output.write(buffer, 0, read);
            total += read;
        }
        return total;
    }

    private static String folderName(String title) {
        String cleaned = title.replace('\\', '_').replaceAll("[/:*?\"<>|\\p{Cntrl}]", "_").trim();
        return cleaned.replaceFirst("[. ]+$", "");
    }

    private static boolean validFolder(String title) {
        return !title.trim().isEmpty() && !title.equals(".") && !title.equals("..")
                && title.indexOf('\\') < 0 && title.indexOf(0) < 0;
    }
}
