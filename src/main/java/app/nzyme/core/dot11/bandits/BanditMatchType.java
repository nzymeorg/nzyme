package app.nzyme.core.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.annotation.Nullable;

import java.util.Locale;
import java.util.Optional;

public enum BanditMatchType {

    EQUALS("Equals"),
    PREFIX("Starts with"),
    SUFFIX("Ends with"),
    CONTAINS("Contains"),
    GLOB("Matches pattern"),
    REGEX("Matches regular expression");

    private final String title;

    BanditMatchType(String title) {
        this.title = title;
    }

    @JsonValue
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String title() {
        return title;
    }

    public static Optional<BanditMatchType> ofKey(@Nullable String key) {
        if (key != null) {
            for (BanditMatchType match : values()) {
                if (match.name().equalsIgnoreCase(key.trim())) {
                    return Optional.of(match);
                }
            }
        }

        return Optional.empty();
    }

    @JsonCreator
    static BanditMatchType fromJson(String key) {
        return ofKey(key).orElseThrow(() -> new IllegalArgumentException("Unknown match type [" + key + "]."));
    }

}
