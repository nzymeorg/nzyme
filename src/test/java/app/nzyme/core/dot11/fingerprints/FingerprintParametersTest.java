package app.nzyme.core.dot11.fingerprints;

import com.google.common.collect.Maps;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

public class FingerprintParametersTest {

    // The tap has a test with the same values and the same fingerprint: fingerprint_is_the_one_the_node_calculates.
    private static final String FINGERPRINT = "d429cd684ee5c20cd342fd1f074bbadd7decd15d54bc68ad6475e972e9dca051";

    private static Map<String, String> values() {
        Map<String, String> values = Maps.newHashMap();
        values.put("infrastructure_type", "01");
        values.put("privacy", "01");
        values.put("short_preamble", "00");
        values.put("pbcc", "00");
        values.put("channel_agility", "00");
        values.put("short_slot_time", "01");
        values.put("dsss_ofdm", "00");
        values.put("supported_rates", "82848b96");
        values.put("extended_supported_rates", "3048606c");
        values.put("ht_capabilities", "ad01".repeat(13));
        values.put("vht_capabilities", "b2018033eaff0000eaff0000");
        values.put("he_capabilities", "23010203");
        values.put("extended_capabilities", "0400080000000040");
        values.put("wps", "01");
        values.put("security", "30140100000fac040100000fac040100000fac020c00" + "f40120" + "3603a1b201");

        return values;
    }

    @Test
    public void testFingerprintIsTheOneTheTapCalculates() {
        assertEquals(FingerprintParameters.parse(values()).orElseThrow().fingerprint(FingerprintResolution.HIGH), FINGERPRINT);
        assertTrue(FingerprintParameters.parseFor(FINGERPRINT, values()).isPresent());
    }

    /*
     * Fingerprints at the lower resolutions are stored with every parameter set (dot11_fingerprints) and are what
     * BSSID filters and saved monitors hold. If this fails because a resolution was changed on purpose, a change set
     * has to clear the stored ones of that resolution before the expected values here are replaced.
     */
    @Test
    public void testLowerResolutionsAreTheStoredOnes() {
        FingerprintParameters parameters = FingerprintParameters.parse(values()).orElseThrow();

        assertEquals(parameters.fingerprint(FingerprintResolution.MEDIUM), "383ef5653e2480abce2f08e77d8de0a7dbd46aa86bd0f8fe7774cce4e87fffaf");
        assertEquals(parameters.fingerprint(FingerprintResolution.LOW), "4ced8e78e5b066e992071baa489508b9858f6729448f4992b9af767d4a6faad7");
    }

    private static FingerprintParameters with(String parameter, String value) {
        Map<String, String> values = values();
        values.put(parameter, value);

        return FingerprintParameters.parse(values).orElseThrow();
    }

    private static String htCapabilities(int first, int second, int mcs32) {
        return String.format("%02x%02x03ffff0000%02x", first, second, mcs32) + "00".repeat(18);
    }

    @Test
    public void testMediumLeavesOutFieldsOfElements() {
        FingerprintParameters parameters = with("ht_capabilities", htCapabilities(0xad, 0x09, 0x00));

        List<Map.Entry<String, String>> sameAtMedium = List.of(
                // Supported channel width, SM power save, short guard interval for 40 MHz, DSSS/CCK in 40 MHz, MCS 32.
                Map.entry("ht_capabilities", htCapabilities(0xe3, 0x19, 0x01)),
                Map.entry("short_slot_time", "00"),
                Map.entry("short_preamble", "01"),
                Map.entry("wps", "00"),
                Map.entry("vht_capabilities", "b2e18033eaff0000eaff0000"),
                Map.entry("extended_capabilities", "0500080000000040")
        );

        for (Map.Entry<String, String> change : sameAtMedium) {
            FingerprintParameters changed = changed(parameters, change.getKey(), change.getValue());

            assertFalse(parameters.matches(changed, FingerprintResolution.HIGH), change.getValue());
            assertTrue(parameters.matches(changed, FingerprintResolution.MEDIUM), change.getValue());
            assertTrue(parameters.matches(changed, FingerprintResolution.LOW), change.getValue());
            assertEquals(parameters.differences(changed, FingerprintResolution.MEDIUM), List.of(), change.getValue());
            assertEquals(parameters.differences(changed).size(), 1, change.getValue());
        }

        List<Map.Entry<String, String>> differentAtMedium = List.of(
                // LDPC coding, 40 MHz intolerant, MCS 33.
                Map.entry("ht_capabilities", htCapabilities(0xac, 0x09, 0x00)),
                Map.entry("ht_capabilities", htCapabilities(0xad, 0x49, 0x00)),
                Map.entry("ht_capabilities", htCapabilities(0xad, 0x09, 0x02)),
                Map.entry("vht_capabilities", "b2118033eaff0000eaff0000"),
                Map.entry("extended_capabilities", "0600080000000040"),
                Map.entry("he_capabilities", "23090203")
        );

        for (Map.Entry<String, String> change : differentAtMedium) {
            FingerprintParameters changed = changed(parameters, change.getKey(), change.getValue());

            assertFalse(parameters.matches(changed, FingerprintResolution.MEDIUM), change.getValue());
            assertEquals(parameters.differences(changed, FingerprintResolution.MEDIUM),
                    List.of(FingerprintParameter.ofId(change.getKey()).orElseThrow()), change.getValue());
            assertTrue(parameters.matches(changed, FingerprintResolution.LOW), change.getValue());
        }
    }

