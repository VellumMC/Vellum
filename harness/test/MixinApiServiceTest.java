import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.ErrorHandlers;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler;
import org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler.ErrorAction;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.injection.selectors.ITargetSelectorDynamic;
import org.spongepowered.asm.mixin.injection.selectors.TargetSelector;
import org.spongepowered.asm.mixin.transformer.Config;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.ITargetClassContext;
import org.spongepowered.asm.service.IGlobalPropertyService;
import org.spongepowered.asm.service.IPropertyKey;
import org.spongepowered.asm.service.MixinService;

public class MixinApiServiceTest {
    public static class Warner implements IMixinErrorHandler {
        static final List<String> seen = new java.util.ArrayList<>();

        @Override
        public ErrorAction onPrepareError(IMixinConfig config, Throwable th, IMixinInfo mixin, ErrorAction action) {
            seen.add("prepare:" + config.getName());
            return ErrorAction.WARN;
        }

        @Override
        public ErrorAction onApplyError(String targetClassName, Throwable th, IMixinInfo mixin, ErrorAction action) {
            seen.add("apply:" + targetClassName + ":" + action);
            return ErrorAction.WARN;
        }
    }

    public static class Silent implements IMixinErrorHandler {
        @Override
        public ErrorAction onPrepareError(IMixinConfig config, Throwable th, IMixinInfo mixin, ErrorAction action) {
            return null;
        }

        @Override
        public ErrorAction onApplyError(String targetClassName, Throwable th, IMixinInfo mixin, ErrorAction action) {
            Warner.seen.add("silent:" + action);
            return null;
        }
    }

    enum Mode {
        ALPHA,
        BETA
    }

    public static class NotAHandler {
    }

    public static class Marker implements ITargetSelectorDynamic {
        public ITargetSelectorDynamic next() {
            return null;
        }

        public ITargetSelectorDynamic configure(Configure request, String... args) {
            return this;
        }

        public ITargetSelectorDynamic validate() {
            return this;
        }

        public ITargetSelectorDynamic attach(org.spongepowered.asm.mixin.injection.selectors.ISelectorContext context) {
            return this;
        }

        public int getMinMatchCount() {
            return 0;
        }

        public int getMaxMatchCount() {
            return 1;
        }

        public <T> org.spongepowered.asm.mixin.injection.selectors.MatchResult match(
                org.spongepowered.asm.mixin.injection.selectors.ElementNode<T> node) {
            return org.spongepowered.asm.mixin.injection.selectors.MatchResult.NONE;
        }
    }

