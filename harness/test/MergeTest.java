public class MergeTest {
    static final String TARGET = """
            package demo;

            public class Target {
                private int secret = 42;
                private static String sstat = "s";
                private final int fixed = 3;
                int counter = 1;

                public Target() {
                }

                public Target(int n) {
                    secret = n;
                }

                public String name() {
                    return "target";
                }

                public String greet(String g) {
                    return g + name();
                }

                private String hidden(String a) {
                    return "hidden:" + a;
                }

                private static String shidden(int x) {
                    return "sh" + x;
                }
            }
            """;

    static final String SOFT = """
            package demo;

            public interface Soft {
                String hello();
            }
            """;

    static final String HEAD = """
            package demo;

            import org.spongepowered.asm.mixin.*;
            import org.spongepowered.asm.mixin.gen.*;

            """;

    static MixinTestSupport.Woven weave(String mixinSource) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.Soft", SOFT, "demo.M", HEAD + mixinSource), "demo.Target", "demo.M");
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("plain merge and shadows", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public abstract class M {
                        @Shadow private int secret;
                        @Shadow private static String sstat;
                        @Shadow abstract String hidden(String a);
                        @Shadow private static String shidden(int x) {
                            throw new AssertionError();
                        }
                        public String extraMethod(String s) {
                            return hidden(s) + secret + sstat + shidden(3);
                        }
                    }
                    """);
            Object t = w.newInstance(8);
            MixinTestSupport.eq("shadow fields and methods resolve to the target", "hidden:x8ssh3", w.call(t, "extraMethod", "x"));
            return null;
        });
        MixinTestSupport.run("shadow prefix", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public abstract class M {
                        @Shadow(prefix = "sh$") abstract String sh$hidden(String a);
                        public String viaPrefix() {
                            return sh$hidden("p");
                        }
                    }
                    """);
            MixinTestSupport.eq("prefixed shadow maps to the real name", "hidden:p", w.call(w.newInstance(), "viaPrefix"));
            return null;
        });
        MixinTestSupport.run("mutable removes final", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public abstract class M {
                        @Shadow @Mutable private int fixed;
                        public void change() {
                            fixed = 9;
                        }
                    }
                    """);
            Object t = w.newInstance();
            w.call(t, "change");
            MixinTestSupport.eq("final field written", 9, w.get(t, "fixed"));
            return null;
        });
        MixinTestSupport.run("unique renames on conflict", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public abstract class M {
                        @Unique public int counter = 100;
                        public int uniqueCounter() {
                            return counter;
                        }
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("mixin field renamed, initialised, and used", 100, w.call(t, "uniqueCounter"));
            MixinTestSupport.eq("target field untouched", 1, w.get(t, "counter"));
            return null;
        });
        MixinTestSupport.run("overwrite", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public abstract class M {
                        @Overwrite
                        public String name() {
                            return "overwritten";
                        }
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("body replaced", "overwritten", w.call(t, "name"));
            MixinTestSupport.eq("callers see the new body", "x" + "overwritten", w.call(t, "greet", "x"));
            return null;
        });
        MixinTestSupport.run("field initializers and static initializer", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public abstract class M {
                        @Unique private int extra = 7;
                        @Unique private static String tag = "t" + 1;
                        public int extraValue() {
                            return extra;
                        }
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("initialiser runs in the no-argument constructor", 7, w.call(t, "extraValue"));
            Object t2 = w.newInstance(5);
            MixinTestSupport.eq("initialiser runs in the other constructor", 7, w.call(t2, "extraValue"));
            MixinTestSupport.eq("static initialiser merged", "t1", w.get(null, "tag"));
            return null;
        });
        MixinTestSupport.run("mixin constructor ending in throw is not copied", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public abstract class M {
                        @Unique private int extra = 7;
                        private M() {
                            throw new AssertionError();
                        }
                        public int extraValue() {
                            return extra;
                        }
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("initializer applied, throw dropped", 7, w.call(t, "extraValue"));
            return null;
        });
        MixinTestSupport.run("soft interface", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    @Implements(@Interface(iface = Soft.class, prefix = "soft$"))
                    public abstract class M {
                        public String soft$hello() {
                            return "soft hello";
                        }
                    }
                    """);
            Object t = w.newInstance();
            Class<?> soft = Class.forName("demo.Soft", true, w.loader);
            MixinTestSupport.check("target implements the interface", soft.isInstance(t));
            MixinTestSupport.eq("prefixed method is the interface method", "soft hello", soft.getMethod("hello").invoke(t));
            return null;
        });
        MixinTestSupport.run("accessor and invoker", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public interface M {
                        @Accessor("secret")
                        int getSecret();

                        @Accessor("secret")
                        void setSecret(int v);

                        @Accessor("sstat")
                        static String getStat() {
                            throw new AssertionError();
                        }

                        @Invoker("hidden")
                        String callHidden(String a);

                        @Invoker("shidden")
                        static String callStatic(int x) {
                            throw new AssertionError();
                        }
                    }
                    """);
            Object t = w.newInstance(5);
            MixinTestSupport.eq("getter", 5, w.call(t, "getSecret"));
            w.call(t, "setSecret", 77);
            MixinTestSupport.eq("setter", 77, w.call(t, "getSecret"));
            MixinTestSupport.eq("static getter", "s", w.invokeStatic("getStat"));
            MixinTestSupport.eq("invoker", "hidden:z", w.call(t, "callHidden", "z"));
            MixinTestSupport.eq("static invoker", "sh9", w.invokeStatic("callStatic", 9));
            return null;
        });
        MixinTestSupport.run("conflicting member without annotation overwrites", () -> {
            var w = weave("""
                    @Mixin(Target.class)
                    public abstract class M {
                        public String name() {
                            return "clash";
                        }
                    }
                    """);
            MixinTestSupport.eq("replaced", "clash", w.call(w.newInstance(5), "name"));
            return null;
        });
        MixinTestSupport.run("missing shadow target is an error", () -> {
            boolean failed = false;
            try {
                weave("""
                        @Mixin(Target.class)
                        public abstract class M {
                            @Shadow private int doesNotExist;
                        }
                        """);
            } catch (Exception e) {
                failed = String.valueOf(e).contains("doesNotExist");
            }
            MixinTestSupport.check("missing shadow fails", failed);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
