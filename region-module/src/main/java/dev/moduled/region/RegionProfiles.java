package dev.moduled.region;

/**
 * Country/operator reference profiles for the Android telephony overrides.
 * Source data: MargyT, pinned at
 * https://git.narez.xyz/narezany/MargyT/src/commit/c07936c617c41e37873fe5003a699c98ee3996bc/inject/java/cat/narezany/margyt/Margy.java
 * The records below are transcribed facts; this class is an independent Java
 * implementation and does not copy MargyT's source structure.
 */
final class RegionProfiles {

    static final class Profile {
        final String country;
        final String operator;
        final String operatorName;

        private Profile(String country, String operator, String operatorName) {
            this.country = country;
            this.operator = operator;
            this.operatorName = operatorName;
        }
    }

    private static final Profile[] PROFILES = {
            new Profile("nl", "20408", "KPN"),
            new Profile("us", "310410", "AT&T"),
            new Profile("gb", "23430", "EE"),
            new Profile("de", "26201", "Telekom"),
            new Profile("fr", "20801", "Orange"),
            new Profile("es", "21401", "Movistar"),
            new Profile("it", "22201", "TIM"),
            new Profile("se", "24001", "Telia"),
            new Profile("pl", "26003", "Orange"),
            new Profile("ua", "25503", "Kyivstar"),
            new Profile("kz", "40101", "Beeline"),
            new Profile("ru", "25001", "MTS"),
            new Profile("tr", "28601", "Turkcell"),
            new Profile("br", "72406", "Vivo"),
            new Profile("mx", "33403", "Telcel"),
            new Profile("ca", "302220", "Telus"),
            new Profile("au", "50501", "Telstra"),
            new Profile("jp", "44010", "NTT Docomo"),
            new Profile("kr", "45005", "SK Telecom"),
            new Profile("in", "40410", "Airtel"),
            new Profile("id", "51010", "Telkomsel"),
            new Profile("vn", "45201", "Viettel"),
            new Profile("th", "52001", "AIS"),
            new Profile("ph", "51502", "Globe"),
            new Profile("by", "25701", "A1"),
            new Profile("md", "25901", "Orange"),
            new Profile("ge", "28201", "Geocell"),
            new Profile("am", "28301", "Beeline"),
            new Profile("az", "40001", "Azercell"),
            new Profile("uz", "43404", "Beeline"),
            new Profile("kg", "43701", "Beeline"),
            new Profile("tj", "43601", "Babilon"),
            new Profile("lt", "24601", "Telia"),
            new Profile("lv", "24701", "LMT"),
            new Profile("ee", "24801", "Telia"),
            new Profile("fi", "24491", "Elisa"),
            new Profile("no", "24201", "Telenor"),
            new Profile("dk", "23801", "TDC"),
            new Profile("ie", "27201", "Vodafone"),
            new Profile("pt", "26801", "Vodafone"),
            new Profile("gr", "20201", "Cosmote"),
            new Profile("cz", "23001", "T-Mobile"),
            new Profile("sk", "23101", "Orange"),
            new Profile("hu", "21630", "Telekom"),
            new Profile("ro", "22601", "Vodafone"),
            new Profile("bg", "28401", "A1"),
            new Profile("rs", "22003", "Telekom"),
            new Profile("hr", "21901", "T-Mobile"),
            new Profile("at", "23201", "A1"),
            new Profile("ch", "22801", "Swisscom"),
            new Profile("be", "20601", "Proximus"),
            new Profile("il", "42501", "Partner"),
            new Profile("ae", "42402", "Etisalat"),
            new Profile("sa", "42001", "STC"),
            new Profile("eg", "60201", "Orange"),
            new Profile("za", "65510", "Vodacom"),
            new Profile("ng", "62130", "MTN"),
            new Profile("ar", "72234", "Personal"),
            new Profile("cl", "73001", "Entel"),
            new Profile("co", "73201", "Claro"),
            new Profile("pe", "71606", "Movistar"),
            new Profile("nz", "53001", "Vodafone"),
            new Profile("my", "50212", "Maxis"),
            new Profile("sg", "52501", "Singtel"),
            new Profile("pk", "41001", "Mobilink"),
            new Profile("bd", "47001", "Grameenphone"),
            new Profile("cn", "46000", "China Mobile"),
            new Profile("tw", "46692", "Chunghwa"),
            new Profile("hk", "45400", "CSL"),
            new Profile("mo", "45501", "CTM"),
            new Profile("mn", "42899", "Mobicom"),
            new Profile("lk", "41302", "Dialog"),
            new Profile("np", "42901", "Nepal Telecom"),
            new Profile("mm", "41401", "MPT"),
            new Profile("kh", "45601", "Cellcard"),
            new Profile("la", "45701", "LTC"),
            new Profile("af", "41201", "AWCC"),
            new Profile("ir", "43211", "MCI"),
            new Profile("iq", "41820", "Zain"),
            new Profile("jo", "41601", "Zain"),
            new Profile("lb", "41501", "Alfa"),
            new Profile("sy", "41701", "Syriatel"),
            new Profile("kw", "41902", "Zain"),
            new Profile("qa", "42701", "Ooredoo"),
            new Profile("bh", "42601", "Batelco"),
            new Profile("om", "42202", "Omantel"),
            new Profile("ye", "42101", "SabaFon"),
            new Profile("cy", "28001", "Cytamobile"),
            new Profile("mt", "27801", "Vodafone"),
            new Profile("is", "27401", "Siminn"),
            new Profile("lu", "27001", "POST"),
            new Profile("si", "29341", "Telekom"),
            new Profile("ba", "21890", "BH Telecom"),
            new Profile("me", "29701", "One"),
            new Profile("mk", "29401", "Telekom"),
            new Profile("al", "27601", "One"),
            new Profile("ma", "60400", "Orange"),
            new Profile("dz", "60301", "Mobilis"),
            new Profile("tn", "60502", "Tunisie Telecom"),
            new Profile("ly", "60600", "Libyana"),
            new Profile("sd", "63401", "Zain"),
            new Profile("et", "63601", "Ethio Telecom"),
            new Profile("ke", "63902", "Safaricom"),
            new Profile("tz", "64004", "Vodacom"),
            new Profile("ug", "64101", "Airtel"),
            new Profile("rw", "63510", "MTN"),
            new Profile("gh", "62001", "MTN"),
            new Profile("ci", "61203", "Orange"),
            new Profile("sn", "60801", "Orange"),
            new Profile("cm", "62401", "MTN"),
            new Profile("ao", "63102", "Unitel"),
            new Profile("zm", "64501", "Airtel"),
            new Profile("zw", "64804", "Econet"),
            new Profile("mz", "64304", "Vodacom"),
            new Profile("mg", "64604", "Telma"),
            new Profile("cd", "63001", "Vodacom"),
            new Profile("ve", "73404", "Movistar"),
            new Profile("ec", "74000", "Movistar"),
            new Profile("bo", "73602", "Entel"),
            new Profile("py", "74402", "Claro"),
            new Profile("uy", "74801", "Antel"),
            new Profile("cr", "71201", "Kolbi"),
            new Profile("pa", "71401", "+Movil"),
            new Profile("gt", "70401", "Claro"),
            new Profile("hn", "70802", "Tigo"),
            new Profile("sv", "70601", "Claro"),
            new Profile("ni", "71021", "Claro"),
            new Profile("do", "37002", "Claro"),
            new Profile("cu", "36801", "Cubacel"),
            new Profile("jm", "338050", "Digicel"),
            new Profile("pr", "330110", "Claro"),
            new Profile("tt", "37412", "bmobile"),
            new Profile("fj", "54201", "Vodafone"),
            new Profile("pg", "53703", "Digicel"),
            new Profile("tm", "43801", "MTS"),
            new Profile("mv", "47201", "Dhiraagu"),
            new Profile("bt", "40211", "B-Mobile"),
            new Profile("bn", "52811", "DST"),
            new Profile("gl", "29001", "Tusass"),
            new Profile("ad", "21303", "Andorra Telecom"),
            new Profile("mc", "21201", "Monaco Telecom"),
            new Profile("li", "29501", "Swisscom"),
            new Profile("sm", "29201", "TIM")
    };

    private RegionProfiles() {
    }

    static Profile find(String country) {
        if (country == null || country.length() != 2) {
            return null;
        }
        char first = asciiLower(country.charAt(0));
        char second = asciiLower(country.charAt(1));
        if (!isAsciiLetter(first) || !isAsciiLetter(second)) {
            return null;
        }
        for (Profile profile : PROFILES) {
            if (profile.country.charAt(0) == first
                    && profile.country.charAt(1) == second) {
                return profile;
            }
        }
        return null;
    }

    private static char asciiLower(char value) {
        return value >= 'A' && value <= 'Z' ? (char) (value + ('a' - 'A')) : value;
    }

    private static boolean isAsciiLetter(char value) {
        return value >= 'a' && value <= 'z';
    }
}
