package org.spongepowered.asm.mixin;

import java.util.List;
import java.util.Set;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.transformer.VellumTransformer;

public final class MixinEnvironment {
    public static final class Phase {
        static final Phase NOT_INITIALISED = new Phase(-1, "NOT_INITIALISED");
        public static final Phase PREINIT = new Phase(0, "PREINIT");
        public static final Phase INIT = new Phase(1, "INIT");
        public static final Phase DEFAULT = new Phase(2, "DEFAULT");

        private static final List<Phase> PHASES = List.of(PREINIT, INIT, DEFAULT);

        final int ordinal;
        final String name;

        private Phase(int ordinal, String name) {
            this.ordinal = ordinal;
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }

        public static Phase forName(String name) {
            for (Phase phase : PHASES) {
                if (phase.name.equals(name)) {
                    return phase;
                }
            }
            return null;
        }

        MixinEnvironment getEnvironment() {
            return ordinal < 0 ? null : MixinEnvironment.getEnvironment(this);
        }
    }

    public enum Side {
        UNKNOWN,
        CLIENT,
        SERVER
    }

    public enum Option {
        DEBUG_ALL("debug"),
        DEBUG_EXPORT(DEBUG_ALL, "export"),
        DEBUG_EXPORT_FILTER(DEBUG_EXPORT, "filter", false),
        DEBUG_EXPORT_DECOMPILE(DEBUG_EXPORT, Inherit.ALLOW_OVERRIDE, "decompile"),
        DEBUG_EXPORT_DECOMPILE_THREADED(DEBUG_EXPORT_DECOMPILE, Inherit.ALLOW_OVERRIDE, "async"),
        DEBUG_EXPORT_DECOMPILE_MERGESIGNATURES(DEBUG_EXPORT_DECOMPILE, Inherit.ALLOW_OVERRIDE, "mergeGenericSignatures"),
        DEBUG_VERIFY(DEBUG_ALL, "verify"),
        DEBUG_VERBOSE(DEBUG_ALL, "verbose"),
        DEBUG_INJECTORS(DEBUG_ALL, "countInjections"),
        DEBUG_STRICT(DEBUG_ALL, Inherit.INDEPENDENT, "strict"),
        DEBUG_UNIQUE(DEBUG_STRICT, "unique"),
        DEBUG_TARGETS(DEBUG_STRICT, "targets"),
        DEBUG_PROFILER(DEBUG_ALL, Inherit.ALLOW_OVERRIDE, "profiler"),
        DUMP_TARGET_ON_FAILURE("dumpTargetOnFailure"),
        CHECK_ALL("checks"),
        CHECK_IMPLEMENTS(CHECK_ALL, "interfaces"),
        CHECK_IMPLEMENTS_STRICT(CHECK_IMPLEMENTS, Inherit.ALLOW_OVERRIDE, "strict"),
        IGNORE_CONSTRAINTS("ignoreConstraints"),
        HOT_SWAP("hotSwap"),
        ENVIRONMENT(Inherit.ALWAYS_FALSE, "env"),
        OBFUSCATION_TYPE(ENVIRONMENT, Inherit.ALWAYS_FALSE, "obf"),
        DISABLE_REFMAP(ENVIRONMENT, Inherit.INDEPENDENT, "disableRefMap"),
        REFMAP_REMAP(ENVIRONMENT, Inherit.INDEPENDENT, "remapRefMap"),
        REFMAP_REMAP_RESOURCE(ENVIRONMENT, Inherit.ALWAYS_FALSE, "refMapRemappingFile", ""),
        REFMAP_REMAP_SOURCE_ENV(ENVIRONMENT, Inherit.ALWAYS_FALSE, "refMapRemappingEnv", "searge"),
        REFMAP_REMAP_ALLOW_PERMISSIVE(ENVIRONMENT, Inherit.INDEPENDENT, "allowPermissiveMatch", true, "true"),
        IGNORE_REQUIRED(ENVIRONMENT, Inherit.INDEPENDENT, "ignoreRequired"),
        DEFAULT_COMPATIBILITY_LEVEL(ENVIRONMENT, Inherit.INDEPENDENT, "compatLevel"),
        SHIFT_BY_VIOLATION_BEHAVIOUR(ENVIRONMENT, Inherit.INDEPENDENT, "shiftByViolation", "warn"),
        INITIALISER_INJECTION_MODE("initialiserInjectionMode", "default"),
        TUNABLE("tunable"),
        CLASSREADER_EXPAND_FRAMES("classReaderExpandFrames");

        enum Inherit {
            INHERIT,
            ALLOW_OVERRIDE,
            INDEPENDENT,
            ALWAYS_FALSE
        }

        final Option parent;
        final Inherit inheritance;
        final String property;
        final String defaultValue;
        final boolean isFlag;
        final int depth;

        Option(String property) {
            this(null, property, true);
        }

        Option(Inherit inheritance, String property) {
            this(null, inheritance, property, true);
        }

        Option(String property, String defaultValue) {
            this(null, Inherit.INDEPENDENT, property, false, defaultValue);
        }

