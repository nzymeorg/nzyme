package app.nzyme.core.ethernet.spoofing;

import app.nzyme.core.ethernet.spoofing.NameResolutionSpoofingDetector.ResponderActivity;
import app.nzyme.core.ethernet.spoofing.NameResolutionSpoofingDetector.Row;
import com.google.common.collect.Lists;
import org.joda.time.DateTime;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.testng.Assert.*;

public class NameResolutionSpoofingDetectorTest {

    private static final String MAC = "74:56:3C:43:77:AF";
    private static final String ADDRESS = "192.168.0.20";
    private static final UUID TAP = UUID.randomUUID();
    private static final DateTime SEEN = new DateTime(2026, 12, 28, 17, 20);

    private static final SpoofingConfiguration CONFIG = SpoofingConfiguration.create(
            true, 30, 24, 3, 365, false,
            true, 24, 60, 365, false, false,
            true, 15, 3, 3, 5, 365, 1, false,
            true, 15, 24, 3, 365, false
    );

    private static Set<String> poisoned(String protocol, String... names) {
        List<Row> rows = Lists.newArrayList();
        for (String name : names) {
            rows.add(new Row(protocol, MAC, ADDRESS, name, List.of(ADDRESS), 4, 0, List.of(), SEEN, SEEN, TAP));
        }

        ResponderActivity responder = NameResolutionSpoofingDetector.aggregate(rows).get(MAC);
        return NameResolutionSpoofingDetector.poisonedNames(responder, CONFIG).keySet();
    }

    @Test
    public void testWebRtcNamesAreNotCounted() {
        assertTrue(poisoned("MDNS",
                "lkoopmann-hou-3.local",
                "6a0a9fc7-5e61-4dd4-bf4e-ae8811b4c79d.local",
                "d15f0dbc-0922-4e95-81b1-27150eb074bc.local",
                "7861d24b-5db1-492b-a71a-29ca3787eb94.local",
                "84a40414-e582-4c76-a757-bf96bc9bcc24.local",
                "03D2BD61-07A4-45B6-BDC1-5347A183E911.local"
        ).isEmpty());
    }

    @Test
    public void testWebRtcNamesAreLeftOutOfAFinding() {
        assertEquals(poisoned("MDNS",
                "wpad.local", "fileserver.local", "intranet.local", "printsrv.local", "backup.local",
                "6a0a9fc7-5e61-4dd4-bf4e-ae8811b4c79d.local",
                "d15f0dbc-0922-4e95-81b1-27150eb074bc.local"
        ), Set.of("wpad.local", "fileserver.local", "intranet.local", "printsrv.local", "backup.local"));
    }

    @Test
    public void testNamesThatDifferInCaseAreOneName() {
        assertTrue(poisoned("MDNS",
                "Garage.local", "garage.local", "GARAGE.local",
                "Living-Room.local", "living-room.local",
                "Kitchen.local", "kitchen.local"
        ).isEmpty());

        assertEquals(poisoned("LLMNR", "WPAD", "wpad", "Fileserver", "intranet"),
                Set.of("wpad", "fileserver", "intranet"));
    }

    @Test
    public void testOtherUuidNamesAreCounted() {
        assertEquals(poisoned("MDNS",
                "546fb5e3-7b91-60dc-fb5d-c94d92357f70.local",
                "bc2e7115-4348-1663-7240-24e7aac506d3.local",
                "801633c2-7e36-ff8f-841d-8b0f58098648.local",
                "6a0a9fc7-5e61-1dd4-bf4e-ae8811b4c79d.local",
                "6a0a9fc7-5e61-4dd4-cf4e-ae8811b4c79d.local"
        ).size(), 5);

        assertEquals(poisoned("LLMNR",
                "6a0a9fc7-5e61-4dd4-bf4e-ae8811b4c79d.local",
                "d15f0dbc-0922-4e95-81b1-27150eb074bc.local",
                "7861d24b-5db1-492b-a71a-29ca3787eb94.local"
        ).size(), 3);

        assertEquals(poisoned("MDNS",
                "6a0a9fc7-5e61-4dd4-bf4e-ae8811b4c79d.local.example.org",
                "x6a0a9fc7-5e61-4dd4-bf4e-ae8811b4c79d.local",
                "6a0a9fc7-5e61-4dd4-bf4e-ae8811b4c79d",
                "6a0a9fc75e614dd4bf4eae8811b4c79d.local",
                "6a0a9fc7-5e61-4dd4-bf4e-ae8811b4c79d.lan"
        ).size(), 5);
    }

}
