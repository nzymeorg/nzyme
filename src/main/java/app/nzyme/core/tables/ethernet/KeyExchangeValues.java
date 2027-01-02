package app.nzyme.core.tables.ethernet;

import jakarta.annotation.Nullable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class KeyExchangeValues {

    private static final Pattern DH_GROUP_NAME = Pattern.compile("[a-z]{1,16}([0-9]{1,5})(s[0-9]{1,5})?");
    private static final int MAX_PRIME_BITS = 65_536;
    private static final int MAX_REGISTRY_NUMBER = 0xFFFF;

    // The name of a well-known group holds the size of its prime, like modp2048s256. A name for another size is none.
    @Nullable
    public static String dhGroupName(@Nullable String name, @Nullable Number bits) {
        if (name == null || primeBits(bits) == null) {
            return null;
        }

        Matcher matcher = DH_GROUP_NAME.matcher(name);

        return matcher.matches() && Integer.parseInt(matcher.group(1)) == bits.intValue() ? name : null;
    }

    @Nullable
    public static Integer primeBits(@Nullable Number bits) {
        return bits != null && bits.longValue() > 0 && bits.longValue() <= MAX_PRIME_BITS ? bits.intValue() : null;
    }

    @Nullable
    public static Integer registryNumber(@Nullable Integer number) {
        return number != null && number >= 0 && number <= MAX_REGISTRY_NUMBER ? number : null;
    }

}
