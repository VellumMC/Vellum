package net.fabricmc.loader.vellum;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.EntrypointException;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.LanguageAdapterException;
import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.ObjectShare;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;

public final class VellumLoader implements FabricLoader, AutoCloseable {
    public static final String LOADER_VERSION = "0.19.5";

    private static volatile VellumLoader current;

    public record ModSpec(Path jar, String modJson, ClassLoader classLoader) {
    }

    private static final class Entry {
        final VellumMod mod;
        final String key;
        final ModMetadataImpl.EntrypointDecl decl;
        final Map<Class<?>, Object> instances = new HashMap<>();

        Entry(VellumMod mod, String key, ModMetadataImpl.EntrypointDecl decl) {
            this.mod = mod;
            this.key = key;
            this.decl = decl;
        }

        synchronized <T> T get(Class<T> type) {
            Object cached = instances.get(type);
            if (cached != null) {
                return type.cast(cached);
            }
            try {
                T value;
                if (decl.adapter().equals("default")) {
                    value = DefaultLanguageAdapter.create(mod.classLoader(), decl.value(), type);
                } else {
                    value = customAdapter(decl.adapter()).create(mod, decl.value(), type);
                }
                instances.put(type, value);
                return value;
            } catch (LanguageAdapterException e) {
                throw new EntrypointException(key, mod.getMetadata().getId(), e);
            }
        }
    }

    static LanguageAdapter customAdapter(String name) throws LanguageAdapterException {
        VellumLoader loader;
        try {
            loader = current();
        } catch (IllegalStateException e) {
            throw new LanguageAdapterException("Unsupported language adapter '" + name + "'");
        }
        for (VellumMod m : loader.mods()) {
            String cls = m.metadataImpl().languageAdapters().get(name);
            if (cls != null) {
                try {
                    return (LanguageAdapter) Class.forName(cls, true, m.classLoader()).getDeclaredConstructor().newInstance();
                } catch (ReflectiveOperationException | LinkageError e) {
                    throw new LanguageAdapterException(e);
                }
            }
        }
        throw new LanguageAdapterException("Unsupported language adapter '" + name + "'");
    }

    private static final class Container<T> implements EntrypointContainer<T> {
        private final T instance;
        private final ModContainer provider;
        private final String definition;

        Container(T instance, ModContainer provider, String definition) {
            this.instance = instance;
            this.provider = provider;
            this.definition = definition;
        }

        @Override
        public T getEntrypoint() {
            return instance;
        }

        @Override
        public ModContainer getProvider() {
            return provider;
        }

        @Override
        public String getDefinition() {
            return definition;
        }
    }

    private final EnvType envType;
    private final Path gameDir;
    private final Path configDir;
    private final String rawGameVersion;
    private List<VellumMod> mods;
    private Map<String, VellumMod> byId;
    private Map<String, List<Entry>> entries = new HashMap<>();
    private ObjectShareImpl objectShare = new ObjectShareImpl();
    private final MappingResolver mappingResolver = new MappingResolverImpl();
    private volatile Object gameInstance;
    private boolean closed;

    public VellumLoader(EnvType envType, Path gameDir, Path configDir, String rawGameVersion, List<ModSpec> specs) {
        this.envType = Objects.requireNonNull(envType, "envType");
        this.gameDir = gameDir.toAbsolutePath().normalize();
        this.configDir = configDir.toAbsolutePath().normalize();
        this.rawGameVersion = Objects.requireNonNull(rawGameVersion, "rawGameVersion");
        List<VellumMod> list = new ArrayList<>();
        list.add(new VellumMod(ModMetadataImpl.virtual("minecraft", rawGameVersion, "Minecraft",
                "The base game."), null, null));
        list.add(new VellumMod(ModMetadataImpl.virtual("java", javaVersion(), "Java Runtime Environment",
                "The running Java runtime."), null, null));
        list.add(new VellumMod(ModMetadataImpl.virtual("fabricloader", LOADER_VERSION, "Fabric Loader",
                "The mod loader."), null, null));
        for (ModSpec spec : specs) {
            list.add(new VellumMod(ModMetadataImpl.parse(spec.modJson()), spec.jar(), spec.classLoader()));
        }
        Map<String, VellumMod> ids = new LinkedHashMap<>();
        for (VellumMod mod : list) {
            if (ids.put(mod.metadataImpl().getId(), mod) != null) {
                throw new IllegalArgumentException("Duplicate mod id " + mod.metadataImpl().getId());
            }
        }
        for (VellumMod mod : list) {
            for (String provided : mod.metadataImpl().getProvides()) {
                ids.putIfAbsent(provided, mod);
            }
        }
        this.mods = List.copyOf(list);
        this.byId = ids;
    }

