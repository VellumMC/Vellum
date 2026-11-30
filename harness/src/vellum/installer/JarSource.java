package vellum.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.function.Supplier;

public interface JarSource {
    Artifact artifact();

    boolean bundled();

    void writeTo(Path dest, Hosts hosts, String userAgent, Progress progress) throws IOException;

    static JarSource remote(Artifact artifact) {
        return new JarSource() {
            public Artifact artifact() {
                return artifact;
            }

            public boolean bundled() {
                return false;
            }

            public void writeTo(Path dest, Hosts hosts, String userAgent, Progress progress) throws IOException {
                Download.file(hosts, Hosts.Kind.VELLUM, artifact.url(), dest, Download.Expect.of(artifact), artifact.name(), userAgent,
                        progress);
            }
        };
    }

    static JarSource embedded(Artifact artifact, Supplier<InputStream> data) {
        return new JarSource() {
            public Artifact artifact() {
                return artifact;
            }

            public boolean bundled() {
                return true;
            }

            public void writeTo(Path dest, Hosts hosts, String userAgent, Progress progress) throws IOException {
                try (InputStream in = data.get()) {
                    if (in == null) {
                        throw new IOException("bundled " + artifact.name() + " is missing from the installer");
                    }
                    Download.stream(in, dest, Download.Expect.of(artifact), artifact.name(), progress);
                }
            }
        };
    }
}
