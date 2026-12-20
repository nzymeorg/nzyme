package app.nzyme.core.dot11.monitoring;

import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;

import java.util.Map;
import java.util.regex.Pattern;

// A code is kept as it was sent, in the case it was sent in.
public final class CountryCodes {

    public static final String NONE = "NONE";
    public static final String INVALID = "INVALID";

    // A tap reports no more codes per network.
    public static final int MAX_CODES = 8;

    public static final int MAX_EXPECTED_OF_NETWORK = 32;

    private static final long MAX_FRAMES = 1_000_000_000L;

    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9]{2}$");

    private CountryCodes() {}

    public static boolean isCode(@Nullable String value) {
        return value != null && CODE.matcher(value).matches();
    }

    public static boolean isValue(@Nullable String value) {
        return isCode(value) || NONE.equals(value) || INVALID.equals(value);
    }

    public static Map<String, Long> observed(@Nullable Map<String, Long> reported, @Nullable Long framesWithout) {
        Map<String, Long> counted = Maps.newHashMap();

        if (reported != null) {
            reported.entrySet().stream()
                    .filter(e -> e.getValue() != null && e.getValue() > 0)
                    .limit(MAX_CODES)
                    .forEach(e -> counted.merge(isCode(e.getKey()) ? e.getKey() : INVALID,
                            Math.min(e.getValue(), MAX_FRAMES), CountryCodes::add));
        }

        if (framesWithout != null && framesWithout > 0) {
            counted.put(NONE, Math.min(framesWithout, MAX_FRAMES));
        }

        Map<String, Long> observed = Maps.newLinkedHashMap();
        counted.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> observed.put(e.getKey(), e.getValue()));

        return observed;
    }

    private static long add(long a, long b) {
        return Math.min(a + b, MAX_FRAMES);
    }

}
