package app.nzyme.core.rest;

import app.nzyme.core.rest.requests.UUIDListRequest;
import com.google.common.collect.Lists;
import org.testng.annotations.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.testng.Assert.*;

public class RestHelpersTest {

    private static List<UUID> uuids(int count) {
        List<UUID> uuids = Lists.newArrayList();
        for (int i = 0; i < count; i++) {
            uuids.add(UUID.randomUUID());
        }

        return uuids;
    }

    @Test
    public void testUuidListWithinLimitIsValid() {
        assertFalse(RestHelpers.invalidUuidList(UUIDListRequest.create(Collections.emptyList())));
        assertFalse(RestHelpers.invalidUuidList(UUIDListRequest.create(uuids(1))));
        assertFalse(RestHelpers.invalidUuidList(UUIDListRequest.create(uuids(RestHelpers.MAX_PAGE_SIZE))));
    }

    @Test
    public void testMissingUuidListIsInvalid() {
        assertTrue(RestHelpers.invalidUuidList(null));
    }

    @Test
    public void testUuidListAboveLimitIsInvalid() {
        assertTrue(RestHelpers.invalidUuidList(UUIDListRequest.create(uuids(RestHelpers.MAX_PAGE_SIZE + 1))));
    }

    @Test
    public void testUuidListWithNullElementIsInvalid() {
        List<UUID> uuids = uuids(2);
        uuids.add(null);

        assertTrue(RestHelpers.invalidUuidList(UUIDListRequest.create(uuids)));
    }

}
