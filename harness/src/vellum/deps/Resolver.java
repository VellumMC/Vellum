package vellum.deps;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

public final class Resolver {
    private static final Comparator<ModNode> BY_ID = Comparator.comparing((ModNode n) -> n.id)
            .thenComparing(n -> String.valueOf(n.label));

    private final String side;
    private final List<Problem> problems = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final List<ModNode> skipped = new ArrayList<>();
    private final List<ModNode> dropped = new ArrayList<>();
    private final Map<String, ModNode> skippedById = new HashMap<>();
    private final Set<ModNode> alive = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<String> droppedIds = new HashSet<>();
    private Map<String, List<ModNode>> providers = new HashMap<>();

    private Resolver(String side) {
        this.side = side;
    }

    public static Resolution resolve(List<ModNode> mods, String side, List<ModNode> builtins) {
        return new Resolver(side).run(mods, builtins);
    }

    private Resolution run(List<ModNode> mods, List<ModNode> builtins) {
        List<ModNode> candidates = new ArrayList<>();
        for (ModNode n : mods) {
            if (n.environment.equals("*") || n.environment.equals(side)) {
                candidates.add(n);
            } else {
                skipped.add(n);
                skippedById.putIfAbsent(n.id, n);
                for (String p : n.provides) {
                    skippedById.putIfAbsent(p, n);
                }
            }
        }
        dedupe(candidates, builtins);
        index();
        prune();
        List<ModNode> order = order();
        return new Resolution(order, List.copyOf(problems), List.copyOf(warnings), List.copyOf(skipped),
                List.copyOf(dropped));
    }

    private void dedupe(List<ModNode> candidates, List<ModNode> builtins) {
        Map<String, List<ModNode>> groups = new LinkedHashMap<>();
        for (ModNode b : builtins) {
            groups.computeIfAbsent(b.id, k -> new ArrayList<>()).add(b);
        }
        for (ModNode n : candidates) {
            groups.computeIfAbsent(n.id, k -> new ArrayList<>()).add(n);
        }
        for (List<ModNode> g : groups.values()) {
            if (g.size() == 1) {
                alive.add(g.get(0));
                continue;
            }
            ModNode builtin = g.get(0).builtin ? g.get(0) : null;
            List<ModNode> top = new ArrayList<>();
            List<ModNode> inner = new ArrayList<>();
            for (ModNode n : g) {
                if (!n.builtin) {
                    (n.nested() ? inner : top).add(n);
                }
            }
            if (builtin != null) {
                alive.add(builtin);
                for (ModNode n : top) {
                    duplicate(builtin, n);
                }
                dropped.addAll(inner);
                continue;
            }
            if (top.size() > 1) {
                alive.add(top.get(0));
                for (int i = 1; i < top.size(); i++) {
                    duplicate(top.get(0), top.get(i));
                }
                dropped.addAll(inner);
            } else if (top.size() == 1) {
                alive.add(top.get(0));
                dropped.addAll(inner);
            } else {
                ModNode best = inner.get(0);
                for (ModNode n : inner) {
                    if (n.version.compareTo(best.version) > 0) {
                        best = n;
                    }
                }
                alive.add(best);
                for (ModNode n : inner) {
                    if (n != best) {
                        dropped.add(n);
                    }
                }
            }
        }
    }

    private void duplicate(ModNode kept, ModNode extra) {
        String first = kept.builtin ? kept.id + " " + kept.version.getFriendlyString() + " (built in)" : kept.describe();
        problems.add(new Problem(Problem.Kind.DUPLICATE, extra, extra.id, "Mod id " + extra.id + " is provided twice: "
                + first + " and " + extra.describe(), false));
        dropped.add(extra);
    }

    private void index() {
        Map<String, List<ModNode>> map = new HashMap<>();
        List<ModNode> sorted = new ArrayList<>(alive);
        sorted.sort(BY_ID);
        for (ModNode n : sorted) {
            map.computeIfAbsent(n.id, k -> new ArrayList<>()).add(n);
        }
        for (ModNode n : sorted) {
            for (String p : n.provides) {
                List<ModNode> l = map.computeIfAbsent(p, k -> new ArrayList<>());
                if (!l.contains(n)) {
                    l.add(n);
                }
            }
        }
        providers = map;
    }

    private List<ModNode> providersOf(String id) {
        return providers.getOrDefault(id, List.of());
    }

    private static String found(ModNode p, String asked) {
        String s = p.version.getFriendlyString();
        if (p.builtin) {
            return s + " (built in)";
        }
        String via = p.id.equals(asked) ? "" : "provided by " + p.id + ", ";
        return s + " (" + via + p.label + ")";
    }