    private static FingerprintParameters changed(FingerprintParameters parameters, String parameter, String value) {
        Map<String, String> values = Maps.newHashMap(parameters.hexValues());
        values.put(parameter, value);

        return FingerprintParameters.parse(values).orElseThrow();
    }

    @Test
    public void testMediumLeavesOutHeFieldsBehindTheExtensionNumber() {
        FingerprintParameters parameters = with("he_capabilities", "230d01081a400000604c881fc1839c010800fafffaff191cc771");

        // TWT responder support and 40 MHz channel width in 2.4 GHz.
        FingerprintParameters same = with("he_capabilities", "230901081a400002604c881fc1839c010800fafffaff191cc771");
        assertFalse(parameters.matches(same, FingerprintResolution.HIGH));
        assertTrue(parameters.matches(same, FingerprintResolution.MEDIUM));

        FingerprintParameters other = with("he_capabilities", "230d01081a400004604c881fc1839c010800fafffaff191cc771");
        assertFalse(parameters.matches(other, FingerprintResolution.MEDIUM));
        assertTrue(parameters.matches(other, FingerprintResolution.LOW));
    }

    @Test
    public void testExtendedCapabilitiesThatSetNothingAreNoElementAtMedium() {
        FingerprintParameters none = with("extended_capabilities", "");
        FingerprintParameters zero = with("extended_capabilities", "0000000000000000");
        FingerprintParameters coexistenceOnly = with("extended_capabilities", "0100000000000000");
        FingerprintParameters other = with("extended_capabilities", "0000000000000040");

        assertFalse(none.matches(zero, FingerprintResolution.HIGH));
        assertTrue(none.matches(zero, FingerprintResolution.MEDIUM));
        assertTrue(none.matches(coexistenceOnly, FingerprintResolution.MEDIUM));
        assertFalse(none.matches(other, FingerprintResolution.MEDIUM));
        assertEquals(none.value(FingerprintParameter.EXTENDED_CAPABILITIES, FingerprintResolution.MEDIUM).length, 0);
        assertEquals(zero.value(FingerprintParameter.EXTENDED_CAPABILITIES, FingerprintResolution.MEDIUM).length, 0);

        assertFalse(with("ht_capabilities", "").matches(with("ht_capabilities", "00".repeat(26)), FingerprintResolution.MEDIUM));
    }

    @Test
    public void testResolutionDoesNotChangeTheStoredValue() {
        FingerprintParameters parameters = FingerprintParameters.parse(values()).orElseThrow();
        String before = parameters.hexValue(FingerprintParameter.HT_CAPABILITIES);

        parameters.fingerprint(FingerprintResolution.MEDIUM);
        parameters.value(FingerprintParameter.HT_CAPABILITIES, FingerprintResolution.MEDIUM)[0] = 0;

        assertEquals(parameters.hexValue(FingerprintParameter.HT_CAPABILITIES), before);
        assertEquals(parameters.fingerprint(FingerprintResolution.HIGH), FINGERPRINT);
    }

