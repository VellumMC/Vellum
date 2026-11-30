package vellum.deps;

import java.util.ArrayList;
import java.util.List;

public record Resolution(List<ModNode> order, List<Problem> problems, List<String> warnings, List<ModNode> skipped,
                         List<ModNode> dropped) {
    public boolean ok() {
        return problems.isEmpty();
    }

    public String message() {
        if (problems.isEmpty()) {
            return "";
        }
        List<Problem> direct = new ArrayList<>();
        List<Problem> cascade = new ArrayList<>();
        for (Problem p : problems) {
            (p.cascade() ? cascade : direct).add(p);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Mod loading failed, ").append(direct.size()).append(direct.size() == 1 ? " problem" : " problems")
                .append(" found:");
        for (Problem p : direct) {
            sb.append("\n  - ").append(p.text());
        }
        if (!cascade.isEmpty()) {
            sb.append("\nThese mods are also affected:");
            for (Problem p : cascade) {
                sb.append("\n  - ").append(p.text());
            }
        }
        return sb.toString();
    }

    public String warningText() {
        StringBuilder sb = new StringBuilder();
        for (String w : warnings) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append("  warning: ").append(w);
        }
        return sb.toString();
    }
}
