package app.nzyme.core.dot11.bandits;

import jakarta.annotation.Nullable;

import java.util.Optional;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class BanditRegex {

    static final int BUDGET = 20_000;

    private static final Pattern GROUP_FLAGS = Pattern.compile("^[imsU-]*[:)]");

    private final Pattern pattern;

    private BanditRegex(Pattern pattern) {
        this.pattern = pattern;
    }

    public static BanditRegex compile(String expression) {
        return new BanditRegex(Pattern.compile(expression, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
    }

    public boolean find(String text) throws BudgetExceededException {
        return pattern.matcher(new Budgeted(text, new int[] { BUDGET })).find();
    }

    public static class BudgetExceededException extends RuntimeException {
        BudgetExceededException() {
            super("Regular expression took too many steps.", null, false, false);
        }
    }

    private record Budgeted(CharSequence text, int[] remaining) implements CharSequence {

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(int index) {
            if (--remaining[0] < 0) {
                throw new BudgetExceededException();
            }

            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new Budgeted(text.subSequence(start, end), remaining);
        }

        @Override
        public String toString() {
            return text.toString();
        }

    }

    public static Optional<String> error(String expression) {
        String label = "The regular expression \"" + expression + "\" ";

        Pattern compiled;
        try {
            compiled = Pattern.compile(expression);
        } catch (PatternSyntaxException e) {
            return Optional.of(label + "is not valid: " + e.getDescription() + ".");
        }

        boolean inClass = false;
        boolean inRepetition = false;
        boolean afterQuantifier = false;
        for (int i = 0; i < expression.length(); i++) {
            char c = expression.charAt(i);
            boolean quantifier = false;

            if (c == '\\') {
                char next = i + 1 < expression.length() ? expression.charAt(i + 1) : ' ';
                if (next == 'Q') {
                    int end = expression.indexOf("\\E", i + 2);
                    i = end < 0 ? expression.length() : end + 1;
                    afterQuantifier = false;
                    continue;
                }

                if (!inClass && (next == 'k' || (next >= '1' && next <= '9'))) {
                    return Optional.of(label + "uses a backreference.");
                }

                i++;

                if ("pPxNb".indexOf(next) >= 0 && i + 1 < expression.length() && expression.charAt(i + 1) == '{') {
                    int end = expression.indexOf('}', i);
                    i = end < 0 ? expression.length() : end;
                    afterQuantifier = false;
                    continue;
                }
            } else if (inClass) {
                // Java reads these as a nested class and an intersection, other engines as literals.
                if (c == '[' || (c == '&' && i + 1 < expression.length() && expression.charAt(i + 1) == '&')) {
                    return Optional.of(label + "uses a nested character class or an intersection.");
                }
                inClass = c != ']';
            } else if (c == '[') {
                inClass = true;
                // A "]" right after the opening is a literal.
                if (i + 1 < expression.length() && expression.charAt(i + 1) == '^') {
                    i++;
                }
                if (i + 1 < expression.length() && expression.charAt(i + 1) == ']') {
                    i++;
                }
            } else if (c == '(' && i + 1 < expression.length() && expression.charAt(i + 1) == '?') {
                if (!GROUP_FLAGS.matcher(expression.substring(i + 2)).find()) {
                    return Optional.of(label + "uses a lookaround, an atomic group or a named group.");
                }
            } else if (c == '{') {
                inRepetition = true;
            } else if (c == '}' && inRepetition) {
                inRepetition = false;
                quantifier = true;
            } else if (c == '*' || c == '+' || c == '?') {
                if (c == '+' && afterQuantifier) {
                    return Optional.of(label + "uses a possessive quantifier.");
                }
                quantifier = !afterQuantifier;
            }

            afterQuantifier = quantifier;
        }

        Emptiness emptiness = new Emptiness(expression);
        emptiness.alternatives();
        if (emptiness.problem != null) {
            return Optional.of(label + emptiness.problem);
        }

        if (compiled.matcher("").find()) {
            return Optional.of(label + "matches everything.");
        }

        return Optional.empty();
    }

    /*
     * The budget counts the characters that are read, and at the end of the text nothing is read. Parts that can
     * match nothing, repeated or as alternatives, are tried there in every combination without the budget noticing.
     */
    private static final class Emptiness {

        private final String expression;
        private int i = 0;
        @Nullable
        private String problem = null;

        private Emptiness(String expression) {
            this.expression = expression;
        }

        private boolean more() {
            return i < expression.length();
        }

        private boolean at(char c) {
            return more() && expression.charAt(i) == c;
        }

        private boolean alternatives() {
            boolean canBeEmpty = sequence();
            boolean several = false;
            while (at('|')) {
                i++;
                several = true;
                canBeEmpty |= sequence();
            }

            if (several && canBeEmpty && problem == null) {
                problem = "has an alternative that can match nothing.";
            }

            return canBeEmpty;
        }

        private boolean sequence() {
            boolean canBeEmpty = true;
            while (more() && !at('|') && !at(')')) {
                canBeEmpty &= quantified();
            }

            return canBeEmpty;
        }

        private boolean quantified() {
            boolean canBeEmpty = part();
            boolean optional;

            if (at('*') || at('?')) {
                optional = true;
                i++;
            } else if (at('+')) {
                optional = false;
                i++;
            } else if (at('{')) {
                int end = expression.indexOf('}', i);
                optional = expression.substring(i + 1, end < 0 ? expression.length() : end).matches("0+(,.*)?");
                i = end < 0 ? expression.length() : end + 1;
            } else {
                return canBeEmpty;
            }

            if (canBeEmpty && problem == null) {
                problem = "repeats a part that can match nothing.";
            }

            if (at('?')) {
                i++;
            }

            return canBeEmpty || optional;
        }

        private boolean part() {
            char c = expression.charAt(i++);

            switch (c) {
                case '(' -> {
                    if (at('?')) {
                        i++;
                        while (more() && !at(':') && !at(')')) {
                            i++;
                        }

                        if (at(')')) {
                            i++;
                            return true;
                        }

                        i++;
                    }

                    boolean canBeEmpty = alternatives();
                    i++;
                    return canBeEmpty;
                }
                case '[' -> {
                    if (at('^')) {
                        i++;
                    }
                    if (at(']')) {
                        i++;
                    }
                    while (more() && !at(']')) {
                        i += at('\\') ? 2 : 1;
                    }
                    i++;
                    return false;
                }
                case '\\' -> {
                    char escaped = more() ? expression.charAt(i++) : ' ';
                    if (escaped == 'Q') {
                        int end = expression.indexOf("\\E", i);
                        boolean empty = end == i || (end < 0 && !more());
                        i = end < 0 ? expression.length() : end + 2;
                        return empty;
                    }

                    if ("pPxNb".indexOf(escaped) >= 0 && at('{')) {
                        int end = expression.indexOf('}', i);
                        i = end < 0 ? expression.length() : end + 1;
                    }

                    return "bBAZzG".indexOf(escaped) >= 0;
                }
                case '^', '$' -> {
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }

    }

}
