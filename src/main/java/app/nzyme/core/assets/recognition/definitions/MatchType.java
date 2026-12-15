package app.nzyme.core.assets.recognition.definitions;

import jakarta.annotation.Nullable;

import java.util.Optional;

public enum MatchType {

    EQUALS, PREFIX, SUFFIX, CONTAINS, GLOB;

    public static Optional<MatchType> ofKey(@Nullable String key) {
        if (key == null) {
            return Optional.of(EQUALS);
        }

        for (MatchType m : values()) {
            if (m.name().equalsIgnoreCase(key)) {
                return Optional.of(m);
            }
        }

        return Optional.empty();
    }

    // Both sides are expected in lower case.
    public boolean matches(String pattern, String value) {
        return switch (this) {
            case EQUALS -> value.equals(pattern);
            case PREFIX -> value.startsWith(pattern);
            case SUFFIX -> value.endsWith(pattern);
            case CONTAINS -> value.contains(pattern);
            case GLOB -> glob(pattern, value);
        };
    }

    // Not a regular expression: the patterns come from outside and a value from the network must not be able to
    // make a match expensive.
    static boolean glob(String pattern, String value) {
        int p = 0;
        int v = 0;
        int star = -1;
        int mark = 0;

        while (v < value.length()) {
            if (p < pattern.length() && pattern.charAt(p) == '*') {
                star = p++;
                mark = v;
            } else if (p < pattern.length() && pattern.charAt(p) == value.charAt(v)) {
                p++;
                v++;
            } else if (star >= 0) {
                p = star + 1;
                v = ++mark;
            } else {
                return false;
            }
        }

        while (p < pattern.length() && pattern.charAt(p) == '*') {
            p++;
        }

        return p == pattern.length();
    }

}