    private static String javaVersion() {
        StringBuilder sb = new StringBuilder();
        for (int part : Runtime.version().version()) {
            if (sb.length() > 0) {
                sb.append('.');
            }
            sb.append(part);
        }
        return sb.toString();
    }

    public static void install(VellumLoader loader) {
        Objects.requireNonNull(loader, "loader");
        VellumLoader old = current;
        current = loader;
        if (old != null && old != loader) {
            old.close();
        }
    }

    public static void clear() {
        VellumLoader old = current;
        current = null;
        if (old != null) {
            old.close();
        }
    }

    public static boolean isInstalled() {
        return current != null;
    }

    public static VellumLoader current() {
        VellumLoader l = current;
        if (l == null) {
            throw new IllegalStateException("Accessed FabricLoader too early!");
        }
        return l;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        List<VellumMod> old = mods;
        mods = List.of();
        byId = Map.of();
        entries = new HashMap<>();
        objectShare.clear();
        gameInstance = null;
        RuntimeException failure = null;
        for (VellumMod mod : old) {
            try {
                mod.close();
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    public synchronized List<VellumMod> mods() {
        return mods;
    }

    public synchronized VellumMod mod(String id) {
        return byId.get(id);
    }

    public void setGameInstance(Object game) {
        gameInstance = game;
    }

    private synchronized List<Entry> entries(String key) {
        return entries.computeIfAbsent(key, k -> {
            List<Entry> out = new ArrayList<>();
            for (VellumMod mod : mods) {
                var decls = mod.metadataImpl().entrypoints().getOrDefault(k, List.<ModMetadataImpl.EntrypointDecl>of());
                for (ModMetadataImpl.EntrypointDecl decl : decls) {
                    out.add(new Entry(mod, k, decl));
                }
            }
            return out;
        });
    }

    @Override
    public <T> List<T> getEntrypoints(String key, Class<T> type) {
        List<T> out = new ArrayList<>();
        for (EntrypointContainer<T> c : getEntrypointContainers(key, type)) {
            out.add(c.getEntrypoint());
        }
        return out;
    }

    @Override
    public <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
        List<EntrypointContainer<T>> out = new ArrayList<>();
        for (Entry e : entries(key)) {
            out.add(new Container<>(e.get(type), e.mod, e.decl.value()));
        }
        return out;
    }

    @Override
    public <T> void invokeEntrypoints(String key, Class<T> type, Consumer<? super T> invoker) {
        List<EntrypointContainer<T>> containers = getEntrypointContainers(key, type);
        RuntimeException error = null;
        List<String> failed = new ArrayList<>();
        for (EntrypointContainer<T> c : containers) {
            try {
                invoker.accept(c.getEntrypoint());
            } catch (Throwable t) {
                failed.add(c.getProvider().getMetadata().getId());
                if (error == null) {
                    error = new EntrypointException(key, c.getProvider().getMetadata().getId(), t);
                } else {
                    error.addSuppressed(t);
                }
            }
        }
        if (error != null) {
            EntrypointException top = new EntrypointException("Could not execute entrypoint stage '" + key
                    + "' due to errors, provided by " + failed + "!");
            top.initCause(error.getCause());
            top.addSuppressed(error);
            throw top;
        }
    }

    @Override
    public ObjectShare getObjectShare() {
        return objectShare;
    }

    @Override
    public MappingResolver getMappingResolver() {
        return mappingResolver;
    }

    @Override
    public synchronized Optional<ModContainer> getModContainer(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public synchronized Collection<ModContainer> getAllMods() {
        return List.<ModContainer>copyOf(mods);
    }

    @Override
    public synchronized boolean isModLoaded(String id) {
        return byId.containsKey(id);
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return false;
    }

    @Override
    public EnvType getEnvironmentType() {
        return envType;
    }

    @Override
    public String getRawGameVersion() {
        return rawGameVersion;
    }

    @Override
    public Object getGameInstance() {
        return gameInstance;
    }

    @Override
    public Path getGameDir() {
        return gameDir;
    }

    @Override
    public File getGameDirectory() {
        return gameDir.toFile();
    }

    @Override
    public Path getConfigDir() {
        return configDir;
    }

    @Override
    public File getConfigDirectory() {
        return configDir.toFile();
    }

    @Override
    public String[] getLaunchArguments(boolean sanitize) {
        return new String[0];
    }
}
