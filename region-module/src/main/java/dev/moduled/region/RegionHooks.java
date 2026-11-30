package dev.moduled.region;

import dev.moduled.api.HookApi;
import dev.moduled.api.HookCallback;
import dev.moduled.api.HookHandle;
import dev.moduled.api.HookParam;
import dev.moduled.api.HookResult;
import dev.moduled.api.ModuleLogger;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Installs best-effort hooks on Android's public telephony APIs. */
final class RegionHooks {

    private static final String TELEPHONY_MANAGER = "android.telephony.TelephonyManager";
    private static final String SUBSCRIPTION_MANAGER = "android.telephony.SubscriptionManager";
    private static final ThreadLocal<Boolean> ORIGINAL_SIM_QUERY = new ThreadLocal<>();

    private RegionHooks() {
    }

    static List<HookHandle> install(HookApi hooks, RegionConfig config, ModuleLogger log) {
        List<HookHandle> installed = new ArrayList<>();
        if (!config.enabled) {
            log.i("Overrides disabled: enabled=false");
            return installed;
        }
        if (hooks == null || !hooks.isAvailable()) {
            log.w("Hook backend unavailable; telephony APIs left unchanged");
            return installed;
        }

        if (!config.effectiveSimCountry().isEmpty()) {
            add(hooks, TELEPHONY_MANAGER, "getSimCountryIso", new Class<?>[0],
                    config, log, installed);
        }
        if (!config.networkCountry().isEmpty()) {
            add(hooks, TELEPHONY_MANAGER, "getNetworkCountryIso", new Class<?>[0],
                    config, log, installed);
        }
        if (!config.simOperator.isEmpty()) {
            add(hooks, TELEPHONY_MANAGER, "getSimOperator", new Class<?>[0],
                    config, log, installed);
        }
        if (!config.networkOperator.isEmpty()) {
            add(hooks, TELEPHONY_MANAGER, "getNetworkOperator", new Class<?>[0],
                    config, log, installed);
        }
        if (!config.operatorName.isEmpty()) {
            add(hooks, TELEPHONY_MANAGER, "getSimOperatorName", new Class<?>[0],
                    config, log, installed);
        }
        if (!config.networkOperatorName.isEmpty()) {
            add(hooks, TELEPHONY_MANAGER, "getNetworkOperatorName", new Class<?>[0],
                    config, log, installed);
        }
        if (config.networkRoamingConfigured || config.fakeSimEnabled()) {
            add(hooks, TELEPHONY_MANAGER, "isNetworkRoaming", new Class<?>[0],
                    config, log, installed);
        }
        if (config.fakeSimEnabled()) {
            add(hooks, TELEPHONY_MANAGER, "hasIccCard", new Class<?>[0],
                    config, log, installed);
            add(hooks, TELEPHONY_MANAGER, "getSimState", new Class<?>[0],
                    config, log, installed);
            add(hooks, TELEPHONY_MANAGER, "getSimState", new Class<?>[]{int.class},
                    config, log, installed);
            add(hooks, TELEPHONY_MANAGER, "getPhoneCount", new Class<?>[0],
                    config, log, installed);
            add(hooks, TELEPHONY_MANAGER, "getActiveModemCount", new Class<?>[0],
                    config, log, installed);
            add(hooks, TELEPHONY_MANAGER, "getPhoneType", new Class<?>[0],
                    config, log, installed);
            add(hooks, TELEPHONY_MANAGER, "getSimCarrierId", new Class<?>[0],
                    config, log, installed);

            add(hooks, SUBSCRIPTION_MANAGER, "getActiveSubscriptionInfoCount",
                    new Class<?>[0], config, log, installed);
            add(hooks, SUBSCRIPTION_MANAGER, "getDefaultDataSubscriptionId",
                    new Class<?>[0], config, log, installed);
            add(hooks, SUBSCRIPTION_MANAGER, "getDefaultVoiceSubscriptionId",
                    new Class<?>[0], config, log, installed);
            add(hooks, SUBSCRIPTION_MANAGER, "getDefaultSmsSubscriptionId",
                    new Class<?>[0], config, log, installed);
            add(hooks, SUBSCRIPTION_MANAGER, "getActiveDataSubscriptionId",
                    new Class<?>[0], config, log, installed);
        }
        return installed;
    }

