package dev.moduled.region;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Immutable UTF-8 key=value configuration, read once at host process startup. */
public final class RegionConfig {

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_REGION = "region";
    public static final String KEY_LANGUAGE = "language";
    public static final String KEY_SIM_COUNTRY = "simCountry";
    public static final String KEY_SIM_OPERATOR = "simOperator";
    public static final String KEY_OPERATOR_NAME = "operatorName";
    public static final String KEY_NETWORK_OPERATOR = "networkOperator";
    public static final String KEY_NETWORK_OPERATOR_NAME = "networkOperatorName";
    public static final String KEY_FAKE_SIM = "fakeSim";
    public static final String KEY_NETWORK_ROAMING = "networkRoaming";
    public static final String KEY_VERIFY_SERVER = "verifyServerResponse";

    public final boolean enabled;
    /** Uppercase country codes retained for compatibility with existing configs. */
    public final String region;
    public final String language;
    public final String simCountry;
    /** Effective MCC/MNC and carrier names, including country profile defaults. */
    public final String simOperator;
    public final String operatorName;
    public final String networkOperator;
    public final String networkOperatorName;
    public final boolean fakeSim;
    public final boolean networkRoaming;
    public final boolean networkRoamingConfigured;
    public final boolean verifyServerResponse;
    /** Unknown or invalid settings are reported by key, without logging config values. */
    public final Map<String, String> unknownKeys;

    private final String simIso;
    private final String networkIso;

    private RegionConfig(Map<String, String> values, Map<String, String> issues) {
        enabled = flag(values, KEY_ENABLED, true);
        region = values.getOrDefault(KEY_REGION, "");
        language = values.getOrDefault(KEY_LANGUAGE, "");
        simCountry = values.getOrDefault(KEY_SIM_COUNTRY, "");

        String simCode = simCountry.isEmpty() ? region : simCountry;
        String networkCode = region.isEmpty() ? simCountry : region;
        RegionProfiles.Profile simProfile = RegionProfiles.find(simCode);
        RegionProfiles.Profile networkProfile = RegionProfiles.find(networkCode);
        simOperator = values.getOrDefault(KEY_SIM_OPERATOR,
                simProfile == null ? "" : simProfile.operator);
        operatorName = values.getOrDefault(KEY_OPERATOR_NAME,
                simProfile == null ? "" : simProfile.operatorName);
        networkOperator = values.getOrDefault(KEY_NETWORK_OPERATOR,
                networkProfile == null ? "" : networkProfile.operator);
        networkOperatorName = values.getOrDefault(KEY_NETWORK_OPERATOR_NAME,
                networkProfile == null ? "" : networkProfile.operatorName);

        simIso = usableCountry(simCode, simProfile, simOperator, operatorName,
                simCountry.isEmpty() ? KEY_REGION : KEY_SIM_COUNTRY, issues);
        networkIso = usableCountry(networkCode, networkProfile, networkOperator,
                networkOperatorName, region.isEmpty() ? KEY_SIM_COUNTRY : KEY_REGION, issues);
        fakeSim = flag(values, KEY_FAKE_SIM, !simIso.isEmpty());
        networkRoamingConfigured = values.containsKey(KEY_NETWORK_ROAMING);
        networkRoaming = flag(values, KEY_NETWORK_ROAMING,
                !simIso.isEmpty() && !networkIso.isEmpty() && !simIso.equals(networkIso));
        verifyServerResponse = flag(values, KEY_VERIFY_SERVER, false);
        unknownKeys = Collections.unmodifiableMap(new LinkedHashMap<>(issues));
    }

    public static RegionConfig defaults() {
        return parse(null);
    }

    public boolean isEmpty() {
        return language.isEmpty() && !hasCountryOverride()
                && simOperator.isEmpty() && operatorName.isEmpty()
                && networkOperator.isEmpty() && networkOperatorName.isEmpty()
                && !networkRoamingConfigured && !verifyServerResponse;
    }

    public boolean fakeSimEnabled() {
        return enabled && fakeSim && !simIso.isEmpty();
    }

    public boolean hasCountryOverride() {
        return !simIso.isEmpty() || !networkIso.isEmpty();
    }

    /** Android's country ISO APIs return lowercase ASCII codes. */
    public String networkCountry() {
        return networkIso;
    }

    public String effectiveSimCountry() {
        return simIso;
    }

    /** Language changes are opt-in; a region alone never changes the host locale. */
    public Locale locale() {
        Locale current = Locale.getDefault();
        if (language.isEmpty()) {
            return current;
        }
        return new Locale(language, region.isEmpty() ? current.getCountry() : region);
    }

    public static RegionConfig parse(String text) {
        Map<String, String> values = new LinkedHashMap<>();
        Map<String, String> issues = new LinkedHashMap<>();
        if (text != null) {
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            for (String rawLine : text.split("\\R")) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                    continue;
                }
                int separator = line.indexOf('=');
                if (separator <= 0) {
                    issues.put(line, "");
                    continue;
                }
                String key = line.substring(0, separator).trim();
                String value = line.substring(separator + 1).trim();
                if (value.isEmpty()) {
                    values.remove(key);
                    continue;
                }
                String normalized = normalize(key, value);
                if (normalized != null) {
                    values.put(key, normalized);
                    issues.remove(key);
                } else {
                    values.remove(key);
                    issues.put(key, value);
                    if (KEY_ENABLED.equals(key)) {
                        // A typo in the off switch must not turn region spoofing on.
                        values.put(KEY_ENABLED, "false");
                    }
                    if (KEY_FAKE_SIM.equals(key)) {
                        // Malformed opt-in must never enable synthesized SIM data.
                        values.put(KEY_FAKE_SIM, "false");
                    }
                }
            }
        }
        return new RegionConfig(values, issues);
    }

    private static String normalize(String key, String value) {
        switch (key) {
            case KEY_ENABLED:
            case KEY_FAKE_SIM:
            case KEY_NETWORK_ROAMING:
            case KEY_VERIFY_SERVER:
                if ("true".equalsIgnoreCase(value) || "1".equals(value)) {
                    return "true";
                }
                if ("false".equalsIgnoreCase(value) || "0".equals(value)) {
                    return "false";
                }
                return null;
            case KEY_REGION:
            case KEY_SIM_COUNTRY:
                return value.matches("[A-Za-z]{2}") ? value.toUpperCase(Locale.ROOT) : null;
            case KEY_LANGUAGE:
                return value.matches("[A-Za-z]{2,3}") ? value.toLowerCase(Locale.ROOT) : null;
            case KEY_SIM_OPERATOR:
            case KEY_NETWORK_OPERATOR:
                return value.matches("[0-9]{5,6}") ? value : null;
            case KEY_OPERATOR_NAME:
            case KEY_NETWORK_OPERATOR_NAME:
                return value.length() <= 64 && value.chars().noneMatch(Character::isISOControl)
                        ? value : null;
            default:
                return null;
        }
    }

    private static boolean flag(Map<String, String> values, String key, boolean fallback) {
        String value = values.get(key);
        return value == null ? fallback : "true".equals(value);
    }

    private static String usableCountry(String code, RegionProfiles.Profile profile,
                                        String operator, String name, String key,
                                        Map<String, String> issues) {
        if (code.isEmpty()) {
            return "";
        }
        if (profile == null && (operator.isEmpty() || name.isEmpty())) {
            issues.put(key, code);
            return "";
        }
        return code.toLowerCase(Locale.ROOT);
    }
}
