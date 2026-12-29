package app.nzyme.core.tables.bluetooth;

import app.nzyme.core.rest.StoredTextModule;
import app.nzyme.core.rest.resources.taps.reports.tables.bluetooth.BluetoothDeviceReport;
import app.nzyme.core.rest.resources.taps.reports.tables.bluetooth.BluetoothDevicesReport;
import org.testng.annotations.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.datatype.joda.JodaModule;
import tools.jackson.datatype.jsr310.JavaTimeModule;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import static org.testng.Assert.*;

public class BluetoothTableTest {

    private static final String LOCATION_SERVICE_UUID = "0000fcb2-0000-1000-8000-00805f9b34fb";
    private static final String FAST_PAIR_UUID = "0000fe2c-0000-1000-8000-00805f9b34fb";

    // Same modules and features as the mapper of NzymeHttpServer.
    private final ObjectMapper om = JsonMapper.builder()
            .addModule(new JodaModule())
            .addModule(new JavaTimeModule())
            .addModule(new StoredTextModule())
            .disable(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private BluetoothDeviceReport device(String fields) {
        return om.readValue("{\"devices\":[{\"alias\":\"DE-AD-BE-EF-00-01\",\"device\":\"hci0\"," +
                "\"last_seen\":\"2026-12-29T00:54:36.826694073Z\",\"mac\":\"DE:AD:BE:EF:00:01\"," +
                "\"rssi\":-60,\"transport\":\"le\"," + fields + "}]}", BluetoothDevicesReport.class)
                .devices().get(0);
    }

    @Test
    public void testReadsDataOfTapReport() {
        BluetoothDeviceReport device = device("\"manufacturer_data\":{\"6\":\"AQ==\",\"76\":\"Ehkg\"}," +
                "\"service_data\":{\"" + LOCATION_SERVICE_UUID + "\":\"AQEQAQ==\",\"" + FAST_PAIR_UUID + "\":\"\"}," +
                "\"tags\":null,\"uuids\":null,\"name\":null");

        TreeMap<Integer, String> manufacturerData = BluetoothTable.cleanManufacturerData(device.manufacturerData());
        TreeMap<String, String> serviceData = BluetoothTable.cleanServiceData(device.serviceData());

        assertEquals(manufacturerData, Map.of(6, "AQ==", 76, "Ehkg"));
        assertEquals(manufacturerData.firstKey(), Integer.valueOf(6));
        assertEquals(om.writeValueAsString(manufacturerData), "{\"6\":\"AQ==\",\"76\":\"Ehkg\"}");
        assertEquals(serviceData, Map.of(LOCATION_SERVICE_UUID, "AQEQAQ==", FAST_PAIR_UUID, ""));
        assertEquals(om.writeValueAsString(serviceData),
                "{\"" + LOCATION_SERVICE_UUID + "\":\"AQEQAQ==\",\"" + FAST_PAIR_UUID + "\":\"\"}");
    }

    @Test
    public void testReadsReportWithoutData() {
        BluetoothDeviceReport device = device("\"manufacturer_data\":null,\"service_data\":null");

        assertNull(device.manufacturerData());
        assertNull(device.serviceData());
        assertTrue(BluetoothTable.cleanManufacturerData(device.manufacturerData()).isEmpty());
        assertTrue(BluetoothTable.cleanServiceData(device.serviceData()).isEmpty());
    }

    @Test
    public void testDropsInvalidCompanyIds() {
        Map<Integer, String> data = new HashMap<>();
        data.put(-1, "AQ==");
        data.put(0, "AQ==");
        data.put(0xFFFF, "AQ==");
        data.put(0x10000, "AQ==");

        assertEquals(BluetoothTable.cleanManufacturerData(data).keySet(), new TreeMap<>(Map.of(0, "", 0xFFFF, "")).keySet());
    }

    @Test
    public void testDropsInvalidServiceUuids() {
        Map<String, String> data = new HashMap<>();
        data.put(LOCATION_SERVICE_UUID, "AQ==");
        data.put(FAST_PAIR_UUID.toUpperCase(), "AQ==");
        data.put("fcb2", "AQ==");
        data.put("0000fcb2000010008000-00805f9b34fb----", "AQ==");
        data.put("0000fcb2-0000-1000-8000-00805f9b34fb' OR '1'='1", "AQ==");
        data.put("", "AQ==");

        assertEquals(BluetoothTable.cleanServiceData(data).keySet(), new TreeMap<>(Map.of(LOCATION_SERVICE_UUID, "")).keySet());
    }

    @Test
    public void testDropsInvalidValues() {
        Map<Integer, String> data = new HashMap<>();
        data.put(1, "AQEQAQ==");
        data.put(2, "");
        data.put(3, "not base64!");
        data.put(4, null);
        data.put(5, "A".repeat(340));
        data.put(6, "A".repeat(344));
        data.put(7, "AQEQ\nAQ==");
        data.put(8, "-_-_");

        assertEquals(BluetoothTable.cleanManufacturerData(data).keySet(), new TreeMap<>(Map.of(1, "", 2, "", 5, "")).keySet());
    }

    @Test
    public void testKeepsTheLowestKeysWhateverTheOrder() {
        Map<Integer, String> data = new LinkedHashMap<>();
        for (int i = BluetoothTable.MAX_DATA_ENTRIES + 24; i >= 1; i--) {
            data.put(i, "AQ==");
        }

        TreeMap<Integer, String> clean = BluetoothTable.cleanManufacturerData(data);

        assertEquals(clean.size(), BluetoothTable.MAX_DATA_ENTRIES);
        assertEquals(clean.firstKey(), Integer.valueOf(1));
        assertEquals(clean.lastKey(), Integer.valueOf(BluetoothTable.MAX_DATA_ENTRIES));
    }

    @Test
    public void testRefusesCompanyIdThatIsNoNumber() {
        expectThrows(JacksonException.class, () -> device("\"manufacturer_data\":{\"apple\":\"AQ==\"}"));
    }

    @Test
    public void testRefusesReportOfOldTap() {
        expectThrows(JacksonException.class, () -> device("\"service_data\":[\"" + LOCATION_SERVICE_UUID + "\"]"));
        expectThrows(JacksonException.class, () -> device("\"company_id\":76,\"manufacturer_data\":\"Ehkg\""));
    }

}
