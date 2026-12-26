package app.nzyme.core.dot11.bandits;

import jakarta.annotation.Nullable;

import java.util.Optional;

public enum BanditSource {

    CONNECT("Nzyme Connect"),
    CUSTOM("Custom");

    private final String title;

    BanditSource(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }

    public static Optional<BanditSource> ofName(@Nullable String name) {
        if (name != null) {
            for (BanditSource source : values()) {
                if (source.name().equalsIgnoreCase(name.trim())) {
                    return Optional.of(source);
                }
            }
        }

        return Optional.empty();
    }

}
