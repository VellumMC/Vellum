package vellum.deps;

public record Problem(Kind kind, ModNode mod, String target, String text, boolean cascade) {
    public enum Kind {
        MISSING, VERSION, BREAKS, CONFLICTS, DUPLICATE, CYCLE
    }
}
