package app.nzyme.core.util;

import jakarta.annotation.Nullable;

public final class NameInput {

    private NameInput() { }

    public static String name(@Nullable String name, int maximumLength) {
        String cleaned = name == null ? "" : withoutControlCharacters(name, false).trim();
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("The name cannot be empty.");
        }

        if (cleaned.length() > maximumLength) {
            throw new IllegalArgumentException("The name cannot be longer than " + maximumLength + " characters.");
        }

        return cleaned;
    }

    @Nullable
    public static String description(@Nullable String description, int maximumLength) {
        String cleaned = description == null ? "" : withoutControlCharacters(description, true).trim();
        if (cleaned.isEmpty()) {
            return null;
        }

        if (cleaned.length() > maximumLength) {
            throw new IllegalArgumentException("The description cannot be longer than " + maximumLength
                    + " characters.");
        }

        return cleaned;
    }

    // PostgreSQL refuses a NUL in text, and characters that change the direction of text can disguise a name.
    public static String withoutControlCharacters(String text, boolean keepLineBreaks) {
        StringBuilder cleaned = new StringBuilder();
        text.codePoints()
                .filter(c -> (keepLineBreaks && c == '\n') || (!Character.isISOControl(c)
                        && Character.getType(c) != Character.FORMAT && c != 0x2028 && c != 0x2029))
                .forEach(cleaned::appendCodePoint);

        return cleaned.toString();
    }

}
