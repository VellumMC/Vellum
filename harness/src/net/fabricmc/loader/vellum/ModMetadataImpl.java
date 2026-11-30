package net.fabricmc.loader.vellum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ContactInformation;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.Person;

public final class ModMetadataImpl implements ModMetadata {
    public static final class ParseException extends RuntimeException {
        public ParseException(String message) {
            super(message);
        }

        public ParseException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public record EntrypointDecl(String value, String adapter) {
    }

    public record MixinConfig(String config, ModEnvironment environment) {
    }

    private int schemaVersion;
    private String id;
    private Version version;
    private List<String> provides = List.of();
    private ModEnvironment environment = ModEnvironment.UNIVERSAL;
    private List<ModDependency> dependencies = List.of();
    private String name;
    private String description = "";
    private List<Person> authors = List.of();
    private List<Person> contributors = List.of();
    private ContactInformation contact = ContactInformation.EMPTY;
    private List<String> license = List.of();
    private String singleIcon;
    private TreeMap<Integer, String> icons = new TreeMap<>();
    private Map<String, CustomValue> custom = Map.of();
    private Map<String, List<EntrypointDecl>> entrypoints = Map.of();
    private List<MixinConfig> mixins = List.of();
    private String accessWidener;
    private List<String> jars = List.of();
    private Map<String, String> languageAdapters = Map.of();

    private ModMetadataImpl() {
    }

    public static ModMetadataImpl virtual(String id, String version, String name, String description) {
        ModMetadataImpl m = new ModMetadataImpl();
        m.id = id;
        m.name = name;
        m.description = description;
        try {
            m.version = VersionParser.parse(version, false);
        } catch (VersionParsingException e) {
            throw new ParseException("Invalid version for " + id + ": " + e.getMessage(), e);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    public static ModMetadataImpl parse(String text) {
        Map<String, Object> root;
        try {
            root = JSONParser.parseObject(text);
        } catch (JSONParser.ParseException e) {
            throw new ParseException("Invalid fabric.mod.json: " + e.getMessage(), e);
        }
        ModMetadataImpl m = new ModMetadataImpl();
        Object schema = g(root, "schemaVersion");
        m.schemaVersion = schema instanceof Number n ? n.intValue() : 0;
        m.id = requiredString(root, "id", "?");
        String id = m.id;
        String versionText = requiredString(root, "version", id);
        try {
            m.version = VersionParser.parse(versionText, false);
        } catch (VersionParsingException e) {
            throw new ParseException("Invalid version '" + versionText + "' in " + id, e);
        }
        m.provides = stringList(g(root, "provides"), "provides", id);
        m.environment = environment(g(root, "environment"), "environment", id);
        m.name = optionalString(root, "name", id);
        if (m.name == null) {
            m.name = id;
        }
        String description = optionalString(root, "description", id);
        m.description = description == null ? "" : description;
        m.authors = persons(g(root, "authors"), "authors", id);
        m.contributors = persons(g(root, "contributors"), "contributors", id);
        if (g(root, "contact") != null) {
            m.contact = contact(g(root, "contact"), "contact", id);
        }
        m.license = stringList(g(root, "license"), "license", id);
        parseIcon(m, g(root, "icon"), id);
        Object customValue = g(root, "custom");
        if (customValue instanceof Map<?, ?> cm) {
            Map<String, CustomValue> out = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) cm).entrySet()) {
                out.put(e.getKey(), CustomValueImpl.of(e.getValue()));
            }
            m.custom = Collections.unmodifiableMap(out);
        } else if (customValue != null) {
            throw new ParseException("'custom' must be an object in " + id);
        }
        m.dependencies = dependencies(root, id);
        m.entrypoints = entrypoints(g(root, "entrypoints"), id);
        m.mixins = mixins(g(root, "mixins"), id);
        m.accessWidener = optionalString(root, "accessWidener", id);
        m.jars = jars(g(root, "jars"), id);
        m.languageAdapters = languageAdapters(g(root, "languageAdapters"), id);
        return m;
    }

    private static Object g(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v == JSONParser.NULL ? null : v;
    }

    private static String requiredString(Map<String, Object> map, String key, String id) {
        Object v = map.get(key);
        if (!(v instanceof String s) || s.isEmpty()) {
            throw new ParseException("Missing or invalid '" + key + "' in mod " + id);
        }
        return s;
    }

    private static String optionalString(Map<String, Object> map, String key, String id) {
        Object v = map.get(key);
        if (v == null || v == JSONParser.NULL) {
            return null;
        }
        if (!(v instanceof String s)) {
            throw new ParseException("'" + key + "' must be a string in mod " + id);
        }
        return s;
    }

