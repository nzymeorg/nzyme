package app.nzyme.core.util;

import org.testng.annotations.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.testng.Assert.*;

public class RandomNameGeneratorTest {

    @Test
    public void testFormat() {
        RandomNameGenerator generator = new RandomNameGenerator(new Random(1));

        for (int i = 0; i < 1000; i++) {
            String name = generator.generate();
            assertTrue(name.matches("^[a-z]+-[a-z]+-[0-9]{2}$"), "Unexpected name format: " + name);
        }
    }

    @Test
    public void testDeterministicWithSeed() {
        assertEquals(new RandomNameGenerator(new Random(5)).generate(), new RandomNameGenerator(new Random(5)).generate());
    }

    @Test
    public void testUsesThePhoneticAlphabet() {
        Set<String> alphabet = Set.of("alfa", "bravo", "charlie", "delta", "echo", "foxtrot", "golf", "hotel", "india",
                "juliett", "kilo", "lima", "mike", "november", "oscar", "papa", "quebec", "romeo", "sierra", "tango",
                "uniform", "victor", "whiskey", "xray", "yankee", "zulu");

        RandomNameGenerator generator = new RandomNameGenerator(new Random(42));
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10000; i++) {
            String[] parts = generator.generate().split("-");
            assertEquals(parts.length, 3);
            seen.add(parts[0]);
            seen.add(parts[1]);
        }

        assertEquals(seen, alphabet);
    }

}
