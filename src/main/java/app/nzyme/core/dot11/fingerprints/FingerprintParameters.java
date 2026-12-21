package app.nzyme.core.dot11.fingerprints;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import com.google.common.io.BaseEncoding;
import jakarta.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

public class FingerprintParameters {

    // Of all values of a fingerprint together. The tap reports no set that is larger.
    public static final int MAX_SIZE = 1024;

    private static final Pattern FINGERPRINT = Pattern.compile("^[0-9a-f]{64}$");
    private static final String SHARED_PREFIX = "nzyme-fingerprint";
    private static final BaseEncoding HEX = BaseEncoding.base16().lowerCase();

    private final EnumMap<FingerprintParameter, byte[]> values;

    private FingerprintParameters(EnumMap<FingerprintParameter, byte[]> values) {
        this.values = values;
    }

    public static boolean isFingerprint(String fingerprint) {
        return fingerprint != null && FINGERPRINT.matcher(fingerprint).matches();
    }

    // Empty for anything that is not a complete set of values a tap can have built.
    public static Optional<FingerprintParameters> parse(Map<String, String> hexValues) {
        if (hexValues == null || hexValues.size() != FingerprintParameter.values().length) {
            return Optional.empty();
        }

        EnumMap<FingerprintParameter, byte[]> values = new EnumMap<>(FingerprintParameter.class);
        int size = 0;
        for (FingerprintParameter parameter : FingerprintParameter.values()) {
            String hex = hexValues.get(parameter.id());
            if (hex == null || hex.length() > parameter.maxLength() * 2 || !HEX.canDecode(hex)) {
                return Optional.empty();
            }

            byte[] value = HEX.decode(hex);
            if (parameter.maxLength() == 1 && value.length != 1) {
                return Optional.empty();
            }

            size += value.length;
            values.put(parameter, value);
        }

        if (size > MAX_SIZE) {
            return Optional.empty();
        }

        return Optional.of(new FingerprintParameters(values));
    }

    // Only parameters whose values hash to the fingerprint they were reported for are kept.
    public static Optional<FingerprintParameters> parseFor(String fingerprint, Map<String, String> hexValues) {
        if (!isFingerprint(fingerprint)) {
            return Optional.empty();
        }

        return parse(hexValues).filter(parameters -> parameters.fingerprint(FingerprintResolution.HIGH).equals(fingerprint));
    }

    /*
     * The fingerprint and its values in the order they are hashed, as text that survives a mail or a ticket: no
     * quotes, no characters that a text editor replaces.
     */
    public String shareable() {
        List<String> hexValues = Lists.newArrayList();
        for (FingerprintParameter parameter : FingerprintParameter.values()) {
            hexValues.add(hexValue(parameter));
        }

        return SHARED_PREFIX + "[" + fingerprint(FingerprintResolution.HIGH) + ":" + String.join(".", hexValues) + "]";
    }

    // As the tap hashes: every value behind its length as 32 bits, little-endian.
    public String fingerprint(FingerprintResolution resolution) {
        Hasher hasher = Hashing.sha256().newHasher();

        for (FingerprintParameter parameter : FingerprintParameter.values()) {
            byte[] value = value(parameter, resolution);
            if (value != null) {
                hasher.putBytes(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value.length).array());
                hasher.putBytes(value);
            }
        }

        return hasher.hash().toString();
    }

    public byte[] value(FingerprintParameter parameter) {
        return values.get(parameter);
    }

    @Nullable
    public byte[] value(FingerprintParameter parameter, FingerprintResolution resolution) {
        return resolution.valueOf(parameter, values.get(parameter));
    }

    public String hexValue(FingerprintParameter parameter) {
        return HEX.encode(values.get(parameter));
    }

    public Map<String, String> hexValues() {
        Map<String, String> hexValues = Maps.newLinkedHashMap();
        for (FingerprintParameter parameter : FingerprintParameter.values()) {
            hexValues.put(parameter.id(), hexValue(parameter));
        }

        return hexValues;
    }

    public List<FingerprintParameter> differences(FingerprintParameters other) {
        return differences(other, FingerprintResolution.HIGH);
    }

    public List<FingerprintParameter> differences(FingerprintParameters other, FingerprintResolution resolution) {
        List<FingerprintParameter> differences = Lists.newArrayList();
        for (FingerprintParameter parameter : FingerprintParameter.values()) {
            if (!Arrays.equals(value(parameter, resolution), other.value(parameter, resolution))) {
                differences.add(parameter);
            }
        }

        return differences;
    }

    // The lowest resolution at which both are still the same fingerprint is the last one that is true here.
    public boolean matches(FingerprintParameters other, FingerprintResolution resolution) {
        return fingerprint(resolution).equals(other.fingerprint(resolution));
    }

}