    private static void add(HookApi hooks, String className, String methodName,
                            Class<?>[] parameterTypes, RegionConfig config,
                            ModuleLogger log, List<HookHandle> installed) {
        Class<?> targetClass = hooks.findClass(className);
        if (targetClass == null) {
            log.w("Target API unavailable: " + className + "->" + methodName);
            return;
        }
        final Method target;
        try {
            target = targetClass.getMethod(methodName, parameterTypes);
        } catch (ReflectiveOperationException | SecurityException e) {
            log.w("API method missing: " + className + "->" + methodName
                    + ": " + e.getClass().getSimpleName());
            return;
        }

        HookResult result = hooks.hook(target, new HookCallback() {
            @Override
            public void before(HookParam param) {
                if (isOriginalSimQuery()) {
                    return;
                }
                if (isImmediateOverride(methodName)) {
                    Object changed = RegionOverrides.rewrite(methodName, null,
                            param.args(), config);
                    if (changed != null) {
                        param.setResult(changed);
                    }
                }
            }

            @Override
            public void after(HookParam param) {
                if (isOriginalSimQuery() || param.throwable() != null) {
                    return;
                }
                boolean realCardPresent = needsRealCardCheck(methodName, param.result(), config)
                        && hasRealCard(param.thisObject());
                Object changed = RegionOverrides.rewrite(methodName, param.result(),
                        param.args(), config, realCardPresent);
                if (!java.util.Objects.equals(changed, param.result())) {
                    param.setResult(changed);
                }
            }
        });
        if (result != null && result.isSuccess()) {
            installed.add(result.handle());
        } else {
            String reason = result == null ? "empty result" : result.errorCode();
            log.w("Could not install hook " + className + "->" + methodName
                    + ": " + reason);
        }
    }

    /**
     * Mirror MargyT's no-card fallback without changing a real card's state.
     * Calls are guarded because the inspected methods are themselves hooked.
     */
    private static boolean hasRealCard(Object telephonyManager) {
        if (telephonyManager == null) {
            return false;
        }
        Boolean previous = ORIGINAL_SIM_QUERY.get();
        ORIGINAL_SIM_QUERY.set(Boolean.TRUE);
        try {
            Method hasCard = telephonyManager.getClass().getMethod("hasIccCard");
            if (Boolean.TRUE.equals(hasCard.invoke(telephonyManager))) {
                return true;
            }
            Method simState = telephonyManager.getClass().getMethod("getSimState");
            Object state = simState.invoke(telephonyManager);
            return state instanceof Number
                    && ((Number) state).intValue() == RegionOverrides.SIM_STATE_READY;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        } finally {
            if (previous == null) {
                ORIGINAL_SIM_QUERY.remove();
            } else {
                ORIGINAL_SIM_QUERY.set(previous);
            }
        }
    }

    private static boolean isOriginalSimQuery() {
        return Boolean.TRUE.equals(ORIGINAL_SIM_QUERY.get());
    }

    private static boolean isImmediateOverride(String methodName) {
        switch (methodName) {
            case "getSimCountryIso":
            case "getNetworkCountryIso":
            case "getSimOperator":
            case "getNetworkOperator":
            case "getSimOperatorName":
            case "getNetworkOperatorName":
            case "isNetworkRoaming":
            case "getSimCarrierId":
                return true;
            default:
                return false;
        }
    }

    private static boolean needsRealCardCheck(String methodName, Object result,
                                              RegionConfig config) {
        if (!config.fakeSimEnabled() || !(result instanceof Number)) {
            return false;
        }
        int value = ((Number) result).intValue();
        switch (methodName) {
            case "getSimState":
                return value == RegionOverrides.SIM_STATE_UNKNOWN
                        || value == RegionOverrides.SIM_STATE_ABSENT;
            case "getPhoneCount":
            case "getActiveModemCount":
                return value == 0;
            case "getPhoneType":
                return value == RegionOverrides.PHONE_TYPE_NONE;
            default:
                return false;
        }
    }
}
