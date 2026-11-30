package dev.moduled.region;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import dev.moduled.api.HookCallback;
import dev.moduled.api.HookHandle;
import dev.moduled.api.HookParam;
import dev.moduled.api.HookResult;
import dev.moduled.api.ModuleLogger;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

/** Behavioral JVM tests for the telephony callbacks, using Java fixtures instead of android.jar. */
public class RegionHooksTest {

    private static final String TELEPHONY_MANAGER = "android.telephony.TelephonyManager";
    private static final String SUBSCRIPTION_MANAGER = "android.telephony.SubscriptionManager";

    @Test
    public void usAndGbProfilesRewriteCountryAndCarrierGetters() throws Throwable {
        assertProfile("US", "310410", "AT&T");
        assertProfile("GB", "23430", "EE");
    }

    @Test
    public void simCountryIsIndependentFromNetworkRegion() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RecordingLogger log = new RecordingLogger();
        RegionConfig config = RegionConfig.parse(
                "region=US\nsimCountry=GB\nfakeSim=false\n");
        RegionHooks.install(hooks, config, log);

        TelephonyFixture telephony = new TelephonyFixture();
        assertEquals("gb", hooks.invoke(telephony, "getSimCountryIso", new Class<?>[0])
                .result);
        assertEquals("us", hooks.invoke(telephony, "getNetworkCountryIso", new Class<?>[0])
                .result);
    }

    @Test
    public void explicitlyConfiguredSimAndNetworkCarrierValuesStaySeparate() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse(
                "region=US\nsimCountry=GB\nsimOperator=310410\noperatorName=AT&T\n"
                        + "networkOperator=23430\nnetworkOperatorName=EE\nfakeSim=false\n"),
                new RecordingLogger());

        TelephonyFixture telephony = new TelephonyFixture();
        assertEquals("310410", hooks.invoke(telephony, "getSimOperator", new Class<?>[0])
                .result);
        assertEquals("AT&T", hooks.invoke(telephony, "getSimOperatorName", new Class<?>[0])
                .result);
        assertEquals("23430", hooks.invoke(telephony, "getNetworkOperator", new Class<?>[0])
                .result);
        assertEquals("EE", hooks.invoke(telephony, "getNetworkOperatorName", new Class<?>[0])
                .result);
    }

    @Test
    public void identityOverridesShortCircuitOriginalBeforeItRuns() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse(
                "region=US\nsimOperator=310410\noperatorName=AT&T\nfakeSim=false\n"),
                new RecordingLogger());
        TelephonyFixture telephony = new TelephonyFixture();

        Invocation country = hooks.invoke(telephony, "getNetworkCountryIso", new Class<?>[0]);
        Invocation operator = hooks.invoke(telephony, "getSimOperator", new Class<?>[0]);
        assertEquals("us", country.result);
        assertEquals("310410", operator.result);
        assertTrue(country.immediateBeforeOriginal);
        assertTrue(operator.immediateBeforeOriginal);
        assertFalse(country.originalCalled);
        assertFalse(operator.originalCalled);
        assertEquals(0, telephony.networkCountryCalls);
        assertEquals(0, telephony.simOperatorCalls);
    }

    @Test
    public void fakeSimRepairsOnlyAbsentOrUnknownSlotZeroAndPreservesOtherStates() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse("region=US\n"), new RecordingLogger());
        TelephonyFixture telephony = new TelephonyFixture();

        telephony.simState = RegionOverrides.SIM_STATE_ABSENT;
        Invocation slotZero = hooks.invoke(telephony, "getSimState",
                new Class<?>[]{int.class}, 0);
        assertEquals(RegionOverrides.SIM_STATE_READY, slotZero.result);
        assertTrue(slotZero.originalCalled);
        assertFalse(slotZero.immediateBeforeAfter);

        telephony.simState = RegionOverrides.SIM_STATE_UNKNOWN;
        assertEquals(RegionOverrides.SIM_STATE_UNKNOWN,
                hooks.invoke(telephony, "getSimState", new Class<?>[]{int.class}, 1).result);
        assertEquals(RegionOverrides.SIM_STATE_READY,
                hooks.invoke(telephony, "getSimState", new Class<?>[0]).result);

        telephony.simState = 2; // PIN-locked: not absent, so keep the host result.
        assertEquals(2, hooks.invoke(telephony, "getSimState", new Class<?>[0]).result);
        telephony.simState = RegionOverrides.SIM_STATE_READY;
        assertEquals(RegionOverrides.SIM_STATE_READY,
                hooks.invoke(telephony, "getSimState", new Class<?>[0]).result);
    }

    @Test
    public void fakeSimChangesFalsePresenceAndZeroCountsButPreservesNonzeroCounts() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse("region=US\n"), new RecordingLogger());
        TelephonyFixture telephony = new TelephonyFixture();
        SubscriptionFixture subscriptions = new SubscriptionFixture();

        assertEquals(Boolean.TRUE,
                hooks.invoke(telephony, "hasIccCard", new Class<?>[0]).result);
        telephony.phoneCount = 0;
        assertEquals(1, hooks.invoke(telephony, "getPhoneCount", new Class<?>[0]).result);
        telephony.phoneCount = 2;
        Invocation existingPhones = hooks.invoke(telephony, "getPhoneCount", new Class<?>[0]);
        assertEquals(2, existingPhones.result);
        assertTrue(existingPhones.originalCalled);
        assertFalse(existingPhones.immediateBeforeAfter);

        subscriptions.activeSubscriptionCount = 0;
        assertEquals(1, hooks.invoke(subscriptions, "getActiveSubscriptionInfoCount",
                new Class<?>[0]).result);
        subscriptions.activeSubscriptionCount = 2;
        assertEquals(2, hooks.invoke(subscriptions, "getActiveSubscriptionInfoCount",
                new Class<?>[0]).result);
    }

    @Test
    public void physicalSimPreservesAbsentAndUnknownStates() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse("region=US\nfakeSim=true\n"),
                new RecordingLogger());
        TelephonyFixture telephony = new TelephonyFixture();
        telephony.hasCard = true;

        Invocation presence = hooks.invoke(telephony, "hasIccCard", new Class<?>[0]);
        assertEquals(Boolean.TRUE, presence.result);
        assertTrue(presence.originalCalled);

        for (int state : new int[]{RegionOverrides.SIM_STATE_ABSENT,
                RegionOverrides.SIM_STATE_UNKNOWN}) {
            telephony.simState = state;
            Invocation defaultState = hooks.invoke(telephony, "getSimState", new Class<?>[0]);
            Invocation slotZero = hooks.invoke(telephony, "getSimState",
                    new Class<?>[]{int.class}, 0);
            Invocation slotOne = hooks.invoke(telephony, "getSimState",
                    new Class<?>[]{int.class}, 1);

            assertEquals(state, defaultState.result);
            assertEquals(state, slotZero.result);
            assertEquals(state, slotOne.result);
            assertTrue(defaultState.originalCalled);
            assertTrue(slotZero.originalCalled);
            assertTrue(slotOne.originalCalled);
        }
    }

    @Test
    public void physicalSimPreservesZeroCountsAndNoPhoneTypeUntilCardIsRemoved() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse("region=US\nfakeSim=true\n"),
                new RecordingLogger());
        TelephonyFixture telephony = new TelephonyFixture();
        telephony.hasCard = true;
        telephony.simState = RegionOverrides.SIM_STATE_ABSENT;
        telephony.phoneCount = 0;
        telephony.activeModemCount = 0;
        telephony.phoneType = RegionOverrides.PHONE_TYPE_NONE;

        for (String method : List.of("getPhoneCount", "getActiveModemCount", "getPhoneType")) {
            Invocation invocation = hooks.invoke(telephony, method, new Class<?>[0]);
            assertEquals(method + " should preserve the real-card result", 0, invocation.result);
            assertTrue(method + " should call the original", invocation.originalCalled);
        }

        // The same callbacks must resume fallback once no physical card is present.
        telephony.hasCard = false;
        assertEquals(1, hooks.invoke(telephony, "getPhoneCount", new Class<?>[0]).result);
        assertEquals(1, hooks.invoke(telephony, "getActiveModemCount", new Class<?>[0]).result);
        assertEquals(RegionOverrides.PHONE_TYPE_GSM,
                hooks.invoke(telephony, "getPhoneType", new Class<?>[0]).result);
    }

    @Test
    public void invalidSubscriptionIdIsReplacedButValidIdIsPreserved() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse("region=US\n"), new RecordingLogger());
        SubscriptionFixture subscriptions = new SubscriptionFixture();

        subscriptions.defaultDataSubscriptionId = -1;
        assertEquals(1, hooks.invoke(subscriptions, "getDefaultDataSubscriptionId",
                new Class<?>[0]).result);
        subscriptions.defaultDataSubscriptionId = 42;
        assertEquals(42, hooks.invoke(subscriptions, "getDefaultDataSubscriptionId",
                new Class<?>[0]).result);
    }

    @Test
    public void fakeSimFalseDoesNotInstallPresenceOrCountHooks() throws Exception {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse("region=US\nfakeSim=false\n"),
                new RecordingLogger());

        assertNull(hooks.callbackFor(TelephonyFixture.class, "hasIccCard"));
        assertNull(hooks.callbackFor(TelephonyFixture.class, "getSimState"));
        assertNull(hooks.callbackFor(TelephonyFixture.class, "getPhoneCount"));
        assertNull(hooks.callbackFor(SubscriptionFixture.class,
                "getActiveSubscriptionInfoCount"));
        assertFalse(hooks.classLookups.contains(SUBSCRIPTION_MANAGER));
    }

    @Test
    public void afterCallbacksPreserveOriginalThrowable() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        RegionHooks.install(hooks, RegionConfig.parse("region=US\n"), new RecordingLogger());
        TelephonyFixture telephony = new TelephonyFixture();
        IllegalStateException expected = new IllegalStateException("telephony unavailable");
        telephony.simStateFailure = expected;

        try {
            hooks.invoke(telephony, "getSimState", new Class<?>[0]);
            throw new AssertionError("The original throwable should escape the callback");
        } catch (IllegalStateException actual) {
            assertSame(expected, actual);
        }
    }

    @Test
    public void rejectedHookIsLoggedAndCannotChangeTheOriginalValue() throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        hooks.rejectedMethods.add("getNetworkCountryIso");
        RecordingLogger log = new RecordingLogger();
        RegionHooks.install(hooks, RegionConfig.parse("region=US\nfakeSim=false\n"), log);
        TelephonyFixture telephony = new TelephonyFixture();

        assertEquals("original-network-country",
                hooks.invoke(telephony, "getNetworkCountryIso", new Class<?>[0]).result);
        assertNull(hooks.callbackFor(TelephonyFixture.class, "getNetworkCountryIso"));
        assertTrue(log.contains("getNetworkCountryIso"));
    }

    @Test
    public void missingOlderOptionalApiDoesNotPreventOtherHooks() throws Exception {
        RecordingHookApi hooks = new RecordingHookApi();
        hooks.missingClasses.add(SUBSCRIPTION_MANAGER);
        RecordingLogger log = new RecordingLogger();

        List<HookHandle> installed = RegionHooks.install(hooks,
                RegionConfig.parse("region=US\n"), log);

        assertFalse(installed.isEmpty());
        assertNotNull(hooks.callbackFor(TelephonyFixture.class, "getNetworkCountryIso"));
        assertTrue(log.contains(SUBSCRIPTION_MANAGER));
    }

    private static void assertProfile(String country, String operator, String name)
            throws Throwable {
        RecordingHookApi hooks = new RecordingHookApi();
        String configText = "region=" + country + "\nsimOperator=" + operator
                + "\noperatorName=" + name + "\nnetworkOperator=" + operator
                + "\nnetworkOperatorName=" + name + "\nfakeSim=false\n";
        RegionHooks.install(hooks, RegionConfig.parse(configText), new RecordingLogger());
        TelephonyFixture telephony = new TelephonyFixture();

        assertEquals(country.toLowerCase(java.util.Locale.ROOT),
                hooks.invoke(telephony, "getSimCountryIso", new Class<?>[0]).result);
        assertEquals(country.toLowerCase(java.util.Locale.ROOT),
                hooks.invoke(telephony, "getNetworkCountryIso", new Class<?>[0]).result);
        assertEquals(operator,
                hooks.invoke(telephony, "getSimOperator", new Class<?>[0]).result);
        assertEquals(operator,
                hooks.invoke(telephony, "getNetworkOperator", new Class<?>[0]).result);
        assertEquals(name,
                hooks.invoke(telephony, "getSimOperatorName", new Class<?>[0]).result);
        assertEquals(name,
                hooks.invoke(telephony, "getNetworkOperatorName", new Class<?>[0]).result);
    }

    /** Java fixture exposing public method names used by TelephonyManager. */
    public static class TelephonyFixture {
        String simCountry = "original-sim-country";
        String networkCountry = "original-network-country";
        String simOperator = "original-sim-operator";
        String networkOperator = "original-network-operator";
        String simOperatorName = "original-sim-name";
        String networkOperatorName = "original-network-name";
        boolean hasCard;
        int simState = RegionOverrides.SIM_STATE_ABSENT;
        int phoneCount = 2;
        int activeModemCount = 2;
        int phoneType = RegionOverrides.PHONE_TYPE_NONE;
        int simCarrierId = 17;
        boolean roaming = true;
        int networkCountryCalls;
        int simOperatorCalls;
        RuntimeException simStateFailure;

        public String getSimCountryIso() {
            return simCountry;
        }

        public String getNetworkCountryIso() {
            networkCountryCalls++;
            return networkCountry;
        }

        public String getSimOperator() {
            simOperatorCalls++;
            return simOperator;
        }

        public String getNetworkOperator() {
            return networkOperator;
        }

        public String getSimOperatorName() {
            return simOperatorName;
        }

        public String getNetworkOperatorName() {
            return networkOperatorName;
        }

        public boolean hasIccCard() {
            return hasCard;
        }

        public int getSimState() {
            failIfRequested();
            return simState;
        }

        public int getSimState(int slot) {
            failIfRequested();
            return simState;
        }

        public int getPhoneCount() {
            return phoneCount;
        }

        public int getActiveModemCount() {
            return activeModemCount;
        }

        public int getPhoneType() {
            return phoneType;
        }

        public int getSimCarrierId() {
            return simCarrierId;
        }

        public boolean isNetworkRoaming() {
            return roaming;
        }

        private void failIfRequested() {
            if (simStateFailure != null) {
                throw simStateFailure;
            }
        }
    }

    /** Java fixture exposing public method names used by SubscriptionManager. */
    public static class SubscriptionFixture {
        int activeSubscriptionCount = 2;
        int defaultDataSubscriptionId = 12;

        public int getActiveSubscriptionInfoCount() {
            return activeSubscriptionCount;
        }

        public int getDefaultDataSubscriptionId() {
            return defaultDataSubscriptionId;
        }

        public int getDefaultVoiceSubscriptionId() {
            return 8;
        }

        public int getDefaultSmsSubscriptionId() {
            return 9;
        }

        public int getActiveDataSubscriptionId() {
            return 10;
        }
    }

    /** Records callbacks by reflected target and can execute them around a real fixture call. */
    static final class RecordingHookApi implements dev.moduled.api.HookApi {
        final Map<String, Class<?>> targetClasses = new HashMap<>();
        final Map<Method, HookCallback> callbacks = new LinkedHashMap<>();
        final List<HookHandle> handles = new ArrayList<>();
        final List<String> classLookups = new ArrayList<>();
        final List<String> unhookedTargets = new ArrayList<>();
        final Set<String> missingClasses = new HashSet<>();
        final Set<String> rejectedMethods = new HashSet<>();
        final Set<String> falseUnhookMethods = new HashSet<>();
        final Set<String> throwingUnhookMethods = new HashSet<>();
        boolean available = true;

        RecordingHookApi() {
            targetClasses.put(TELEPHONY_MANAGER, TelephonyFixture.class);
            targetClasses.put(SUBSCRIPTION_MANAGER, SubscriptionFixture.class);
        }

        @Override
        public String backendName() {
            return "region-test";
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public HookResult hook(Member target, HookCallback callback) {
            if (!(target instanceof Method) || callback == null) {
                return HookResult.failed(HookResult.ERR_UNSUPPORTED_TARGET, "invalid target");
            }
            Method method = (Method) target;
            if (rejectedMethods.contains(method.getName())) {
                return HookResult.failed(HookResult.ERR_BACKEND_FAILURE, "rejected by test");
            }
            callbacks.put(method, callback);
            HookHandle handle = new HookHandle() {
                private boolean active = true;

                @Override
                public String targetDescription() {
                    return method.toGenericString();
                }

                @Override
                public boolean unhook() {
                    unhookedTargets.add(method.getName());
                    if (throwingUnhookMethods.contains(method.getName())) {
                        throw new IllegalStateException("test unhook failure");
                    }
                    if (falseUnhookMethods.contains(method.getName()) || !active) {
                        return false;
                    }
                    active = false;
                    callbacks.remove(method);
                    return true;
                }
            };
            handles.add(handle);
            return HookResult.hooked(handle);
        }

        @Override
        public Class<?> findClass(String className) {
            classLookups.add(className);
            return missingClasses.contains(className) ? null : targetClasses.get(className);
        }

        @Override
        public Class<?> findClass(String className, ClassLoader classLoader) {
            return findClass(className);
        }

        HookCallback callbackFor(Class<?> fixtureClass, String methodName,
                                 Class<?>... parameterTypes) throws NoSuchMethodException {
            return callbacks.get(fixtureClass.getMethod(methodName, parameterTypes));
        }

        Invocation invoke(Object fixture, String methodName, Class<?>[] parameterTypes,
                          Object... arguments) throws Throwable {
            Method method = fixture.getClass().getMethod(methodName, parameterTypes);
            HookCallback callback = callbacks.get(method);
            if (callback == null) {
                return new Invocation(invokeOriginal(method, fixture, arguments), true,
                        false, false);
            }

            HookParam param = new HookParam(fixture, arguments);
            callback.before(param);
            boolean immediateBeforeOriginal = param.returnsImmediately();
            boolean originalCalled = false;
            if (!immediateBeforeOriginal) {
                originalCalled = true;
                try {
                    param.setResult(method.invoke(fixture, param.args()));
                    param.clearImmediateReturn();
                } catch (InvocationTargetException e) {
                    param.setThrowable(e.getCause());
                    param.clearImmediateReturn();
                }
            }
            boolean immediateBeforeAfter = param.returnsImmediately();
            callback.after(param);
            if (param.throwable() != null) {
                throw param.throwable();
            }
            return new Invocation(param.result(), originalCalled,
                    immediateBeforeOriginal, immediateBeforeAfter);
        }

        private Object invokeOriginal(Method method, Object fixture, Object[] arguments)
                throws Throwable {
            try {
                return method.invoke(fixture, arguments);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }

    static final class Invocation {
        final Object result;
        final boolean originalCalled;
        final boolean immediateBeforeOriginal;
        final boolean immediateBeforeAfter;

        Invocation(Object result, boolean originalCalled, boolean immediateBeforeOriginal,
                   boolean immediateBeforeAfter) {
            this.result = result;
            this.originalCalled = originalCalled;
            this.immediateBeforeOriginal = immediateBeforeOriginal;
            this.immediateBeforeAfter = immediateBeforeAfter;
        }
    }

    static final class RecordingLogger implements ModuleLogger {
        final List<String> messages = new ArrayList<>();

        @Override
        public void log(Level level, String message) {
            messages.add(level + ": " + message);
        }

        @Override
        public void log(Level level, String message, Throwable throwable) {
            messages.add(level + ": " + message + (throwable == null ? "" : ": " + throwable));
        }

        boolean contains(String fragment) {
            return messages.stream().anyMatch(message -> message.contains(fragment));
        }
    }
}
