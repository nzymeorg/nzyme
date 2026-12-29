package app.nzyme.core.tables.bluetooth;

import app.nzyme.core.bluetooth.db.BluetoothServiceUuidJson;
import app.nzyme.core.rest.resources.taps.reports.tables.bluetooth.BluetoothDeviceReport;
import app.nzyme.core.rest.resources.taps.reports.tables.bluetooth.BluetoothDevicesReport;
import app.nzyme.core.tables.DataTable;
import app.nzyme.core.tables.TablesService;
import app.nzyme.core.util.MetricNames;
import com.codahale.metrics.Timer;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.google.common.collect.Lists;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

public class BluetoothTable implements DataTable {

    private static final Logger LOG = LogManager.getLogger(BluetoothTable.class);

    static final int MAX_DATA_ENTRIES = 16;
    static final int MAX_DATA_LENGTH = 255;

    private static final Pattern SERVICE_UUID = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
    );

    private final TablesService tablesService;

    private final Timer totalReportTimer;
    private final ObjectMapper om;

    public BluetoothTable(TablesService tablesService) {
        this.tablesService = tablesService;
        this.om = new ObjectMapper();

        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.BLUETOOTH_TOTAL_REPORT_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, BluetoothDevicesReport report) {
        tablesService.getNzyme().getDatabase().useTransaction(handle -> {
            try(Timer.Context ignored = totalReportTimer.time()) {
                writeDevices(handle, tapUuid, timestamp, report.devices());
            }
        });
    }

    private void writeDevices(Handle handle, UUID tapUuid, DateTime reportedAt, List<BluetoothDeviceReport> devices) {
        PreparedBatch batch = handle.prepareBatch("INSERT INTO bluetooth_devices(uuid, tap_uuid, mac, oui, " +
                "alias, device, transport, name, rssi, company_id, class_number, appearance, modalias, tx_power, " +
                "manufacturer_data, manufacturer_name, uuids, service_data, tags, last_seen, created_at) " +
                "VALUES(:uuid, :tap_uuid, :mac, :oui, :alias, :device, :transport, :name, :rssi, :company_id, " +
                ":class_number, :appearance, :modalias, :tx_power, :manufacturer_data, :manufacturer_name, " +
                ":uuids, :service_data, :tags::jsonb, :last_seen, :created_at)");

        for (BluetoothDeviceReport device : devices) {
            if (device.rssi() == null || device.rssi() == 0) {
                /*
                 * Sometimes devices are reported as a 0 RSSI. Those are usually currently paired devices.
                 */
                continue;
            }

            // OUI.
            Optional<String> oui = tablesService.getNzyme()
                    .getOuiService()
                    .lookup(device.mac());

            TreeMap<Integer, String> manufacturerData = cleanManufacturerData(device.manufacturerData());
            TreeMap<String, String> reportedServiceData = cleanServiceData(device.serviceData());

            // The company columns hold one company. A device with several is listed under the lowest ID.
            Integer companyId = manufacturerData.isEmpty() ? null : manufacturerData.firstKey();

            Optional<String> manufacturerName;
            if (companyId != null) {
                manufacturerName = tablesService.getNzyme()
                        .getBluetoothSigService()
                        .lookupCompanyId(companyId);
            } else {
                manufacturerName = Optional.empty();
            }

            List<BluetoothServiceUuidJson> serviceUuids = Lists.newArrayList();
            if (device.uuids() != null) {
                for (String uuid : device.uuids()) {
                    try {
                        serviceUuids.add(BluetoothServiceUuidJson.create(
                                uuid,
                                tablesService.getNzyme().getBluetoothSigService()
                                        .lookupServiceUuid(extract16BitUuid(uuid))
                                        .orElse(null)
                        ));
                    } catch(InvalidBluetoothUuidException e) {
                        LOG.debug("Could not build Bluetooth Service UUID from UUID [{}] for MAC [{}]. " +
                                "Skipping.", uuid, device.mac(), e);
                    }
                }
            }

            String uuids = null;
            String serviceData = null;
            String manufacturerDataJson = null;
            try {
                // Service UUIDs.
                if (!serviceUuids.isEmpty()) {
                    uuids = om.writeValueAsString(serviceUuids);
                }
                if (!reportedServiceData.isEmpty()) {
                    serviceData = om.writeValueAsString(reportedServiceData);
                }
                if (!manufacturerData.isEmpty()) {
                    manufacturerDataJson = om.writeValueAsString(manufacturerData);
                }
            } catch (JacksonException e) {
                LOG.warn("Could not serialize Bluetooth device data. Skipping attributes.", e);
            }

            String tags;
            if (device.tags() != null) {
                try {
                    tags = om.writeValueAsString(device.tags());
                } catch (JacksonException e) {
                    LOG.error("Could not write reported tags of Bluetooth device [{}] to JSON. Skipping tags.",
                            device.mac(), e);
                    tags = null;
                }
            } else {
                tags = null;
            }

            batch
                    .bind("uuid", UUID.randomUUID())
                    .bind("tap_uuid", tapUuid)
                    .bind("mac", device.mac())
                    .bind("oui", oui)
                    .bind("alias", device.alias())
                    .bind("device", device.device())
                    .bind("transport", device.transport())
                    .bind("name", device.name())
                    .bind("rssi", device.rssi())
                    .bind("company_id", companyId)
                    .bind("class_number", device.classNumber())
                    .bind("appearance", device.appearance())
                    .bind("modalias", device.modalias())
                    .bind("tx_power", device.txPower())
                    .bind("manufacturer_data", manufacturerDataJson)
                    .bind("manufacturer_name", manufacturerName)
                    .bind("uuids", uuids)
                    .bind("service_data", serviceData)
                    .bind("tags", tags)
                    .bind("last_seen", device.lastSeen())
                    .bind("created_at", reportedAt)
                    .add();
        }

        batch.execute();
    }

    static TreeMap<Integer, String> cleanManufacturerData(@Nullable Map<Integer, String> data) {
        return cleanData(data, id -> id >= 0 && id <= 0xFFFF);
    }

    static TreeMap<String, String> cleanServiceData(@Nullable Map<String, String> data) {
        return cleanData(data, uuid -> SERVICE_UUID.matcher(uuid).matches());
    }

    private static <K extends Comparable<K>> TreeMap<K, String> cleanData(@Nullable Map<K, String> data,
                                                                          Predicate<K> validKey) {
        TreeMap<K, String> clean = new TreeMap<>();
        if (data == null) {
            return clean;
        }

        for (Map.Entry<K, String> entry : data.entrySet()) {
            if (entry.getKey() != null && validKey.test(entry.getKey()) && isBase64(entry.getValue())) {
                clean.put(entry.getKey(), entry.getValue());

                if (clean.size() > MAX_DATA_ENTRIES) {
                    clean.pollLastEntry();
                }
            }
        }

        return clean;
    }

    private static boolean isBase64(@Nullable String value) {
        if (value == null || value.length() > (MAX_DATA_LENGTH + 2) / 3 * 4) {
            return false;
        }

        try {
            return Base64.getDecoder().decode(value).length <= MAX_DATA_LENGTH;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String extract16BitUuid(String uuidStr) throws InvalidBluetoothUuidException {
        if (uuidStr == null || uuidStr.isEmpty()) {
            throw new InvalidBluetoothUuidException("UUID is null or empty");
        }

        uuidStr = uuidStr.toUpperCase();

        // Confirm it's a valid UUID
        try {
            UUID.fromString(uuidStr);
        } catch (IllegalArgumentException e) {
            throw new InvalidBluetoothUuidException("Not a valid UUID");
        }

        // Extract the first 4 characters from the UUID string (the 16-bit UUID part)
        return uuidStr.substring(0, 8).replace("0000", "0x");
    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }

    public static final class InvalidBluetoothUuidException extends Exception {
        public InvalidBluetoothUuidException(String msg) {
            super(msg);
        }
    }

}
