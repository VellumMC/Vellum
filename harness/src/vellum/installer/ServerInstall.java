package vellum.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Set;
import java.nio.file.attribute.PosixFilePermission;

public final class ServerInstall {
    public static final String EULA_URL = "https://www.minecraft.net/en-us/eula";
    public static final String COMMAND = "java -Xmx2G -jar vellum-server.jar --nogui";

    private ServerInstall() {
    }

    public static boolean hasOfficialJar(Path dir) {
        return Files.isRegularFile(dir.resolve("server.jar"));
    }

    private static void create(Report report, Path file, String what, byte[] data, boolean executable) throws IOException {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            report.skipped(file.getFileName() + " already exists, left as it is: " + file);
            return;
        }
        Fs.write(file, data);
        if (executable) {
            try {
                Files.setPosixFilePermissions(file, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_EXECUTE,
                        PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_EXECUTE));
            } catch (UnsupportedOperationException ignored) {
            }
        }
        report.wrote(file, what);
    }

    public static Report install(Hosts hosts, String userAgent, Pick pick, String mc, Path dir, boolean downloadServer,
            boolean acceptEula, Progress progress) throws IOException {
        if (!pick.minecraft().contains(mc)) {
            throw new IllegalArgumentException("Vellum " + pick.version() + " supports Minecraft " + String.join(", ", pick.minecraft())
                    + ", not " + mc + ".");
        }
        if (downloadServer && !acceptEula) {
            throw new IllegalArgumentException("The Minecraft server can only be downloaded after you agree to the Minecraft EULA ("
                    + EULA_URL + ").");
        }
        Report report = new Report();
        Files.createDirectories(dir);
        Path jar = dir.resolve("vellum-server.jar");
        if (Fs.sameContent(jar, pick.server().artifact().sha256())) {
            report.skipped("vellum-server.jar is already this version: " + jar);
        } else {
            boolean replaced = Files.exists(jar);
            pick.server().writeTo(jar, hosts, userAgent, (m, f) -> progress.update(m, 0.4 * f));
            report.wrote(jar, replaced ? "vellum-server.jar (replaced the older one)" : "vellum-server.jar");
        }
        create(report, dir.resolve("start.sh"), "start script",
                ("#!/bin/sh\ncd \"$(dirname \"$0\")\"\nexec " + COMMAND + "\n").getBytes(StandardCharsets.UTF_8), true);
        create(report, dir.resolve("start.bat"), "start script",
                ("@echo off\r\ncd /d \"%~dp0\"\r\n" + COMMAND + "\r\npause\r\n").getBytes(StandardCharsets.UTF_8), false);

        Path official = dir.resolve("server.jar");
        if (Files.exists(official, LinkOption.NOFOLLOW_LINKS)) {
            report.skipped("server.jar already exists, left as it is: " + official);
        } else if (downloadServer) {
            progress.update("Looking up the Minecraft server", 0.45);
            MojangServer.download(hosts, userAgent, mc, official, (m, f) -> progress.update(m, 0.45 + 0.5 * f));
            report.wrote(official, "Minecraft " + mc + " server.jar from Mojang");
        } else {
            report.note("No server.jar (the official Minecraft server) is in " + dir + ". Put the Minecraft " + mc
                    + " server.jar there, or run the installer again with the download option and the EULA ticked.");
        }

        Path eula = dir.resolve("eula.txt");
        if (acceptEula) {
            create(report, eula, "eula.txt (you agreed to the EULA)",
                    ("#By changing the setting below to TRUE you are indicating your agreement to the Minecraft EULA (" + EULA_URL
                            + ").\neula=true\n").getBytes(StandardCharsets.UTF_8), false);
        } else if (Files.exists(eula)) {
            report.skipped("eula.txt already exists, left as it is: " + eula);
        } else {
            report.note("eula.txt was not written. Read " + EULA_URL + " and set eula=true yourself, or tick the box and install again.");
        }
        if (Files.exists(dir.resolve("server.properties"))) {
            report.skipped("server.properties already exists, left as it is: " + dir.resolve("server.properties"));
        }
        progress.update("Done", 1.0);
        return report;
    }

}
