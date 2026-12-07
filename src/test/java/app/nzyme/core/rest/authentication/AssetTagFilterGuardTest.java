package app.nzyme.core.rest.authentication;

import org.testng.annotations.Test;

import java.util.Set;
import java.util.UUID;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

public class AssetTagFilterGuardTest {

    private static final UUID A = UUID.fromString("3f0e4c9a-1c2b-4d5e-8f90-123456789abc");
    private static final UUID B = UUID.fromString("4f0e4c9a-1c2b-4d5e-8f90-123456789abc");

    private static String condition(String operator, Object value) {
        return "{\"field\":\"source_tag\",\"operator\":\"" + operator + "\",\"value\":\"" + value + "\"}";
    }

    @Test
    public void testTagsOfAMapOfFieldsAreFound() {
        assertEquals(AssetTagFilterGuard.uuidsIn("{\"source_tag\":[" + condition("asset_tag_equals", A) + ","
                + condition("asset_tag_not_equals", " " + B + " ") + "]}"), Set.of(A, B));
    }

    @Test
    public void testTagsInsideGroupsAreFound() {
        assertEquals(AssetTagFilterGuard.uuidsIn("{\"op\":\"and\",\"items\":[{\"op\":\"or\",\"not\":true,\"items\":["
                + "{\"op\":\"and\",\"items\":[" + condition("asset_tag_equals", A) + "]},"
                + "{\"field\":\"source_tag\",\"operator\":\"EQUALS\",\"value\":\"x\",\"transformed_value\":\"" + B
                + "\"}]}]}"), Set.of(A, B));
    }

    @Test
    public void testTagsAreFoundInAnyShape() {
        assertEquals(AssetTagFilterGuard.uuidsIn("[[\"" + A + "\"],{\"anything\":{\"deeper\":\"" + B + "\"}}]"),
                Set.of(A, B));
    }

    @Test
    public void testTagIsFoundTheWayAConditionReadsIt() {
        String withNul = A.toString().substring(0, 8) + "\\u0000" + A.toString().substring(8);

        assertEquals(AssetTagFilterGuard.uuidsIn("{\"op\":\"and\",\"items\":[" + condition("asset_tag_equals", withNul)
                + "," + condition("asset_tag_equals", B.toString().toUpperCase()) + "]}"), Set.of(A, B));
    }

    @Test
    public void testNothingToCheck() {
        assertTrue(AssetTagFilterGuard.uuidsIn("{}").isEmpty());
        assertTrue(AssetTagFilterGuard.uuidsIn("{\"op\":\"and\",\"items\":[" + condition("equals", "10.0.0.1") + "]}")
                .isEmpty());
        assertTrue(AssetTagFilterGuard.uuidsIn("{not json").isEmpty());
    }

}
