package app.nzyme.core.ethernet.remote;

import jakarta.annotation.Nullable;

import java.util.Set;

/*
 * One value that is read from the sessions of a remote access protocol. Names are code and go into SQL as they are.
 */
public record RemoteAccessField(String name,
                                Type type,
                                String title,
                                @Nullable Set<String> values,
                                boolean searchable) {

    public enum Type {
        TEXT, NUMBER, FLAG, ENUM
    }

    public static final String NOT_OBSERVED = "NotObserved";

    // A session is reported again whenever more of it was read. NotObserved never replaces what an earlier report decided.
    public static final Set<String> AUTHENTICATION = Set.of(NOT_OBSERVED, "Succeeded", "Failed");

    public static RemoteAccessField text(String name, String title) {
        return new RemoteAccessField(name, Type.TEXT, title, null, false);
    }

    // Text that the global search looks into.
    public static RemoteAccessField searchableText(String name, String title) {
        return new RemoteAccessField(name, Type.TEXT, title, null, true);
    }

    public static RemoteAccessField number(String name, String title) {
        return new RemoteAccessField(name, Type.NUMBER, title, null, false);
    }

    public static RemoteAccessField flag(String name, String title) {
        return new RemoteAccessField(name, Type.FLAG, title, null, false);
    }

    public static RemoteAccessField authentication() {
        return new RemoteAccessField("authentication", Type.ENUM, "Authentication", AUTHENTICATION, false);
    }

    // The value of one row of the table.
    public String expression() {
        String text = "(s.attributes->>'" + name + "')";

        return switch (type) {
            case TEXT, ENUM -> text;
            case NUMBER -> "(" + text + "::bigint)";
            case FLAG -> "(" + text + "::boolean)";
        };
    }

    // The value of a session that several taps recorded.
    public String aggregate() {
        if (values != null && values.contains(NOT_OBSERVED)) {
            return RemoteSessionQueries.decided(expression());
        }

        return (type == Type.FLAG ? "BOOL_OR" : "MIN") + expression();
    }

}
