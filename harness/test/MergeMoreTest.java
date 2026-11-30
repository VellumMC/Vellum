public class MergeMoreTest {
    static final String BASE = """
            package demo;

            public class Base {
                public String who() {
                    return "base";
                }
            }
            """;

    static final String TARGET = """
            package demo;

            public class Target extends Base {
                private int secret = 42;
                boolean flag = true;
                int other = 7;

                public Target() {
                }

                public Target(int n) {
                    secret = n;
                }

                public String name() {
                    return "target";
                }

                public int getOther() {
                    return 70;
                }

                private String hidden(String a) {
                    return "hidden:" + a;
                }

                public String who() {
                    return "target>" + super.who();
                }

                public static class Inner {
                    private int v = 3;

                    int get() {
                        return v;
                    }
                }
            }
            """;

    static final String HEAD = """
            package demo;

            import org.spongepowered.asm.mixin.*;
            import org.spongepowered.asm.mixin.gen.*;

            """;

    static MixinTestSupport.Woven weave(String targetClass, String mixinSource) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Base", BASE, "demo.Target", TARGET, "demo.M", HEAD + mixinSource), targetClass, "demo.M");
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("accessor names are inferred", () -> {
            var w = weave("demo.Target", """
                    @Mixin(Target.class)
                    public interface M {
                        @Accessor
                        int getSecret();

                        @Accessor
                        void setSecret(int v);

                        @Accessor
                        boolean isFlag();

                        @Invoker
                        String callHidden(String a);

                        @Invoker
                        String invokeHidden(String a);
                    }
                    """);
            Object t = w.newInstance(4);
            MixinTestSupport.eq("getFoo", 4, w.call(t, "getSecret"));
            w.call(t, "setSecret", 11);
            MixinTestSupport.eq("setFoo", 11, w.call(t, "getSecret"));
            MixinTestSupport.eq("isFoo", true, w.call(t, "isFlag"));
            MixinTestSupport.eq("callFoo", "hidden:a", w.call(t, "callHidden", "a"));
            MixinTestSupport.eq("invokeFoo", "hidden:b", w.call(t, "invokeHidden", "b"));
            return null;
        });
        MixinTestSupport.run("constructor invoker", () -> {
            var w = weave("demo.Target", """
                    @Mixin(Target.class)
                    public interface M {
                        @Invoker("<init>")
                        static Target create(int n) {
                            throw new AssertionError();
                        }

                        @Accessor("secret")
                        int secretOf();
                    }
                    """);
            Object made = w.invokeStatic("create", 13);
            MixinTestSupport.eq("factory builds an instance", 13, w.call(made, "secretOf"));
            return null;
        });
        MixinTestSupport.run("interface mixin default method", () -> {
            var w = weave("demo.Target", """
                    @Mixin(Target.class)
                    public interface M {
                        default String hi() {
                            return "hi";
                        }
                    }
                    """);
            MixinTestSupport.eq("default method available on the target", "hi", w.target.getMethod("hi").invoke(w.newInstance()));
            return null;
        });
        MixinTestSupport.run("intrinsic", () -> {
            var w = weave("demo.Target", """
                    @Mixin(Target.class)
                    public abstract class M {
                        @Intrinsic
                        public String name() {
                            return "intrinsic";
                        }
                    }
                    """);
            MixinTestSupport.eq("existing method wins without displace", "target", w.call(w.newInstance(), "name"));
            return null;
        });
        MixinTestSupport.run("intrinsic displace", () -> {
            var w = weave("demo.Target", """
                    @Mixin(Target.class)
                    public abstract class M {
                        @Intrinsic(displace = true)
                        public String name() {
                            return "displacing";
                        }
                    }
                    """);
            MixinTestSupport.eq("mixin method replaces with displace", "displacing", w.call(w.newInstance(), "name"));
            return null;
        });
        MixinTestSupport.run("inner class target", () -> {
            var w = weave("demo.Target$Inner", """
                    @Mixin(targets = "demo.Target$Inner")
                    public abstract class M {
                        @Shadow
                        abstract int get();

                        public int doubled() {
                            return get() * 2;
                        }
                    }
                    """);
            Object inner = w.newInstance();
            MixinTestSupport.eq("private nested class merged", 6, w.call(inner, "doubled"));
            return null;
        });
        MixinTestSupport.run("super call in a mixin", () -> {
            var w = weave("demo.Target", """
                    @Mixin(Target.class)
                    public abstract class M extends Base {
                        public String viaSuper() {
                            return super.who() + "!";
                        }
                    }
                    """);
            MixinTestSupport.eq("super goes to the target's superclass", "base!", w.call(w.newInstance(), "viaSuper"));
            return null;
        });
        MixinTestSupport.run("accessor matching an existing target method", () -> {
            var w = weave("demo.Target", """
                    @Mixin(Target.class)
                    public interface M {
                        @Accessor("other")
                        int getOther();
                    }
                    """);
            MixinTestSupport.eq("existing method kept", 70, w.call(w.newInstance(), "getOther"));
            return null;
        });
        MixinTestSupport.run("interface mixin extending its own target", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources(
                    "demo.Thing", "package demo;\npublic interface Thing {\n    default String name() {\n        return \"thing\";\n    }\n}\n",
                    "demo.Extra", "package demo;\npublic interface Extra {\n    default String extra() {\n        return \"extra\";\n    }\n}\n",
                    "demo.M", HEAD + "@Mixin(Thing.class)\npublic interface M extends Thing, Extra {\n}\n"), "demo.Thing", "demo.M");
            Class<?> extra = Class.forName("demo.Extra", true, w.loader);
            MixinTestSupport.check("target gains the other super interface", extra.isAssignableFrom(w.target));
            MixinTestSupport.check("target does not inherit from itself", !w.target.isAssignableFrom(w.target.getSuperclass() == null ? Object.class : w.target.getSuperclass()));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