    private static List<String> stringList(Object v, String key, String id) {
        if (v == null || v == JSONParser.NULL) {
            return List.of();
        }
        if (v instanceof String s) {
            return List.of(s);
        }
        if (!(v instanceof List<?> list)) {
            throw new ParseException("'" + key + "' must be a string or array in mod " + id);
        }
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            if (!(o instanceof String s)) {
                throw new ParseException("'" + key + "' entries must be strings in mod " + id);
            }
            out.add(s);
        }
        return List.copyOf(out);
    }

    private static ModEnvironment environment(Object v, String key, String id) {
        if (v == null) {
            return ModEnvironment.UNIVERSAL;
        }
        if (v instanceof String s) {
            switch (s.toLowerCase(java.util.Locale.ROOT)) {
                case "*":
                    return ModEnvironment.UNIVERSAL;
                case "client":
                    return ModEnvironment.CLIENT;
                case "server":
                    return ModEnvironment.SERVER;
                default:
                    break;
            }
        }
        throw new ParseException("Invalid '" + key + "' value " + v + " in mod " + id);
    }

    @SuppressWarnings("unchecked")
    private static ContactInformation contact(Object v, String key, String id) {
        if (!(v instanceof Map<?, ?> map)) {
            throw new ParseException("'" + key + "' must be an object in mod " + id);
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ((Map<String, Object>) map).entrySet()) {
            if (!(e.getValue() instanceof String s)) {
                throw new ParseException("Contact value '" + e.getKey() + "' must be a string in mod " + id);
            }
            out.put(e.getKey(), s);
        }
        return new ContactInformationImpl(out);
    }

    @SuppressWarnings("unchecked")
    private static List<Person> persons(Object v, String key, String id) {
        if (v == null) {
            return List.of();
        }
        if (!(v instanceof List<?> list)) {
            throw new ParseException("'" + key + "' must be an array in mod " + id);
        }
        List<Person> out = new ArrayList<>();
        for (Object o : list) {
            if (o instanceof String s) {
                out.add(new PersonImpl(s, ContactInformation.EMPTY));
            } else if (o instanceof Map<?, ?> map) {
                Map<String, Object> m = (Map<String, Object>) map;
                String name = requiredString(m, "name", id);
                ContactInformation c = g(m, "contact") == null ? ContactInformation.EMPTY
                        : contact(g(m, "contact"), "contact", id);
                out.add(new PersonImpl(name, c));
            } else {
                throw new ParseException("Invalid entry in '" + key + "' in mod " + id);
            }
        }
        return List.copyOf(out);
    }

    @SuppressWarnings("unchecked")
    private static void parseIcon(ModMetadataImpl m, Object v, String id) {
        if (v == null) {
            return;
        }
        if (v instanceof String s) {
            m.singleIcon = s;
        } else if (v instanceof Map<?, ?> map) {
            for (Map.Entry<String, Object> e : ((Map<String, Object>) map).entrySet()) {
                try {
                    if (e.getValue() instanceof String path) {
                        m.icons.put(Integer.parseInt(e.getKey()), path);
                        continue;
                    }
                } catch (NumberFormatException ex) {
                    throw new ParseException("Invalid icon size '" + e.getKey() + "' in mod " + id, ex);
                }
                throw new ParseException("Icon path must be a string in mod " + id);
            }
        } else {
            throw new ParseException("'icon' must be a string or object in mod " + id);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<ModDependency> dependencies(Map<String, Object> root, String id) {
        List<ModDependency> out = new ArrayList<>();
        for (ModDependency.Kind kind : ModDependency.Kind.values()) {
            Object v = g(root, kind.getKey());
            if (v == null) {
                continue;
            }
            if (!(v instanceof Map<?, ?> map)) {
                throw new ParseException("'" + kind.getKey() + "' must be an object in mod " + id);
            }
            for (Map.Entry<String, Object> e : ((Map<String, Object>) map).entrySet()) {
                try {
                    out.add(new ModDependencyImpl(kind, e.getKey(), stringList(e.getValue(), kind.getKey(), id)));
                } catch (VersionParsingException ex) {
                    throw new ParseException("Invalid version requirement for " + e.getKey() + " in mod " + id + ": "
                            + ex.getMessage(), ex);
                }
            }
        }
        return List.copyOf(out);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<EntrypointDecl>> entrypoints(Object v, String id) {
        if (v == null) {
            return Map.of();
        }
        if (!(v instanceof Map<?, ?> map)) {
            throw new ParseException("'entrypoints' must be an object in mod " + id);
        }
        Map<String, List<EntrypointDecl>> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ((Map<String, Object>) map).entrySet()) {
            List<Object> items = e.getValue() instanceof List<?> l ? (List<Object>) l : List.of(e.getValue());
            List<EntrypointDecl> decls = new ArrayList<>();
            for (Object item : items) {
                if (item instanceof String s) {
                    decls.add(new EntrypointDecl(s, "default"));
                } else if (item instanceof Map<?, ?> im) {
                    Map<String, Object> m = (Map<String, Object>) im;
                    String adapter = optionalString(m, "adapter", id);
                    String value = requiredString(m, "value", id);
                    decls.add(new EntrypointDecl(value, adapter == null ? "default" : adapter));
                } else {
                    throw new ParseException("Invalid entrypoint in '" + e.getKey() + "' in mod " + id);
                }
            }
            out.put(e.getKey(), List.copyOf(decls));
        }
        return Collections.unmodifiableMap(out);
    }

    @SuppressWarnings("unchecked")
    private static List<MixinConfig> mixins(Object v, String id) {
        if (v == null) {
            return List.of();
        }
        if (!(v instanceof List<?> list)) {
            throw new ParseException("'mixins' must be an array in mod " + id);
        }
        List<MixinConfig> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String s) {
                out.add(new MixinConfig(s, ModEnvironment.UNIVERSAL));
            } else if (item instanceof Map<?, ?> im) {
                Map<String, Object> m = (Map<String, Object>) im;
                out.add(new MixinConfig(requiredString(m, "config", id), environment(g(m, "environment"),
                        "environment", id)));
            } else {
                throw new ParseException("Invalid entry in 'mixins' in mod " + id);
            }
        }
        return List.copyOf(out);
    }

    @SuppressWarnings("unchecked")
    private static List<String> jars(Object v, String id) {
        if (v == null) {
            return List.of();
        }
        if (!(v instanceof List<?> list)) {
            throw new ParseException("'jars' must be an array in mod " + id);
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m)) {
                throw new ParseException("Invalid entry in 'jars' in mod " + id);
            }
            out.add(requiredString((Map<String, Object>) m, "file", id));
        }
        return List.copyOf(out);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> languageAdapters(Object v, String id) {
        if (v == null) {
            return Map.of();
        }
        if (!(v instanceof Map<?, ?> map)) {
            throw new ParseException("'languageAdapters' must be an object in mod " + id);
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ((Map<String, Object>) map).entrySet()) {
            if (!(e.getValue() instanceof String s)) {
                throw new ParseException("Language adapter values must be strings in mod " + id);
            }
            out.put(e.getKey(), s);
        }
        return Collections.unmodifiableMap(out);
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public Map<String, List<EntrypointDecl>> entrypoints() {
        return entrypoints;
    }

    public List<MixinConfig> mixinConfigs() {
        return mixins;
    }

    public String accessWidener() {
        return accessWidener;
    }

    public List<String> jars() {
        return jars;
    }

    public Map<String, String> languageAdapters() {
        return languageAdapters;
    }

    @Override
    public String getType() {
        return "fabric";
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public Collection<String> getProvides() {
        return provides;
    }

    @Override
    public Version getVersion() {
        return version;
    }

    @Override
    public ModEnvironment getEnvironment() {
        return environment;
    }

    @Override
    public Collection<ModDependency> getDependencies() {
        return dependencies;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getDescription() {
        return description;
    }

    @Override
    public Collection<Person> getAuthors() {
        return authors;
    }

    @Override
    public Collection<Person> getContributors() {
        return contributors;
    }

    @Override
    public ContactInformation getContact() {
        return contact;
    }

    @Override
    public Collection<String> getLicense() {
        return license;
    }

    @Override
    public Optional<String> getIconPath(int size) {
        if (singleIcon != null) {
            return Optional.of(singleIcon);
        }
        if (icons.isEmpty()) {
            return Optional.empty();
        }
        Integer key = icons.ceilingKey(size);
        return Optional.of(icons.get(key != null ? key : icons.lastKey()));
    }

    @Override
    public boolean containsCustomValue(String key) {
        return custom.containsKey(key);
    }

    @Override
    public CustomValue getCustomValue(String key) {
        return custom.get(key);
    }

    @Override
    public Map<String, CustomValue> getCustomValues() {
        return custom;
    }

    @Override
    public boolean containsCustomElement(String key) {
        return containsCustomValue(key);
    }

    @Override
    public String toString() {
        return id + "@" + version.getFriendlyString();
    }
}