    private void prune() {
        boolean first = true;
        while (true) {
            List<ModNode> bad = new ArrayList<>();
            List<ModNode> sorted = new ArrayList<>();
            for (ModNode n : alive) {
                if (!n.builtin) {
                    sorted.add(n);
                }
            }
            sorted.sort(BY_ID);
            for (ModNode n : sorted) {
                if (check(n, first)) {
                    bad.add(n);
                }
            }
            if (bad.isEmpty()) {
                return;
            }
            for (ModNode n : bad) {
                alive.remove(n);
                dropped.add(n);
                droppedIds.add(n.id);
                droppedIds.addAll(n.provides);
            }
            index();
            first = false;
        }
    }

    private boolean check(ModNode n, boolean direct) {
        boolean bad = false;
        for (ModNode.Req r : n.depends) {
            String reason = unmet(r);
            if (reason != null && lenient(r)) {
                if (direct) {
                    warnings.add(n.describe() + " needs " + r.id() + " " + r.describe() + ", but " + reason);
                }
            } else if (reason != null) {
                bad = true;
                boolean gone = !direct && droppedIds.contains(r.id()) && providersOf(r.id()).isEmpty();
                String text = n.describe() + " needs " + r.id() + " " + r.describe() + ", but "
                        + (gone ? r.id() + " is not loaded because it has problems of its own" : reason);
                problems.add(new Problem(kindOf(reason), n, r.id(), text, !direct));
            }
        }
        for (ModNode.Req r : n.breaks) {
            bad |= incompatible(n, r, Problem.Kind.BREAKS, "breaks", direct);
        }
        for (ModNode.Req r : n.conflicts) {
            bad |= incompatible(n, r, Problem.Kind.CONFLICTS, "conflicts with", direct);
        }
        if (direct) {
            soft(n, n.recommends, "recommends");
            soft(n, n.suggests, "suggests");
        }
        return bad;
    }

    private boolean lenient(ModNode.Req r) {
        List<ModNode> ps = providersOf(r.id());
        for (ModNode p : ps) {
            if (!p.lenient) {
                return false;
            }
        }
        return !ps.isEmpty();
    }

    private static Problem.Kind kindOf(String reason) {
        return reason.startsWith("found") ? Problem.Kind.VERSION : Problem.Kind.MISSING;
    }

    private String unmet(ModNode.Req r) {
        List<ModNode> ps = providersOf(r.id());
        for (ModNode p : ps) {
            if (r.matches(p.version)) {
                return null;
            }
        }
        if (ps.isEmpty()) {
            ModNode s = skippedById.get(r.id());
            if (s != null) {
                return "it is not installed (" + s.describe() + " is " + s.environment + " only and was skipped on the "
                        + side + ")";
            }
            return "it is not installed";
        }
        return "found " + found(ps.get(0), r.id());
    }

    private boolean incompatible(ModNode n, ModNode.Req r, Problem.Kind kind, String verb, boolean direct) {
        boolean bad = false;
        for (ModNode p : providersOf(r.id())) {
            if (p != n && r.matches(p.version)) {
                bad = true;
                String text = n.describe() + " " + verb + " " + r.id() + " " + r.describe() + ", but "
                        + r.id() + " " + found(p, r.id()) + " is installed";
                problems.add(new Problem(kind, n, r.id(), text, !direct));
                break;
            }
        }
        return bad;
    }

    private void soft(ModNode n, List<ModNode.Req> reqs, String verb) {
        for (ModNode.Req r : reqs) {
            String reason = unmet(r);
            if (reason != null) {
                warnings.add(n.describe() + " " + verb + " " + r.id() + " " + r.describe() + ", but " + reason);
            }
        }
    }

    private List<ModNode> edges(ModNode n) {
        List<ModNode> out = new ArrayList<>();
        for (ModNode.Req r : n.depends) {
            for (ModNode p : providersOf(r.id())) {
                if (r.matches(p.version)) {
                    if (!p.builtin && !out.contains(p)) {
                        out.add(p);
                    }
                    break;
                }
            }
        }
        return out;
    }

