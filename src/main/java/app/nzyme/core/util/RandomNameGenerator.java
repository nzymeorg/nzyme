package app.nzyme.core.util;

import java.security.SecureRandom;
import java.util.Random;

public class RandomNameGenerator {

    // "xray" without its hyphen, which separates the parts of a name.
    private static final String[] WORDS = {
            "alfa", "bravo", "charlie", "delta", "echo", "foxtrot", "golf", "hotel", "india", "juliett",
            "kilo", "lima", "mike", "november", "oscar", "papa", "quebec", "romeo", "sierra", "tango",
            "uniform", "victor", "whiskey", "xray", "yankee", "zulu"
    };

    private final Random random;

    public RandomNameGenerator() {
        this(new SecureRandom());
    }

    public RandomNameGenerator(Random random) {
        this.random = random;
    }

    public String generate() {
        return WORDS[random.nextInt(WORDS.length)] + "-"
                + WORDS[random.nextInt(WORDS.length)] + "-"
                + String.format("%02d", random.nextInt(100));
    }

}
