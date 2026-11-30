package dev.moduled.region;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Locale;
import org.junit.Test;

/** ТЗ §16.2: разбор конфига региона, терпимость к пустому и частичному вводу. */
public class RegionConfigTest {

    @Test
    public void parsesFullConfig() {
        RegionConfig config = RegionConfig.parse(
                "# комментарий\nregion=us\nlanguage=EN\nsimCountry=gb\nverifyServerResponse=true\n");
        assertEquals("US", config.region);
        assertEquals("en", config.language);
        assertEquals("GB", config.simCountry);
        assertEquals("23430", config.simOperator);
        assertEquals("EE", config.operatorName);
        assertEquals("310410", config.networkOperator);
        assertEquals("AT&T", config.networkOperatorName);
        assertTrue(config.verifyServerResponse);
        assertTrue(config.unknownKeys.isEmpty());
        assertFalse(config.isEmpty());
        assertEquals("en", config.locale().getLanguage());
        assertEquals("US", config.locale().getCountry());
    }

    @Test
    public void emptyConfigIsAllowed() {
        RegionConfig config = RegionConfig.parse("");
        assertTrue(config.isEmpty());
        RegionConfig nullConfig = RegionConfig.parse(null);
        assertTrue(nullConfig.isEmpty());
    }

    @Test
    public void unknownKeysAreReportedNotDropped() {
        RegionConfig config = RegionConfig.parse("region=US\nipAddress=1.2.3.4\ngps=59.33,18.07\n");
        assertEquals("US", config.region);
        assertTrue(config.unknownKeys.containsKey("ipAddress"));
        assertTrue(config.unknownKeys.containsKey("gps"));
    }

    @Test
    public void malformedLinesDoNotBreakParsing() {
        RegionConfig config = RegionConfig.parse("=novalue\nregion=SE\nbroken-line\nlanguage=sv");
        assertEquals("SE", config.region);
        assertEquals("sv", config.language);
        assertTrue(config.unknownKeys.containsKey("broken-line"));
    }

    @Test
    public void unknownCountryRequiresIndependentOperatorValuesForEachSide() {
        RegionConfig networkOnly = RegionConfig.parse(
                "region=zz\nnetworkOperator=00103\nnetworkOperatorName=TestNet\n");
        assertEquals("", networkOnly.effectiveSimCountry());
        assertEquals("zz", networkOnly.networkCountry());
        assertEquals("", networkOnly.simOperator);
        assertEquals("00103", networkOnly.networkOperator);
        assertFalse(networkOnly.fakeSimEnabled());

        RegionConfig bothSides = RegionConfig.parse(
                "region=zz\nsimOperator=00103\noperatorName=TestSIM\n"
                        + "networkOperator=00104\nnetworkOperatorName=TestNet\n");
        assertEquals("zz", bothSides.effectiveSimCountry());
        assertEquals("zz", bothSides.networkCountry());
        assertTrue(bothSides.fakeSimEnabled());
    }

    @Test
    public void localeChangesOnlyWhenLanguageIsExplicitlyConfigured() {
        RegionConfig regionOnly = RegionConfig.parse("region=US\n");
        assertEquals(Locale.getDefault(), regionOnly.locale());
        RegionConfig languageOnly = RegionConfig.parse("language=fr\n");
        assertEquals("fr", languageOnly.locale().getLanguage());
        assertEquals(Locale.getDefault().getCountry(), languageOnly.locale().getCountry());
    }

    @Test
    public void malformedEnableFlagFailsClosed() {
        RegionConfig config = RegionConfig.parse("region=US\nenabled=treu\n");
        assertFalse(config.enabled);
        assertTrue(config.unknownKeys.containsKey(RegionConfig.KEY_ENABLED));
    }
}
