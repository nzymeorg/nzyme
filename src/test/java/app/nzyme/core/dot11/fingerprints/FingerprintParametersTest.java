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
     * BSSID filters and saved monitors hold. If this fails because a resolution was changed on purpose, the stored
     * ones have to be calculated again before the expected values here are replaced.
     */
    @Test
    public void testLowerResolutionsAreTheStoredOnes() {
        FingerprintParameters parameters = FingerprintParameters.parse(values()).orElseThrow();

        assertEquals(parameters.fingerprint(FingerprintResolution.MEDIUM), "213932ea919f40e6082c1e399a2dd6151a64480b5bd2c10c40cf1899b34655c2");
        assertEquals(parameters.fingerprint(FingerprintResolution.LOW), "4ced8e78e5b066e992071baa489508b9858f6729448f4992b9af767d4a6faad7");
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
