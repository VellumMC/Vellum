import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionComparisonOperator;
import net.fabricmc.loader.api.metadata.version.VersionInterval;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.fabricmc.loader.vellum.JSONParser;
import net.fabricmc.loader.vellum.StringVersion;

public class FabricApiTest {
    static Version v(String s) throws Exception {
        return Version.parse(s);
    }

    static boolean matches(String predicate, String version) throws Exception {
        return VersionPredicate.parse(predicate).test(v(version));
    }

    static boolean jsonFails(String text) {
        try {
            JSONParser.parse(text);
            return false;
        } catch (JSONParser.ParseException e) {
            return true;
        }
    }

    static int cmp(String a, String b) throws Exception {
        return Integer.signum(v(a).compareTo(v(b)));
    }

    static boolean threwParsing(String s) {
        try {
            Version.parse(s);
            return false;
        } catch (VersionParsingException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("json nesting", () -> {
            Map<String, Object> m = JSONParser.parseObject("{\"a\":{\"b\":[1,[2,{\"c\":null}]]}, \"d\": []}");
            var a = (Map<String, Object>) m.get("a");
            var b = (List<Object>) a.get("b");
            MixinTestSupport.eq("depth value", 1L, b.get(0));
            var inner = (List<Object>) b.get(1);
            MixinTestSupport.eq("inner number", 2L, inner.get(0));
            MixinTestSupport.check("null sentinel", ((Map<String, Object>) inner.get(1)).get("c") == JSONParser.NULL);
            MixinTestSupport.eq("empty array", List.of(), m.get("d"));
            MixinTestSupport.eq("key order", List.of("a", "d"), List.copyOf(m.keySet()));
            MixinTestSupport.eq("empty object", Map.of(), JSONParser.parse(" { } "));
            return null;
        });
        MixinTestSupport.run("json escapes", () -> {
            MixinTestSupport.eq("simple escapes", "a\"b\\c/d\b\f\n\r\t", JSONParser.parse("\"a\\\"b\\\\c\\/d\\b\\f\\n\\r\\t\""));
            MixinTestSupport.eq("unicode escape", "\u00e9", JSONParser.parse("\"\\u00e9\""));
            MixinTestSupport.eq("surrogate pair", "\uD83D\uDE00", JSONParser.parse("\"\\ud83d\\ude00\""));
            MixinTestSupport.eq("raw unicode", "h\u00e9llo \u65e5\u672c", JSONParser.parse("\"h\u00e9llo \u65e5\u672c\""));
            MixinTestSupport.eq("upper hex", "\u00AB", JSONParser.parse("\"\\u00AB\""));
            MixinTestSupport.check("bad escape", jsonFails("\"\\q\""));
            MixinTestSupport.check("short unicode", jsonFails("\"\\u12\""));
            MixinTestSupport.check("bad unicode digit", jsonFails("\"\\u12g4\""));
            MixinTestSupport.check("unterminated", jsonFails("\"abc"));
            return null;
        });
        MixinTestSupport.run("json numbers", () -> {
            MixinTestSupport.eq("zero", 0L, JSONParser.parse("0"));
            MixinTestSupport.eq("negative", -5L, JSONParser.parse("-5"));
            MixinTestSupport.eq("double", 1.5, JSONParser.parse("1.5"));
            MixinTestSupport.eq("exponent", 1000.0, JSONParser.parse("1e3"));
            MixinTestSupport.eq("negative exponent", 0.01, JSONParser.parse("1E-2"));
            MixinTestSupport.eq("signed exponent", 100.0, JSONParser.parse("1e+2"));
            MixinTestSupport.eq("long max", Long.MAX_VALUE, JSONParser.parse("9223372036854775807"));
            MixinTestSupport.eq("big", new BigDecimal("92233720368547758070"), JSONParser.parse("92233720368547758070"));
            for (String bad : List.of("01", "1.", "-", ".5", "+1", "1e", "--1", "0x10")) {
                MixinTestSupport.check("bad number " + bad, jsonFails(bad));
            }
            return null;
        });
        MixinTestSupport.run("json literals and structure errors", () -> {
            MixinTestSupport.eq("true", true, JSONParser.parse("true"));
            MixinTestSupport.eq("false", false, JSONParser.parse("false"));
            MixinTestSupport.check("null", JSONParser.parse("null") == JSONParser.NULL);
            for (String bad : List.of("tru", "[1,]", "{\"a\":1,}", "{\"a\" 1}", "{a:1}", "[1 2]", "{\"a\":1} x", "", "[", "{\"a\":",
                    "/* open")) {
                MixinTestSupport.check("bad json " + bad, jsonFails(bad));
            }
            MixinTestSupport.eq("comments", List.of(1L, 2L), JSONParser.parse("// c\n[1, /* x */ 2] // t"));
            MixinTestSupport.eq("bom", Map.of("a", 1L), JSONParser.parse("\uFEFF{\"a\":1}"));
            MixinTestSupport.eq("duplicate key last wins", 2L, JSONParser.parseObject("{\"a\":1,\"a\":2}").get("a"));
            MixinTestSupport.check("deep nesting rejected", jsonFails("[".repeat(2000)));
            try {
                JSONParser.parseObject("[1]");
                MixinTestSupport.check("parseObject on array throws", false);
            } catch (JSONParser.ParseException e) {
                MixinTestSupport.check("parseObject on array throws", true);
            }
            return null;
        });
        MixinTestSupport.run("semver parse", () -> {
            Version a = v("1.2.3");
            MixinTestSupport.check("semantic type", a instanceof SemanticVersion);
            var s = (SemanticVersion) a;
            MixinTestSupport.eq("component count", 3, s.getVersionComponentCount());
            MixinTestSupport.eq("component 1", 2, s.getVersionComponent(1));
            MixinTestSupport.eq("missing component is zero", 0, s.getVersionComponent(7));
            MixinTestSupport.eq("friendly", "1.2.3", a.getFriendlyString());
            MixinTestSupport.check("no prerelease", s.getPrereleaseKey().isEmpty());
            var pre = (SemanticVersion) v("26.1-snapshot-3+build.7");
            MixinTestSupport.eq("prerelease", "snapshot-3", pre.getPrereleaseKey().orElse(null));
            MixinTestSupport.eq("build", "build.7", pre.getBuildKey().orElse(null));
            MixinTestSupport.eq("friendly round trip", "26.1-snapshot-3+build.7", pre.getFriendlyString());
            MixinTestSupport.eq("single component", 25, ((SemanticVersion) v("25")).getVersionComponent(0));
            MixinTestSupport.eq("long form", 5, ((SemanticVersion) v("1.2.3.4.5")).getVersionComponentCount());
            MixinTestSupport.eq("semantic parse method", "0.19.5", SemanticVersion.parse("0.19.5").getFriendlyString());
            MixinTestSupport.eq("wildcard constant", Integer.MIN_VALUE, SemanticVersion.COMPONENT_WILDCARD);
            return null;
        });
        MixinTestSupport.run("version string fallback", () -> {
            for (String text : List.of("24w14a", "v1.2", "1.2.", "1..2", "1.2.x", "a.b", "1.0-", "1.0+", "1.-1", "1.0-a_b")) {
                Version x = v(text);
                MixinTestSupport.check("string version " + text, x instanceof StringVersion && !(x instanceof SemanticVersion));
                MixinTestSupport.eq("friendly " + text, text, x.getFriendlyString());
            }
            MixinTestSupport.check("empty rejected", threwParsing(""));
            MixinTestSupport.check("null rejected", threwParsing(null));
            try {
                SemanticVersion.parse("24w14a");
                MixinTestSupport.check("SemanticVersion.parse rejects strings", false);
            } catch (VersionParsingException e) {
                MixinTestSupport.check("SemanticVersion.parse rejects strings", true);
            }
            MixinTestSupport.check("overflow falls back", v("99999999999.1") instanceof StringVersion);
            return null;
        });
        MixinTestSupport.run("version compare", () -> {
            MixinTestSupport.eq("trailing zeros equal", 0, cmp("1.2", "1.2.0"));
            MixinTestSupport.eq("numeric not lexical", 1, cmp("1.10", "1.9"));
            MixinTestSupport.eq("less", -1, cmp("1.2.3", "1.2.4"));
            MixinTestSupport.eq("major", 1, cmp("2", "1.99.99"));
            List<String> order = List.of("1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta", "1.0.0-beta.2",
                    "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0");
            for (int i = 0; i + 1 < order.size(); i++) {
                MixinTestSupport.eq(order.get(i) + " < " + order.get(i + 1), -1, cmp(order.get(i), order.get(i + 1)));
                MixinTestSupport.eq(order.get(i + 1) + " > " + order.get(i), 1, cmp(order.get(i + 1), order.get(i)));
            }
            MixinTestSupport.eq("prerelease below release", -1, cmp("26.1-snapshot-3", "26.1"));
            MixinTestSupport.eq("build ignored", 0, cmp("1.0.0+a", "1.0.0+b"));
            MixinTestSupport.eq("build ignored vs none", 0, cmp("1.0.0+a", "1.0.0"));
            MixinTestSupport.eq("leading zero numeric identifiers", 0, cmp("1.0.0-a.01", "1.0.0-a.1"));
            MixinTestSupport.eq("string compare", -1, cmp("24w13a", "24w14a"));
            MixinTestSupport.eq("string vs semantic uses text", Integer.signum("abc".compareTo("1.0")), cmp("abc", "1.0"));
            MixinTestSupport.check("equals", v("1.2").equals(v("1.2.0")));
            MixinTestSupport.eq("hash", v("1.2").hashCode(), v("1.2.0").hashCode());
            MixinTestSupport.check("prerelease not equal", !v("1.2-a").equals(v("1.2")));
            MixinTestSupport.check("string equals", v("abc").equals(v("abc")) && !v("abc").equals(v("abd")));
            MixinTestSupport.eq("semantic overload", 1, ((SemanticVersion) v("2.0")).compareTo((SemanticVersion) v("1.0")));
            return null;
        });
        MixinTestSupport.run("predicates basic", () -> {
            MixinTestSupport.check(">=0.16 on 0.16.0", matches(">=0.16", "0.16.0"));
            MixinTestSupport.check(">=0.16 on 0.19.5", matches(">=0.16", "0.19.5"));
            MixinTestSupport.check(">=0.16 on 0.15.9", !matches(">=0.16", "0.15.9"));
            MixinTestSupport.check("star", matches("*", "anything") && matches("*", "3.4"));
            MixinTestSupport.check("blank is any", matches("", "1") && matches("  ", "1"));
            MixinTestSupport.check("greater", matches(">1", "1.0.1") && !matches(">1", "1.0.0"));
            MixinTestSupport.check("less", matches("<2", "1.9.9") && !matches("<2", "2.0.0"));
            MixinTestSupport.check("less equal", matches("<=2", "2.0") && !matches("<=2", "2.0.1"));
            MixinTestSupport.check("equal explicit", matches("=1.0", "1.0.0") && !matches("=1.0", "1.0.1"));
            MixinTestSupport.check("equal implicit", matches("1.0", "1.0.0") && !matches("1.0", "1.1"));
            MixinTestSupport.check("range", matches(">=1 <2", "1.5") && !matches(">=1 <2", "2") && !matches(">=1 <2", "0.9"));
            MixinTestSupport.check("spaced operators", matches(">= 1 < 2", "1.5") && !matches(">= 1 < 2", "2.1"));
            MixinTestSupport.check("mc range", matches(">=26.1 <27", "26.1.2") && !matches(">=26.1 <27", "27")
                    && !matches(">=26.1 <27", "26.0.9"));
            MixinTestSupport.check("snapshot below range", !matches(">=26.1 <27", "26.1-snapshot-3"));
            MixinTestSupport.check("java", matches(">=25", "25.0.1") && !matches(">=25", "21.0.4"));
            MixinTestSupport.check("string equality", matches("abc", "abc") && !matches("abc", "abd"));
            MixinTestSupport.check("string vs semantic", !matches("1.0", "abc"));
            return null;
        });
        MixinTestSupport.run("predicates tilde caret wildcard", () -> {
            MixinTestSupport.check("tilde minor", matches("~1.2", "1.2.5") && matches("~1.2", "1.2.0") && !matches("~1.2", "1.3.0")
                    && !matches("~1.2", "1.1.9"));
            MixinTestSupport.check("tilde patch", matches("~1.2.3", "1.2.9") && !matches("~1.2.3", "1.2.2")
                    && !matches("~1.2.3", "1.3"));
            MixinTestSupport.check("tilde major", matches("~1", "1.9") && !matches("~1", "2.0"));
            MixinTestSupport.check("caret", matches("^1.2.3", "1.9.0") && !matches("^1.2.3", "2.0.0") && !matches("^1.2.3", "1.2.2"));
            MixinTestSupport.check("wildcard minor", matches("1.2.x", "1.2.0") && matches("1.2.x", "1.2.9")
                    && !matches("1.2.x", "1.3") && !matches("1.2.x", "1.1.9"));
            MixinTestSupport.check("wildcard star and capital", matches("1.2.*", "1.2.4") && matches("1.X", "1.7")
                    && !matches("1.X", "2.0"));
            MixinTestSupport.check("greater wildcard", matches(">1.2.x", "1.3.0") && !matches(">1.2.x", "1.2.9"));
            MixinTestSupport.check("less wildcard", matches("<1.2.x", "1.1.9") && !matches("<1.2.x", "1.2.0"));
            MixinTestSupport.check("geq wildcard", matches(">=1.2.x", "1.2.0") && !matches(">=1.2.x", "1.1.9"));
            return null;
        });
        MixinTestSupport.run("predicates structure and errors", () -> {
            var p = VersionPredicate.parse(">=1 <2");
            MixinTestSupport.eq("term count", 2, p.getTerms().size());
            var first = p.getTerms().iterator().next();
            MixinTestSupport.eq("term operator", VersionComparisonOperator.GREATER_EQUAL, first.getOperator());
            MixinTestSupport.eq("term version", "1", first.getReferenceVersion().getFriendlyString());
            MixinTestSupport.eq("star has no terms", 0, VersionPredicate.parse("*").getTerms().size());
            MixinTestSupport.eq("to string", ">=1 <2", p.toString());
            MixinTestSupport.eq("collection parse", 2, VersionPredicate.parse(List.of(">=1", "<0.5")).size());
            for (String bad : List.of(">=", "<", ">= <", "~")) {
                try {
                    VersionPredicate.parse(bad);
                    MixinTestSupport.check("bad predicate " + bad, false);
                } catch (VersionParsingException e) {
                    MixinTestSupport.check("bad predicate " + bad, true);
                }
            }
            MixinTestSupport.eq("serialized", ">=", VersionComparisonOperator.GREATER_EQUAL.getSerialized());
            MixinTestSupport.check("operator test on versions", VersionComparisonOperator.LESS.test(v("1.0"), v("2.0"))
                    && !VersionComparisonOperator.LESS.test(v("2.0"), v("2.0")));
            MixinTestSupport.check("operator test on strings", VersionComparisonOperator.EQUAL.test(v("abc"), v("abc")));
            MixinTestSupport.eq("operator count", 7, VersionComparisonOperator.values().length);
            return null;
        });
        MixinTestSupport.run("intervals", () -> {
            VersionInterval range = VersionPredicate.parse(">=1 <2").getInterval();
            MixinTestSupport.eq("min", "1", range.getMin().getFriendlyString());
            MixinTestSupport.check("min inclusive", range.isMinInclusive());
            MixinTestSupport.eq("max", "2", range.getMax().getFriendlyString());
            MixinTestSupport.check("max exclusive", !range.isMaxInclusive());
            MixinTestSupport.check("semantic", range.isSemantic());
            var star = VersionPredicate.parse("*").getInterval();
            MixinTestSupport.check("star is infinite", star == VersionInterval.INFINITE);
            MixinTestSupport.check("infinite unbounded", star.getMin() == null && star.getMax() == null);
            var wild = VersionPredicate.parse("1.2.x").getInterval();
            MixinTestSupport.eq("wildcard min", "1.2.0", wild.getMin().getFriendlyString());
            MixinTestSupport.eq("wildcard max", "1.3", wild.getMax().getFriendlyString());
            MixinTestSupport.check("wildcard max exclusive", !wild.isMaxInclusive());
            MixinTestSupport.check("empty intersection is null", VersionPredicate.parse(">=2 <1").getInterval() == null);
            var point = VersionPredicate.parse("=1.5").getInterval();
            MixinTestSupport.check("point interval", point.isMinInclusive() && point.isMaxInclusive());
            var tilde = VersionPredicate.parse("~1.2.3").getInterval();
            MixinTestSupport.eq("tilde max", "1.3", tilde.getMax().getFriendlyString());
            var exact = VersionPredicate.parse("abc").getInterval();
            MixinTestSupport.check("string interval is not semantic", !exact.isSemantic());

            VersionInterval a = VersionPredicate.parse(">=1 <2").getInterval();
            VersionInterval b = VersionPredicate.parse(">=2 <3").getInterval();
            VersionInterval c = VersionPredicate.parse(">=5").getInterval();
            MixinTestSupport.check("touching exclusive and inclusive and is null", a.and(b) == null);
            var inter = VersionInterval.and(VersionPredicate.parse(">=1.5").getInterval(), VersionPredicate.parse("<3").getInterval());
            MixinTestSupport.eq("and min", "1.5", inter.getMin().getFriendlyString());
            MixinTestSupport.eq("and max", "3", inter.getMax().getFriendlyString());
            var merged = a.or(List.of(b));
            MixinTestSupport.eq("or merges touching", 1, merged.size());
            MixinTestSupport.eq("or merged max", "3", merged.get(0).getMax().getFriendlyString());
            var split = a.or(List.of(c));
            MixinTestSupport.eq("or keeps disjoint", 2, split.size());
            MixinTestSupport.eq("or sorted", "1", split.get(0).getMin().getFriendlyString());
            var neg = a.not();
            MixinTestSupport.eq("not size", 2, neg.size());
            MixinTestSupport.check("not lower side", neg.get(0).getMin() == null && !neg.get(0).isMaxInclusive()
                    && neg.get(0).getMax().getFriendlyString().equals("1"));
            MixinTestSupport.check("not upper side", neg.get(1).getMax() == null && neg.get(1).isMinInclusive()
                    && neg.get(1).getMin().getFriendlyString().equals("2"));
            MixinTestSupport.eq("not infinite", 0, VersionInterval.INFINITE.not().size());
            var notAll = VersionInterval.not(List.of(a, c));
            MixinTestSupport.eq("not collection size", 2, notAll.size());
            MixinTestSupport.eq("not collection gap min", "2", notAll.get(1).getMin().getFriendlyString());
            MixinTestSupport.eq("not collection gap max", "5", notAll.get(1).getMax().getFriendlyString());
            MixinTestSupport.eq("not empty collection", 1, VersionInterval.not(List.<VersionInterval>of()).size());
            var andLists = VersionInterval.and(List.of(a, c), List.of(VersionPredicate.parse(">=1.5 <6").getInterval()));
            MixinTestSupport.eq("and lists", 2, andLists.size());
            MixinTestSupport.eq("interval equality", a, VersionPredicate.parse(">=1.0.0 <2").getInterval());
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