    @Test
    public void testEveryLowerResolutionLeavesOutWhatTheHigherOneDoes() {
        FingerprintResolution[] resolutions = FingerprintResolution.values();
        for (int i = 1; i < resolutions.length; i++) {
            FingerprintResolution higher = resolutions[i - 1];
            FingerprintResolution lower = resolutions[i];

            assertTrue(lower.excluded().containsAll(higher.excluded()), lower.name());
            assertTrue(lower.excluded().containsAll(higher.noneIfZero()) || lower.noneIfZero().containsAll(higher.noneIfZero()), lower.name());
            for (FingerprintResolution.ExcludedField field : higher.excludedFields()) {
                assertTrue(lower.excluded().contains(field.parameter()) || lower.excludedFields().contains(field), field.title());
            }
        }
    }

    @Test
    public void testParametersThatAreNotThoseOfTheFingerprintAreRefused() {
        Map<String, String> changed = values();
        changed.put("wps", "00");
        assertFalse(FingerprintParameters.parseFor(FINGERPRINT, changed).isPresent());

        Map<String, String> incomplete = values();
        incomplete.remove("security");
        assertFalse(FingerprintParameters.parse(incomplete).isPresent());

        Map<String, String> notHex = values();
        notHex.put("supported_rates", "zz");
        assertFalse(FingerprintParameters.parse(notHex).isPresent());

        Map<String, String> tooLong = values();
        tooLong.put("ht_capabilities", "00".repeat(256));
        assertFalse(FingerprintParameters.parse(tooLong).isPresent());
    }

    @Test
    public void testSecurityElementsAreDecodedWithTheirHeaders() {
        byte[] security = FingerprintParameters.parse(values()).orElseThrow().value(FingerprintParameter.SECURITY);
        List<FingerprintParameterDecoder.Field> fields = FingerprintParameterDecoder.fields(FingerprintParameter.SECURITY, security);

        assertEquals(fields.get(0), new FingerprintParameterDecoder.Field("Length", "30 bytes"));
        assertTrue(fields.contains(new FingerprintParameterDecoder.Field("RSN Extension", "20")));
        assertTrue(fields.contains(new FingerprintParameterDecoder.Field("Mobility Domain", "a1b201")));

        byte[] overrides = new byte[]{(byte) 221, 10, 0x50, 0x6f, (byte) 0x9a, 0x28, 1, 0, 0x00, 0x0f, (byte) 0xac, 4,
                (byte) 221, 5, 0x50, 0x6f, (byte) 0x9a, 0x2a, 0x20};
        List<FingerprintParameterDecoder.Field> overrideFields = FingerprintParameterDecoder.fields(FingerprintParameter.SECURITY, overrides);
        assertEquals(overrideFields.get(1), new FingerprintParameterDecoder.Field("RSN Override: Group Cipher", "CCMP-128"));
        assertEquals(overrideFields.get(2), new FingerprintParameterDecoder.Field("RSN Extension Override", "20"));
        assertEquals(fields.get(1), new FingerprintParameterDecoder.Field("RSN: Group Cipher", "CCMP-128"));
        assertEquals(fields.get(3), new FingerprintParameterDecoder.Field("RSN: Key Management", "PSK"));
        assertTrue(fields.stream().noneMatch(field -> field.name().equals("Not Decoded")));

        // An element that ends early is shown as it is, and what follows it is still read.
        byte[] cut = new byte[]{48, 2, 1, 0, (byte) 221, 6, 0x00, 0x50, (byte) 0xf2, 1, 1, 0};
        List<FingerprintParameterDecoder.Field> cutFields = FingerprintParameterDecoder.fields(FingerprintParameter.SECURITY, cut);
        assertEquals(cutFields.get(1), new FingerprintParameterDecoder.Field("RSN: Further Fields", "0100"));
        assertEquals(cutFields.get(2), new FingerprintParameterDecoder.Field("WPA: Further Fields", "0100"));

        byte[] unknown = new byte[]{7, 1, 0};
        assertEquals(FingerprintParameterDecoder.fields(FingerprintParameter.SECURITY, unknown).get(1),
                new FingerprintParameterDecoder.Field("Not Decoded", "070100"));
    }

    @Test
    public void testUnnamedExtendedCapabilityBitsAreOneField() {
        byte[] all = new byte[255];
        java.util.Arrays.fill(all, (byte) 0xff);
        List<FingerprintParameterDecoder.Field> fields = FingerprintParameterDecoder.fields(FingerprintParameter.EXTENDED_CAPABILITIES, all);

        assertTrue(fields.size() < 100);
        assertTrue(fields.get(fields.size() - 1).name().equals(FingerprintParameterDecoder.UNNAMED_BITS));
        assertTrue(fields.get(fields.size() - 1).value().endsWith(" more"));
    }

}
