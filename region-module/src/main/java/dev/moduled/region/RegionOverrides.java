package dev.moduled.region;

/** Pure result mapping for the public Android telephony APIs used by TikTok. */
final class RegionOverrides {

    static final int SIM_STATE_UNKNOWN = 0;
    static final int SIM_STATE_ABSENT = 1;
    static final int SIM_STATE_READY = 5;
    static final int PHONE_TYPE_NONE = 0;
    static final int PHONE_TYPE_GSM = 1;
    static final int INVALID_SUBSCRIPTION_ID = -1;
    static final int UNKNOWN_CARRIER_ID = -1;

    private RegionOverrides() {
    }

    static Object rewrite(String method, Object original, Object[] args,
                          RegionConfig config) {
        return rewrite(method, original, args, config, false);
    }

    static Object rewrite(String method, Object original, Object[] args,
                          RegionConfig config, boolean realCardPresent) {
        if (config == null || !config.enabled) {
            return original;
        }
        switch (method) {
            case "getSimCountryIso":
                return config.effectiveSimCountry().isEmpty()
                        ? original : config.effectiveSimCountry();
            case "getNetworkCountryIso":
                return config.networkCountry().isEmpty() ? original : config.networkCountry();
            case "getSimOperator":
                return config.simOperator.isEmpty() ? original : config.simOperator;
            case "getNetworkOperator":
                return config.networkOperator.isEmpty() ? original : config.networkOperator;
            case "getSimOperatorName":
                return config.operatorName.isEmpty() ? original : config.operatorName;
            case "getNetworkOperatorName":
                return config.networkOperatorName.isEmpty() ? original
                        : config.networkOperatorName;
            case "isNetworkRoaming":
                if (config.networkRoamingConfigured) {
                    return config.networkRoaming;
                }
                return config.fakeSimEnabled() ? config.networkRoaming : original;
            case "hasIccCard":
                return config.fakeSimEnabled() && Boolean.FALSE.equals(original)
                        ? Boolean.TRUE : original;
            case "getSimState":
                if (!config.fakeSimEnabled() || realCardPresent
                        || !(original instanceof Number)) {
                    return original;
                }
                int slot = args != null && args.length > 0 && args[0] instanceof Number
                        ? ((Number) args[0]).intValue() : 0;
                int state = ((Number) original).intValue();
                if (state != SIM_STATE_UNKNOWN && state != SIM_STATE_ABSENT) {
                    return original;
                }
                return slot == 0 ? SIM_STATE_READY : SIM_STATE_UNKNOWN;
            case "getPhoneCount":
            case "getActiveModemCount":
            case "getActiveSubscriptionInfoCount":
                if (realCardPresent && !"getActiveSubscriptionInfoCount".equals(method)) {
                    return original;
                }
                return config.fakeSimEnabled() && original instanceof Number
                        && ((Number) original).intValue() == 0 ? 1 : original;
            case "getPhoneType":
                if (realCardPresent) {
                    return original;
                }
                return config.fakeSimEnabled() && original instanceof Number
                        && ((Number) original).intValue() == PHONE_TYPE_NONE
                        ? PHONE_TYPE_GSM : original;
            case "getDefaultDataSubscriptionId":
            case "getDefaultVoiceSubscriptionId":
            case "getDefaultSmsSubscriptionId":
            case "getActiveDataSubscriptionId":
                return config.fakeSimEnabled() && original instanceof Number
                        && ((Number) original).intValue() == INVALID_SUBSCRIPTION_ID
                        ? 1 : original;
            case "getSimCarrierId":
                return config.fakeSimEnabled() ? UNKNOWN_CARRIER_ID : original;
            default:
                return original;
        }
    }
}