    private List<ModNode> order() {
        List<ModNode> nodes = new ArrayList<>();
        for (ModNode n : alive) {
            if (!n.builtin) {
                nodes.add(n);
            }
        }
        Map<ModNode, List<ModNode>> deps = new IdentityHashMap<>();
        Map<ModNode, List<ModNode>> users = new IdentityHashMap<>();
        Map<ModNode, Integer> waiting = new IdentityHashMap<>();
        for (ModNode n : nodes) {
            List<ModNode> e = edges(n);
            deps.put(n, e);
            waiting.put(n, e.size());
            for (ModNode d : e) {
                users.computeIfAbsent(d, k -> new ArrayList<>()).add(n);
            }
        }
        PriorityQueue<ModNode> ready = new PriorityQueue<>(BY_ID);
        for (ModNode n : nodes) {
            if (waiting.get(n) == 0) {
                ready.add(n);
            }
        }
        List<ModNode> out = new ArrayList<>();
        while (!ready.isEmpty()) {
            ModNode n = ready.poll();
            out.add(n);
            for (ModNode u : users.getOrDefault(n, List.of())) {
                int w = waiting.merge(u, -1, Integer::sum);
                if (w == 0) {
                    ready.add(u);
                }
            }
        }
        if (out.size() == nodes.size()) {
            return out;
        }
        Set<ModNode> done = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        done.addAll(out);
        List<ModNode> stuck = new ArrayList<>();
        for (ModNode n : nodes) {
            if (!done.contains(n)) {
                stuck.add(n);
            }
        }
        stuck.sort(BY_ID);
        Set<ModNode> inCycle = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (List<ModNode> scc : components(stuck, deps)) {
            boolean self = scc.size() == 1 && deps.get(scc.get(0)).contains(scc.get(0));
            if (scc.size() > 1 || self) {
                inCycle.addAll(scc);
                reportCycle(scc, deps);
            }
        }
        for (ModNode n : stuck) {
            dropped.add(n);
            if (!inCycle.contains(n)) {
                List<String> cause = new ArrayList<>();
                for (ModNode d : deps.get(n)) {
                    if (!done.contains(d)) {
                        cause.add(d.id);
                    }
                }
                problems.add(new Problem(Problem.Kind.CYCLE, n, n.id, n.describe()
                        + " is not loaded because it needs " + String.join(", ", cause) + " which cannot be loaded", true));
            }
        }
        return out;
    }

    private void reportCycle(List<ModNode> scc, Map<ModNode, List<ModNode>> deps) {
        Set<ModNode> members = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        members.addAll(scc);
        ModNode start = scc.get(0);
        Map<ModNode, ModNode> prev = new IdentityHashMap<>();
        ArrayDeque<ModNode> q = new ArrayDeque<>();
        q.add(start);
        ModNode closing = null;
        while (!q.isEmpty() && closing == null) {
            ModNode n = q.poll();
            for (ModNode d : deps.get(n)) {
                if (!members.contains(d)) {
                    continue;
                }
                if (d == start) {
                    closing = n;
                    break;
                }
                if (!prev.containsKey(d)) {
                    prev.put(d, n);
                    q.add(d);
                }
            }
        }
        List<ModNode> path = new ArrayList<>();
        for (ModNode n = closing; n != null && n != start; n = prev.get(n)) {
            path.add(0, n);
        }
        path.add(0, start);
        StringBuilder ids = new StringBuilder();
        StringBuilder jars = new StringBuilder();
        for (ModNode n : path) {
            ids.append(n.id).append(" -> ");
            if (jars.length() > 0) {
                jars.append(", ");
            }
            jars.append(n.describe());
        }
        ids.append(start.id);
        problems.add(new Problem(Problem.Kind.CYCLE, start, start.id, "Dependency cycle: " + ids + " (" + jars + ")",
                false));
    }

    private List<List<ModNode>> components(List<ModNode> nodes, Map<ModNode, List<ModNode>> deps) {
        Map<ModNode, Integer> index = new IdentityHashMap<>();
        Map<ModNode, Integer> low = new IdentityHashMap<>();
        Set<ModNode> onStack = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        Set<ModNode> member = new LinkedHashSet<>(nodes);
        ArrayDeque<ModNode> stack = new ArrayDeque<>();
        List<List<ModNode>> out = new ArrayList<>();
        int[] counter = {0};
        for (ModNode n : nodes) {
            if (!index.containsKey(n)) {
                connect(n, deps, member, index, low, onStack, stack, out, counter);
            }
        }
        return out;
    }

    private void connect(ModNode n, Map<ModNode, List<ModNode>> deps, Set<ModNode> member, Map<ModNode, Integer> index,
                         Map<ModNode, Integer> low, Set<ModNode> onStack, ArrayDeque<ModNode> stack,
                         List<List<ModNode>> out, int[] counter) {
        index.put(n, counter[0]);
        low.put(n, counter[0]);
        counter[0]++;
        stack.push(n);
        onStack.add(n);
        for (ModNode d : deps.get(n)) {
            if (!member.contains(d)) {
                continue;
            }
            if (!index.containsKey(d)) {
                connect(d, deps, member, index, low, onStack, stack, out, counter);
                low.put(n, Math.min(low.get(n), low.get(d)));
            } else if (onStack.contains(d)) {
                low.put(n, Math.min(low.get(n), index.get(d)));
            }
        }
        if (low.get(n).equals(index.get(n))) {
            List<ModNode> scc = new ArrayList<>();
            ModNode m;
            do {
                m = stack.pop();
                onStack.remove(m);
                scc.add(m);
            } while (m != n);
            scc.sort(BY_ID);
            out.add(scc);
        }
    }
}