    static IExtension extension(List<String> log, boolean active) {
        return new IExtension() {
            @Override
            public boolean checkActive(MixinEnvironment environment) {
                return active;
            }

            @Override
            public void preApply(ITargetClassContext context) {
                log.add("pre:" + context.getClassNode().name);
            }

            @Override
            public void postApply(ITargetClassContext context) {
                log.add("post:" + context.getClassNode().name);
            }

            @Override
            public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
                log.add("export:" + name + ":" + force);
            }
        };
    }

    static IExtension inactive(List<String> log) {
        return new IExtension() {
            @Override
            public boolean checkActive(MixinEnvironment environment) {
                return false;
            }

            @Override
            public void preApply(ITargetClassContext context) {
                log.add("wrong");
            }

            @Override
            public void postApply(ITargetClassContext context) {
                log.add("wrong");
            }

            @Override
            public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
                log.add("wrong");
            }
        };
    }

    public static void main(String[] args) {
        MixinTestSupport.run("property service round trip", () -> {
            MixinService.reset();
            IGlobalPropertyService props = MixinService.getGlobalPropertyService();
            MixinTestSupport.check("same instance", props == MixinService.getGlobalPropertyService());
            IPropertyKey key = props.resolveKey("mixin.test.key");
            MixinTestSupport.check("unset is null", props.getProperty(key) == null);
            MixinTestSupport.eq("unset default", "dflt", props.getProperty(key, "dflt"));
            MixinTestSupport.eq("unset string default", "sd", props.getPropertyString(key, "sd"));
            props.setProperty(key, 42);
            MixinTestSupport.eq("get", 42, props.<Integer>getProperty(key));
            MixinTestSupport.eq("get ignores default", 42, props.getProperty(key, 7));
            MixinTestSupport.eq("string form", "42", props.getPropertyString(key, "sd"));
            IPropertyKey again = props.resolveKey("mixin.test.key");
            MixinTestSupport.check("distinct key objects", again != key);
            MixinTestSupport.eq("same name shares value", 42, props.<Integer>getProperty(again));
            MixinTestSupport.check("other name is separate", props.getProperty(props.resolveKey("mixin.other")) == null);
            props.setProperty(again, null);
            MixinTestSupport.check("null removes", props.getProperty(key) == null);
            props.setProperty(key, "x");
            MixinService.reset();
            MixinTestSupport.check("reset clears", props.getProperty(key) == null);
            boolean foreign = false;
            try {
                props.getProperty(new IPropertyKey() {
                });
            } catch (IllegalArgumentException ex) {
                foreign = true;
            }
            MixinTestSupport.check("foreign key rejected", foreign);
            return null;
        });

        MixinTestSupport.run("mixin service additions", () -> {
            MixinTestSupport.eq("name", "Vellum", MixinService.getService().getName());
            MixinTestSupport.check("valid", MixinService.getService().isValid());
            MixinTestSupport.check("resource stream", MixinService.getService().getResourceAsStream("MixinTestSupport.class") != null);
            MixinTestSupport.check("missing resource", MixinService.getService().getResourceAsStream("no/such.file") == null);
            MixinTestSupport.eq("logger id", "abc", MixinService.getService().getLogger("abc").getId());
            MixinService.getService().getLogger("abc").debug("fine {} {}", 1, "two");
            MixinService.boot();
            return null;
        });

        MixinTestSupport.run("environment", () -> {
            MixinEnvironment env = MixinEnvironment.getCurrentEnvironment();
            MixinTestSupport.eq("current phase", MixinEnvironment.Phase.DEFAULT, env.getPhase());
            MixinTestSupport.check("default env is current", env == MixinEnvironment.getDefaultEnvironment());
            MixinTestSupport.check("phase env", MixinEnvironment.getEnvironment(MixinEnvironment.Phase.INIT).getPhase() == MixinEnvironment.Phase.INIT);
            MixinTestSupport.eq("phase name", "PREINIT", MixinEnvironment.Phase.PREINIT.toString());
            MixinTestSupport.check("phase by name", MixinEnvironment.Phase.forName("INIT") == MixinEnvironment.Phase.INIT);
            MixinTestSupport.check("unknown phase", MixinEnvironment.Phase.forName("LATE") == null);
            MixinTestSupport.eq("side without loader", MixinEnvironment.Side.UNKNOWN, env.getSide());
            env.setSide(MixinEnvironment.Side.CLIENT);
            MixinTestSupport.eq("side set once", MixinEnvironment.Side.CLIENT, env.getSide());
            env.setSide(MixinEnvironment.Side.SERVER);
            MixinTestSupport.eq("side not replaced", MixinEnvironment.Side.CLIENT, env.getSide());
            MixinTestSupport.check("version", env.getVersion().startsWith("0.8"));
            MixinEnvironment.Option opt = MixinEnvironment.Option.DEBUG_VERBOSE;
            MixinTestSupport.check("option default off", !env.getOption(opt));
            env.setOption(opt, true);
            MixinTestSupport.check("option set", env.getOption(opt));
            env.setOption(opt, false);
            System.setProperty("mixin.env.shiftByViolation", "error");
            MixinTestSupport.eq("enum option default when invalid", Mode.ALPHA,
                    env.getOption(MixinEnvironment.Option.SHIFT_BY_VIOLATION_BEHAVIOUR, Mode.ALPHA));
            System.setProperty("mixin.env.shiftByViolation", "beta");
            MixinTestSupport.eq("enum option from property", Mode.BETA,
                    env.getOption(MixinEnvironment.Option.SHIFT_BY_VIOLATION_BEHAVIOUR, Mode.ALPHA));
            System.setProperty("mixin.env.shiftByViolation", "error");
            MixinTestSupport.eq("string option", "error", env.getOptionValue(MixinEnvironment.Option.SHIFT_BY_VIOLATION_BEHAVIOUR));
            System.clearProperty("mixin.env.shiftByViolation");
            MixinTestSupport.eq("string option default", "warn", env.getOptionValue(MixinEnvironment.Option.SHIFT_BY_VIOLATION_BEHAVIOUR));
            MixinTestSupport.eq("property name", "mixin.debug.verify", propertyOf(MixinEnvironment.Option.DEBUG_VERIFY));
            MixinTestSupport.eq("nested property name", "mixin.debug.export.decompile.async",
                    propertyOf(MixinEnvironment.Option.DEBUG_EXPORT_DECOMPILE_THREADED));
            env.audit();
            return null;
        });

        MixinTestSupport.run("option inheritance", () -> {
            System.setProperty("mixin.debug", "true");
            try {
                MixinTestSupport.eq("child follows parent", "true", booleanOf(MixinEnvironment.Option.DEBUG_VERIFY));
                MixinTestSupport.eq("independent ignores parent", "false", booleanOf(MixinEnvironment.Option.DEBUG_STRICT));
                System.setProperty("mixin.debug.export.decompile", "false");
                MixinTestSupport.eq("override wins", "false", booleanOf(MixinEnvironment.Option.DEBUG_EXPORT_DECOMPILE));
                System.clearProperty("mixin.debug.export.decompile");
                MixinTestSupport.eq("env family never inherits", "false", booleanOf(MixinEnvironment.Option.DISABLE_REFMAP));
            } finally {
                System.clearProperty("mixin.debug");
            }
            return null;
        });

        MixinTestSupport.run("error handlers", () -> {
            Mixins.reset();
            Warner.seen.clear();
            MixinTestSupport.eq("none registered", Set.of(), Mixins.getErrorHandlerClasses());
            ClassLoader loader = MixinApiServiceTest.class.getClassLoader();
            MixinTestSupport.eq("no handlers keeps action", ErrorAction.ERROR,
                    ErrorHandlers.onApplyError(loader, "demo.T", new RuntimeException(), null, ErrorAction.ERROR));
            Mixins.registerErrorHandlerClass("MixinApiServiceTest$Warner");
            Mixins.registerErrorHandlerClass("MixinApiServiceTest$Warner");
            Mixins.registerErrorHandlerClass(null);
            MixinTestSupport.eq("registered once", Set.of("MixinApiServiceTest$Warner"), Mixins.getErrorHandlerClasses());
            MixinTestSupport.eq("environment sees them", Mixins.getErrorHandlerClasses(),
                    MixinEnvironment.getCurrentEnvironment().getErrorHandlerClasses());
            MixinTestSupport.eq("handler overrides", ErrorAction.WARN,
                    ErrorHandlers.onApplyError(loader, "demo.T", new RuntimeException(), null, ErrorAction.ERROR));
            MixinTestSupport.eq("handler saw action", List.of("apply:demo.T:ERROR"), Warner.seen);
            Mixins.registerErrorHandlerClass("MixinApiServiceTest$Silent");
            Mixins.registerErrorHandlerClass("MixinApiServiceTest$Missing");
            Mixins.registerErrorHandlerClass("MixinApiServiceTest$NotAHandler");
            Warner.seen.clear();
            MixinTestSupport.eq("null answer keeps earlier", ErrorAction.WARN,
                    ErrorHandlers.onApplyError(loader, "demo.U", new RuntimeException(), null, ErrorAction.ERROR));
            MixinTestSupport.eq("chain order and tolerance", List.of("apply:demo.U:ERROR", "silent:WARN"), Warner.seen);
            IMixinConfig config = Config.create("demo.mixins.json", MixinEnvironment.getDefaultEnvironment()).getConfig();
            MixinTestSupport.eq("prepare error", ErrorAction.WARN,
                    ErrorHandlers.onPrepareError(loader, config, new RuntimeException(), null, ErrorAction.NONE));
            MixinTestSupport.eq("config seen", "prepare:demo.mixins.json", Warner.seen.get(Warner.seen.size() - 1));
            MixinTestSupport.eq("log level", org.spongepowered.asm.logging.Level.FATAL, ErrorAction.ERROR.logLevel);
            Mixins.reset();
            MixinTestSupport.eq("reset", Set.of(), Mixins.getErrorHandlerClasses());
            return null;
        });

        MixinTestSupport.run("configs", () -> {
            Mixins.reset();
            Mixins.addConfiguration("a.mixins.json");
            Mixins.addConfigurations("b.mixins.json", "a.mixins.json");
            MixinTestSupport.eq("names in order, once", List.of("a.mixins.json", "b.mixins.json"), Mixins.getConfigNames());
            MixinTestSupport.eq("environment lists them", List.of("a.mixins.json", "b.mixins.json"),
                    MixinEnvironment.getDefaultEnvironment().getMixinConfigs());
            MixinTestSupport.eq("config objects", 2, Mixins.getConfigs().size());
            Config a = Mixins.getConfigs().iterator().next();
            MixinTestSupport.eq("config name", "a.mixins.json", a.getName());
            MixinTestSupport.eq("inner name", "a.mixins.json", a.getConfig().getName());
            MixinTestSupport.eq("priority", IMixinConfig.DEFAULT_PRIORITY, a.getConfig().getPriority());
            MixinTestSupport.check("same object for same name", a == Config.create("a.mixins.json", MixinEnvironment.getDefaultEnvironment()));
            a.getConfig().decorate("k", "v");
            MixinTestSupport.eq("decoration", "v", a.getConfig().<String>getDecoration("k"));
            MixinTestSupport.check("has decoration", a.getConfig().hasDecoration("k"));
            boolean dup = false;
            try {
                a.getConfig().decorate("k", "w");
            } catch (IllegalArgumentException ex) {
                dup = true;
            }
            MixinTestSupport.check("duplicate decoration rejected", dup);
            MixinEnvironment.getDefaultEnvironment().addConfiguration("c.mixins.json");
            MixinTestSupport.eq("env add", 3, Mixins.getConfigNames().size());
            Mixins.reset();
            MixinTestSupport.eq("reset configs", 0, Mixins.getConfigNames().size());
            MixinTestSupport.check("reset decorations", !Config.create("a.mixins.json", MixinEnvironment.getDefaultEnvironment())
                    .getConfig().hasDecoration("k"));
            Mixins.reset();
            return null;
        });

        MixinTestSupport.run("global mixin list by reflection", () -> {
            Mixins.reset();
            Class<?> type = Class.forName("org.spongepowered.asm.mixin.transformer.MixinConfig");
            Field field = type.getDeclaredField("globalMixinList");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Set<String> list = (Set<String>) field.get(null);
            MixinTestSupport.check("not listed", !Config.isMixinListed("net.fabricmc.fabric.mixin.X"));
            MixinTestSupport.check("add reports new", list.add("net.fabricmc.fabric.mixin.X"));
            MixinTestSupport.check("listed", Config.isMixinListed("net.fabricmc.fabric.mixin.X"));
            MixinTestSupport.check("other not listed", !Config.isMixinListed("net.fabricmc.fabric.mixin.Y"));
            MixinTestSupport.check("claim of listed fails", !Config.claimMixin("net.fabricmc.fabric.mixin.X"));
            MixinTestSupport.check("claim of new succeeds", Config.claimMixin("demo.Mixin"));
            MixinTestSupport.check("second claim fails", !Config.claimMixin("demo.Mixin"));
            MixinTestSupport.check("claim lists", list.contains("demo.Mixin"));
            Mixins.reset();
            MixinTestSupport.check("reset empties the same set", list.isEmpty() && !Config.isMixinListed("net.fabricmc.fabric.mixin.X"));
            return null;
        });

        MixinTestSupport.run("config data", () -> {
            org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin plugin = new org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin() {
                public void onLoad(String p) {
                }

                public String getRefMapperConfig() {
                    return null;
                }

                public boolean shouldApplyMixin(String a, String b) {
                    return true;
                }

                public void acceptTargets(Set<String> a, Set<String> b) {
                }

                public List<String> getMixins() {
                    return null;
                }

                public void preApply(String a, ClassNode b, String c, IMixinInfo d) {
                }

                public void postApply(String a, ClassNode b, String c, IMixinInfo d) {
                }
            };
            IMixinConfig data = new org.spongepowered.asm.mixin.transformer.ConfigData("m.json", MixinEnvironment.getDefaultEnvironment(), null,
                    "demo.mixin", 500, false, plugin, Set.of("a.B"));
            MixinTestSupport.eq("name", "m.json", data.getName());
            MixinTestSupport.eq("package", "demo.mixin", data.getMixinPackage());
            MixinTestSupport.eq("priority", 500, data.getPriority());
            MixinTestSupport.check("required", !data.isRequired());
            MixinTestSupport.check("plugin", data.getPlugin() == plugin);
            MixinTestSupport.eq("targets", Set.of("a.B"), data.getTargets());
            MixinTestSupport.check("no source id", data.getCleanSourceId() == null);
            return null;
        });

        MixinTestSupport.run("transformer and extensions", () -> {
            Object active = MixinEnvironment.getDefaultEnvironment().getActiveTransformer();
            MixinTestSupport.check("is a transformer", active instanceof IMixinTransformer);
            IMixinTransformer transformer = (IMixinTransformer) active;
            MixinTestSupport.check("registry is not Extensions", !(transformer.getExtensions() instanceof Extensions));
            MixinTestSupport.eq("registry empty", 0, transformer.getExtensions().getExtensions().size());
            MixinTestSupport.eq("registry active empty", 0, transformer.getExtensions().getActiveExtensions().size());
            boolean unsupported = false;
            try {
                transformer.transformClass(MixinEnvironment.getDefaultEnvironment(), "a.B", new byte[0]);
            } catch (UnsupportedOperationException ex) {
                unsupported = true;
            }
            MixinTestSupport.check("transform unsupported", unsupported);
            List<String> log = new java.util.ArrayList<>();
            Extensions ext = new Extensions();
            IExtension on = extension(log, true);
            ext.add(on);
            ext.add(inactive(log));
            MixinTestSupport.eq("registered", 2, ext.getExtensions().size());
            MixinTestSupport.eq("none active before select", 0, ext.getActiveExtensions().size());
            ext.select(MixinEnvironment.getDefaultEnvironment());
            MixinTestSupport.eq("one active", 1, ext.getActiveExtensions().size());
            ClassNode node = new ClassNode();
            node.name = "demo/T";
            ITargetClassContext context = () -> node;
            ext.preApply(context);
            ext.postApply(context);
            ext.export(MixinEnvironment.getDefaultEnvironment(), "demo.T", true, node);
            MixinTestSupport.eq("dispatch to active only", List.of("pre:demo/T", "post:demo/T", "export:demo.T:true"), log);
            MixinTestSupport.check("lookup by class", ext.getExtension(on.getClass()) == on);
            return null;
        });

        MixinTestSupport.run("dynamic selector registration", () -> {
            Mixins.reset();
            TargetSelector.register(Marker.class, "MixinSquared");
            MixinTestSupport.eq("namespace stored lower case, class by name", "MixinApiServiceTest$Marker",
                    TargetSelector.getRegisteredNames().get("mixinsquared"));
            TargetSelector.register(Marker.class, "MixinSquared");
            boolean conflict = false;
            try {
                TargetSelector.register(ITargetSelectorDynamic.class.asSubclass(ITargetSelectorDynamic.class), "mixinsquared");
            } catch (IllegalArgumentException ex) {
                conflict = true;
            }
            MixinTestSupport.check("other class in same namespace rejected", conflict);
            boolean empty = false;
            try {
                TargetSelector.register(Marker.class, "");
            } catch (IllegalArgumentException ex) {
                empty = true;
            }
            MixinTestSupport.check("empty namespace rejected", empty);
            Mixins.reset();
            MixinTestSupport.eq("reset selectors", 0, TargetSelector.getRegisteredNames().size());
            return null;
        });

        System.exit(MixinTestSupport.finish());
    }

    static String propertyOf(MixinEnvironment.Option option) throws Exception {
        Field f = MixinEnvironment.Option.class.getDeclaredField("property");
        f.setAccessible(true);
        return (String) f.get(option);
    }

    static String booleanOf(MixinEnvironment.Option option) throws Exception {
        java.lang.reflect.Method m = MixinEnvironment.Option.class.getDeclaredMethod("getBooleanValue");
        m.setAccessible(true);
        return String.valueOf(m.invoke(option));
    }
}
