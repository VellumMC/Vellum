package vellum.installer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class PrismPatcher {
    public enum State {
        UNPATCHED, PATCHED, PARTIAL, UNSUPPORTED, OUTDATED
    }

    public record Status(State state, String summary, List<String> details) {
    }

    public record Result(Path file, Path backup, Path record, boolean changed, List<String> lines) {
    }

    public static final String BACKUP_SUFFIX = ".vellum-orig";
    public static final String RECORD_SUFFIX = ".vellum-patch.json";
    public static final long MAX_BYTES = 1L << 30;

    private PrismPatcher() {
    }

    public static Path backupOf(Path file) {
        return file.resolveSibling(file.getFileName() + BACKUP_SUFFIX);
    }

    public static Path recordOf(Path file) {
        return file.resolveSibling(file.getFileName() + RECORD_SUFFIX);
    }

    public static List<Integer> find(byte[] data, byte[] pat) {
        List<Integer> out = new ArrayList<>();
        if (pat.length == 0) {
            return out;
        }
        int last = data.length - pat.length;
        for (int i = 1; i <= last - 1; i++) {
            if (data[i] != pat[0] || data[i - 1] != 0 || data[i + pat.length] != 0) {
                continue;
            }
            int j = 1;
            while (j < pat.length && data[i + j] == pat[j]) {
                j++;
            }
            if (j == pat.length) {
                out.add(i);
            }
        }
        return out;
    }

    static byte[] padded(PrismPatchSet.Target t) {
        byte[] p = new byte[t.old().length];
        System.arraycopy(t.replacement(), 0, p, 0, t.replacement().length);
        return p;
    }

    public static Status analyze(byte[] data, List<PrismPatchSet.Target> targets) {
        List<String> details = new ArrayList<>();
        boolean allOld = true;
        boolean allNew = true;
        boolean anyOld = false;
        boolean anyNew = false;
        boolean unexpected = false;
        for (PrismPatchSet.Target t : targets) {
            int o = find(data, t.old()).size();
            int n = find(data, padded(t)).size();
            details.add(t.label() + ": " + o + " of " + t.oldText() + ", " + n + " of " + t.newText());
            if (!t.required()) {
                continue;
            }
            boolean oldOk = o == t.expected();
            boolean newOk = o == 0 && n >= 1;
            allOld &= oldOk;
            allNew &= newOk;
            anyOld |= oldOk;
            anyNew |= newOk;
            unexpected |= !oldOk && !newOk && (o != 0 || n != 0);
        }
        if (allOld) {
            return new Status(State.UNPATCHED, "Not patched", details);
        }
        if (allNew) {
            return new Status(State.PATCHED, "Patched", details);
        }
        if (anyOld && anyNew) {
            return new Status(State.PARTIAL, "Partly patched", details);
        }
        String why = unexpected ? "unexpected contents, this is not a Prism version the installer knows" : "this is not a supported Prism program";
        return new Status(State.UNSUPPORTED, "Cannot patch: " + why, details);
    }

    public static Status classify(byte[] data) {
        return ElfFile.isElf(data) ? classifyElf(data) : classifyLiterals(data);
    }

    private static Status classifyElf(byte[] data) {
        if (PrismInject.injected(data)) {
            return new Status(State.PATCHED, "Patched", List.of());
        }
        Status literals = classifyLiterals(data);
        if (literals.state() == State.PATCHED || literals.state() == State.OUTDATED) {
            return new Status(State.OUTDATED, "Patched (older version), update available", literals.details());
        }
        try {
            PrismInject.plan(data);
            return new Status(State.UNPATCHED, "Not patched", literals.details());
        } catch (IOException e) {
            return new Status(State.UNSUPPORTED, "Cannot patch: " + e.getMessage(), literals.details());
        }
    }

    private static Status classifyLiterals(byte[] data) {
        Status st = analyze(data, PrismPatchSet.standard());
        if (st.state() == State.UNSUPPORTED || st.state() == State.PARTIAL) {
            Status old = analyze(data, PrismPatchSet.legacy());
            if (old.state() == State.PATCHED) {
                return new Status(State.OUTDATED, "Patched (older version), update available", old.details());
            }
        }
        if (st.state() == State.PATCHED && missing(data, PrismPatchSet.standard())) {
            return new Status(State.OUTDATED, "Patched (older version), update available", st.details());
        }
        return st;
    }

    private static boolean missing(byte[] data, List<PrismPatchSet.Target> targets) {
        return targets.stream().anyMatch(t -> !t.required() && find(data, t.old()).size() == t.expected());
    }

    public static Status status(Path file) {
        try {
            return classify(read(file));
        } catch (IOException e) {
            return new Status(State.UNSUPPORTED, "Cannot patch: " + e.getMessage(), List.of());
        }
    }

    static byte[] read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            throw new IOException(file + " is not a file");
        }
        long size = Files.size(file);
        if (size > MAX_BYTES) {
            throw new IOException(file + " is too large to be Prism");
        }
        return Files.readAllBytes(file);
    }

    static String sha256(byte[] d) {
        return Fs.hex("SHA-256", d);
    }

    static IOException friendly(Path file, IOException e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
        if (m.contains("being used by another process") || m.contains("text file busy")) {
            return new IOException("Close Prism first, then try again. " + file + " is in use.", e);
        }
        if (e instanceof AccessDeniedException
                || m.contains("permission denied") || m.contains("read-only")) {
            return new IOException(notWritable(file), e);
        }
        return e;
    }

    static String notWritable(Path file) {
        return "Cannot write to " + file + " or its folder " + file.toAbsolutePath().getParent()
                + ". The folder is not writable for you; run the installer with permission to write there, or use a Prism copy you own.";
    }

    static void checkWritable(Path file) throws IOException {
        if (!Files.isWritable(file)) {
            throw new IOException("The file " + file + " is read-only. " + notWritable(file));
        }
        Path dir = file.toAbsolutePath().getParent();
        if (!Files.isWritable(dir)) {
            throw new IOException(notWritable(file));
        }
    }

    static void writeAtomic(Path dest, byte[] data, Path permsFrom) throws IOException {
        Path tmp = Fs.temp(dest);
        try {
            try {
                Files.setPosixFilePermissions(tmp, Files.getPosixFilePermissions(permsFrom));
            } catch (UnsupportedOperationException ignored) {
            }
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buf = ByteBuffer.wrap(data);
                while (buf.hasRemaining()) {
                    ch.write(buf);
                }
                ch.force(true);
            }
            Fs.move(tmp, dest);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static Map<String, Object> readRecord(Path rec) throws IOException {
        return Js.parseObject(Files.readString(rec, StandardCharsets.UTF_8), rec.toString());
    }

    public static Result patch(Path file, String installerVersion) throws IOException {
        byte[] data = read(file);
        Status st = classify(data);
        List<String> lines = new ArrayList<>();
        Path backup = backupOf(file);
        Path rec = recordOf(file);
        if (st.state() == State.OUTDATED) {
            return upgrade(file, data, installerVersion);
        }
        if (st.state() == State.PATCHED) {
            lines.add("Already patched, nothing changed: " + file);
            return new Result(file, backup, rec, false, lines);
        }
        if (st.state() == State.PARTIAL) {
            throw new IOException("The program " + file + " is only partly patched. Restore the original or reinstall Prism, then patch again. "
                    + String.join("; ", st.details()));
        }
        if (st.state() == State.UNSUPPORTED) {
            throw new IOException(st.summary() + " (" + file + "). Found: " + String.join("; ", st.details()));
        }
        checkWritable(file);
        String origSha = sha256(data);
        boolean haveBackup = Files.exists(backup);
        boolean haveRecord = Files.exists(rec);
        if (haveBackup && !haveRecord) {
            throw new IOException("A backup file " + backup + " exists without its record " + rec + ". Move it away, then try again. Nothing was changed.");
        }
        if (haveBackup) {
            Map<String, Object> r = readRecord(rec);
            String recorded = Js.str(r, "originalSha256", true, rec.toString());
            if (!sha256(Files.readAllBytes(backup)).equals(recorded)) {
                throw new IOException("The backup " + backup + " does not match its record, it was changed. Nothing was changed.");
            }
        }
        List<Object> applied = new ArrayList<>();
        byte[] out = build(data, lines, applied);
        String patchedSha = sha256(out);
        boolean wroteBackup = false;
        try {
            if (!haveBackup || !sha256(Files.readAllBytes(backup)).equals(origSha)) {
                writeAtomic(backup, data, file);
                if (!sha256(Files.readAllBytes(backup)).equals(origSha)) {
                    throw new IOException("The backup " + backup + " could not be verified. Nothing was changed.");
                }
                wroteBackup = true;
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("formatVersion", 1L);
            r.put("patchSet", (long) PrismPatchSet.CURRENT);
            r.put("file", file.getFileName().toString());
            r.put("originalSha256", origSha);
            r.put("patchedSha256", patchedSha);
            r.put("installerVersion", installerVersion);
            r.put("time", Instant.now().toString());
            r.put("patches", applied);
            writeAtomic(rec, Js.write(r).getBytes(StandardCharsets.UTF_8), file);
            writeAtomic(file, out, file);
            if (!sha256(Files.readAllBytes(file)).equals(patchedSha)) {
                writeAtomic(file, data, file);
                throw new IOException("The patched file did not verify after writing, the original was put back.");
            }
        } catch (IOException e) {
            if (!haveRecord) {
                Files.deleteIfExists(rec);
            }
            if (wroteBackup && !haveBackup) {
                Files.deleteIfExists(backup);
            }
            throw friendly(file, e);
        }
        lines.add("Wrote patched program: " + file);
        lines.add("Wrote backup of the original: " + backup);
        lines.add("Wrote patch record: " + rec);
        return new Result(file, backup, rec, true, lines);
    }

    private static byte[] build(byte[] original, List<String> lines, List<Object> applied) throws IOException {
        // A Linux program gets Vellum added beside LiteLoader; elsewhere Vellum still takes LiteLoader's place.
        boolean elf = ElfFile.isElf(original);
        byte[] out = original.clone();
        for (PrismPatchSet.Target t : PrismPatchSet.standard()) {
            if (elf && !t.wide()) {
                continue;
            }
            List<Integer> pos = find(original, t.old());
            if (pos.size() != t.expected()) {
                lines.add("Skipped " + t.label() + ": found " + pos.size() + " of " + t.oldText() + ", expected " + t.expected());
                continue;
            }
            for (int p : pos) {
                byte[] pad = padded(t);
                System.arraycopy(pad, 0, out, p, pad.length);
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("label", t.label());
                a.put("old", t.oldText());
                a.put("new", t.newText());
                a.put("offset", (long) p);
                applied.add(a);
            }
            lines.add("Patched " + t.label() + ": " + t.oldText() + " to " + t.newText());
        }
        if (elf) {
            int at = out.length;
            out = PrismInject.apply(out);
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("label", "loader injection");
            a.put("offset", (long) at);
            applied.add(a);
            lines.add("Added Vellum as its own mod loader, next to the ones Prism has");
        }
        return out;
    }

    static Result upgrade(Path file, byte[] data, String installerVersion) throws IOException {
        Path backup = backupOf(file);
        Path rec = recordOf(file);
        if (!Files.isRegularFile(backup) || !Files.isRegularFile(rec)) {
            throw new IOException("The program " + file + " was patched by an older installer and its backup is missing, so it cannot be updated. "
                    + "Reinstall Prism, then patch again.");
        }
        Map<String, Object> r = readRecord(rec);
        String origSha = Js.str(r, "originalSha256", true, rec.toString());
        byte[] original = Files.readAllBytes(backup);
        if (!sha256(original).equals(origSha)) {
            throw new IOException("The backup " + backup + " does not match its record, it was changed. Nothing was changed.");
        }
        if (!sha256(data).equals(Js.str(r, "patchedSha256", true, rec.toString()))) {
            throw new IOException("The program " + file + " is not the version this installer patched, so it is not updated. Nothing was changed.");
        }
        checkWritable(file);
        List<String> lines = new ArrayList<>();
        List<Object> applied = new ArrayList<>();
        byte[] out = build(original, lines, applied);
        String patchedSha = sha256(out);
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("formatVersion", 1L);
        n.put("patchSet", (long) PrismPatchSet.CURRENT);
        n.put("file", file.getFileName().toString());
        n.put("originalSha256", origSha);
        n.put("patchedSha256", patchedSha);
        n.put("installerVersion", installerVersion);
        n.put("time", Instant.now().toString());
        n.put("patches", applied);
        try {
            writeAtomic(rec, Js.write(n).getBytes(StandardCharsets.UTF_8), file);
            writeAtomic(file, out, file);
            if (!sha256(Files.readAllBytes(file)).equals(patchedSha)) {
                writeAtomic(file, data, file);
                throw new IOException("The patched file did not verify after writing, the previous version was put back.");
            }
        } catch (IOException e) {
            throw friendly(file, e);
        }
        lines.add("Updated the older patch of " + file + " to the current patch set.");
        lines.add("Wrote patch record: " + rec);
        return new Result(file, backup, rec, true, lines);
    }

    public static Result restore(Path file) throws IOException {
        Path backup = backupOf(file);
        Path rec = recordOf(file);
        List<String> lines = new ArrayList<>();
        if (!Files.isRegularFile(rec) || !Files.isRegularFile(backup)) {
            throw new IOException("There is no backup to restore for " + file + ". Reinstall Prism if you need the original.");
        }
        Map<String, Object> r = readRecord(rec);
        String orig = Js.str(r, "originalSha256", true, rec.toString());
        String patched = Js.str(r, "patchedSha256", true, rec.toString());
        byte[] original = Files.readAllBytes(backup);
        if (!sha256(original).equals(orig)) {
            throw new IOException("The backup " + backup + " does not match its record, it was changed. Nothing was changed.");
        }
        String current = sha256(read(file));
        if (!current.equals(patched) && !current.equals(orig)) {
            throw new IOException("The program " + file + " is neither the patched nor the original version recorded (Prism may have been updated). "
                    + "Nothing was changed.");
        }
        checkWritable(file);
        try {
            if (current.equals(patched)) {
                writeAtomic(file, original, file);
                if (!sha256(Files.readAllBytes(file)).equals(orig)) {
                    throw new IOException("The restored file did not verify after writing.");
                }
                lines.add("Restored the original program: " + file);
            } else {
                lines.add("The program was already the original: " + file);
            }
            Files.deleteIfExists(backup);
            Files.deleteIfExists(rec);
        } catch (IOException e) {
            throw friendly(file, e);
        }
        lines.add("Removed the backup and the record.");
        return new Result(file, backup, rec, current.equals(patched), lines);
    }

    static Set<PosixFilePermission> permissions(Path file) throws IOException {
        return Files.getPosixFilePermissions(file);
    }

}
