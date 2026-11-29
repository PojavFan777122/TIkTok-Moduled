package dev.moduled.core.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Immutable v1 module descriptor parsed from the archive's module.json. */
public final class ModuleManifest {
    private static final Pattern ID = Pattern.compile("[a-z0-9._]{1,128}");
    private static final Pattern JAVA_NAME = Pattern.compile(
            "[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+");
    private static final Pattern PACKAGE = Pattern.compile(
            "[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+");

    private final String id;
    private final String name;
    private final String description;
    private final String version;
    private final int versionCode;
    private final int apiVersion;
    private final String entrypoint;
    private final List<String> targetPackages;

    private ModuleManifest(String id, String name, String description, String version,
                           int versionCode, int apiVersion, String entrypoint,
                           List<String> targetPackages) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.version = version;
        this.versionCode = versionCode;
        this.apiVersion = apiVersion;
        this.entrypoint = entrypoint;
        this.targetPackages = Collections.unmodifiableList(new ArrayList<>(targetPackages));
    }

    static ModuleManifest fromJsonObject(Map<String, Object> values) throws ModuleFormatException {
        String id = string(values, "id", 128);
        if (!ID.matcher(id).matches()) throw new ModuleFormatException("Invalid module id");
        String name = string(values, "name", 512);
        String description = string(values, "description", 16384);
        String version = string(values, "version", 128);
        int versionCode = integer(values, "versionCode");
        int apiVersion = integer(values, "apiVersion");
        if (versionCode < 0) throw new ModuleFormatException("versionCode must be non-negative");
        if (apiVersion != 1) throw new ModuleFormatException("Unsupported apiVersion: " + apiVersion);
        String entrypoint = string(values, "entrypoint", 512);
        if (!JAVA_NAME.matcher(entrypoint).matches()) {
            throw new ModuleFormatException("entrypoint must be a fully-qualified Java class name");
        }
        Object packagesValue = values.get("targetPackages");
        if (!(packagesValue instanceof List)) throw new ModuleFormatException("targetPackages must be an array");
        List<String> packages = new ArrayList<>();
        for (Object value : (List<?>) packagesValue) {
            if (!(value instanceof String) || !PACKAGE.matcher((String) value).matches()) {
                throw new ModuleFormatException("targetPackages contains an invalid package name");
            }
            if (!packages.contains(value)) packages.add((String) value);
        }
        if (packages.isEmpty()) throw new ModuleFormatException("targetPackages must not be empty");
        return new ModuleManifest(id, name, description, version, versionCode, apiVersion,
                entrypoint, packages);
    }

    private static String string(Map<String, Object> values, String key, int maxLength)
            throws ModuleFormatException {
        Object value = values.get(key);
        if (!(value instanceof String)) throw new ModuleFormatException(key + " must be a string");
        String text = (String) value;
        if (text.trim().isEmpty() || text.length() > maxLength) {
            throw new ModuleFormatException(key + " is empty or too long");
        }
        return text;
    }

    private static int integer(Map<String, Object> values, String key) throws ModuleFormatException {
        Object value = values.get(key);
        if (!(value instanceof Long) || ((Long) value) < Integer.MIN_VALUE
                || ((Long) value) > Integer.MAX_VALUE) {
            throw new ModuleFormatException(key + " must be a 32-bit integer");
        }
        return ((Long) value).intValue();
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getVersion() { return version; }
    public int getVersionCode() { return versionCode; }
    public int getApiVersion() { return apiVersion; }
    public String getEntrypoint() { return entrypoint; }
    public List<String> getTargetPackages() { return targetPackages; }
    public boolean targets(String packageName) { return targetPackages.contains(packageName); }
}
