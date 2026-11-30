package vellum.installer;

public interface Progress {
    Progress NONE = (m, f) -> {
    };

    void update(String message, double fraction);
}