        Option(Option parent, String property) {
            this(parent, Inherit.INHERIT, property, true);
        }

        Option(Option parent, String property, boolean flag) {
            this(parent, Inherit.INHERIT, property, flag, null);
        }

        Option(Option parent, Inherit inheritance, String property) {
            this(parent, inheritance, property, true);
        }

        Option(Option parent, Inherit inheritance, String property, boolean flag) {
            this(parent, inheritance, property, flag, null);
        }

        Option(Option parent, Inherit inheritance, String property, String defaultValue) {
            this(parent, inheritance, property, false, defaultValue);
        }

        Option(Option parent, Inherit inheritance, String property, boolean flag, String defaultValue) {
            this.parent = parent;
            this.inheritance = inheritance;
            this.property = (parent != null ? parent.property : "mixin") + "." + property;
            this.defaultValue = defaultValue;
            this.isFlag = flag;
            int depth = 0;
            for (; parent != null; parent = parent.parent) {
                depth++;
            }
            this.depth = depth;
        }

        @Override
        public String toString() {
            return isFlag ? String.valueOf(getBooleanValue()) : getStringValue();
        }

        boolean getBooleanValue() {
            boolean own = isFlag ? Boolean.parseBoolean(System.getProperty(property, defaultValue)) : false;
            if (parent == null || inheritance == Inherit.INDEPENDENT) {
                return own;
            }
            if (inheritance == Inherit.ALWAYS_FALSE) {
                return false;
            }
            if (inheritance == Inherit.ALLOW_OVERRIDE && System.getProperty(property) != null) {
                return own;
            }
            return own || parent.getBooleanValue();
        }

        String getStringValue() {
            return System.getProperty(property, defaultValue);
        }

        <E extends Enum<E>> E getEnumValue(E defaultValue) {
            String value = System.getProperty(property, defaultValue.name());
            try {
                return Enum.valueOf(defaultValue.getDeclaringClass(), value.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return defaultValue;
            }
        }
    }

    private static final String VERSION = "0.8.7";
    private static final MixinEnvironment[] ENVIRONMENTS = new MixinEnvironment[3];

    private static volatile Phase currentPhase = Phase.NOT_INITIALISED;

    private final Phase phase;
    private final boolean[] options = new boolean[Option.values().length];
    private volatile Side side;

    private MixinEnvironment(Phase phase) {
        this.phase = phase;
        for (Option option : Option.values()) {
            options[option.ordinal()] = option.getBooleanValue();
        }
    }

    public Phase getPhase() {
        return phase;
    }

    public List<String> getMixinConfigs() {
        return List.copyOf(Mixins.getConfigNames());
    }

    public MixinEnvironment addConfiguration(String config) {
        Mixins.addConfiguration(config);
        return this;
    }

    public Set<String> getErrorHandlerClasses() {
        return Mixins.getErrorHandlerClasses();
    }

    public Object getActiveTransformer() {
        return VellumTransformer.INSTANCE;
    }

    public MixinEnvironment setSide(Side side) {
        if (side != null && side != Side.UNKNOWN && this.side == null) {
            this.side = side;
        }
        return this;
    }

    public Side getSide() {
        Side set = side;
        return set != null ? set : detectSide();
    }

    public String getVersion() {
        return VERSION;
    }

    public boolean getOption(Option option) {
        return options[option.ordinal()];
    }

    public void setOption(Option option, boolean value) {
        options[option.ordinal()] = value;
    }

    public String getOptionValue(Option option) {
        return option.getStringValue();
    }

    public <E extends Enum<E>> E getOption(Option option, E defaultValue) {
        return option.getEnumValue(defaultValue);
    }

    public void audit() {
    }

    @Override
    public String toString() {
        return String.format("%s[%s]", getClass().getSimpleName(), phase);
    }

    public static Side detectSide() {
        try {
            EnvType type = FabricLoader.getInstance().getEnvironmentType();
            return type == EnvType.CLIENT ? Side.CLIENT : type == EnvType.SERVER ? Side.SERVER : Side.UNKNOWN;
        } catch (RuntimeException ex) {
            return Side.UNKNOWN;
        }
    }

    public static synchronized void init(Phase phase) {
        if (currentPhase == Phase.NOT_INITIALISED) {
            currentPhase = phase;
        } else if (phase.ordinal > currentPhase.ordinal) {
            currentPhase = phase;
        }
    }

    public static synchronized MixinEnvironment getEnvironment(Phase phase) {
        if (phase == null || phase.ordinal < 0) {
            throw new IllegalArgumentException("phase");
        }
        MixinEnvironment env = ENVIRONMENTS[phase.ordinal];
        if (env == null) {
            env = new MixinEnvironment(phase);
            ENVIRONMENTS[phase.ordinal] = env;
        }
        return env;
    }

    public static MixinEnvironment getDefaultEnvironment() {
        return getEnvironment(Phase.DEFAULT);
    }

    public static MixinEnvironment getCurrentEnvironment() {
        Phase phase = currentPhase;
        return getEnvironment(phase == Phase.NOT_INITIALISED ? Phase.DEFAULT : phase);
    }
}
