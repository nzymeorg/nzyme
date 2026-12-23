package app.nzyme.core.tables.ethernet;

import com.google.common.net.InetAddresses;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;

import java.util.List;
import java.util.Set;
import java.util.UUID;

// What the tables of remote access sessions and SNMP pairs accept from a tap report. The text in it was written by hosts on the network.
public class RemoteSessionReportValues {

    private static final int MAX_TEXT_LENGTH = 255;
    private static final int MAX_LIST_SIZE = 32;

    // More than a tap holds of one table. A report with more is not from a tap that works as it should.
    public static final int MAX_ROWS_PER_REPORT = 20_000;

    private static final Set<String> CONNECTION_STATUSES = Set.of("Active", "Inactive", "InactiveTimeout");

    private static final DateTime EARLIEST_TIME = new DateTime(2000, 1, 1, 0, 0, DateTimeZone.UTC);

    public static <T> List<T> limited(@Nullable List<T> rows, String what, UUID tapUuid, Logger log) {
        if (rows == null) {
            return List.of();
        }

        if (rows.size() <= MAX_ROWS_PER_REPORT) {
            return rows;
        }

        log.warn("Tap [{}] reported [{}] {} at once. Only the first [{}] are stored.",
                tapUuid, rows.size(), what, MAX_ROWS_PER_REPORT);

        return rows.subList(0, MAX_ROWS_PER_REPORT);
    }

    // An address with a zone, like fe80::1%eth0, is an address of the tap itself and nothing the database stores.
    public static boolean address(@Nullable String address) {
        return address != null && !address.contains("%") && InetAddresses.isInetAddress(address);
    }

    /*
     * Reports that waited on a tap carry old times, which is fine. A time far in the future is the clock of a tap
     * that is wrong, and its rows would be in every time range and outlive every retention time.
     */
    public static boolean time(@Nullable DateTime time) {
        return time != null && time.isAfter(EARLIEST_TIME) && time.isBefore(DateTime.now().plusDays(1));
    }

    public static boolean valid(@Nullable String sourceAddress,
                                @Nullable String destinationAddress,
                                int sourcePort,
                                int destinationPort,
                                @Nullable DateTime establishedAt,
                                @Nullable DateTime mostRecentSegmentTime,
                                @Nullable String connectionStatus) {
        return address(sourceAddress) && address(destinationAddress)
                && validPort(sourcePort) && validPort(destinationPort)
                && time(establishedAt) && time(mostRecentSegmentTime)
                && connectionStatus != null && CONNECTION_STATUSES.contains(connectionStatus);
    }

    @Nullable
    public static String text(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }

        return text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH) : text;
    }

    public static String[] texts(@Nullable List<String> texts) {
        if (texts == null) {
            return new String[0];
        }

        return texts.stream()
                .map(RemoteSessionReportValues::text)
                .filter(text -> text != null)
                .limit(MAX_LIST_SIZE)
                .toArray(String[]::new);
    }

    public static String oneOf(@Nullable String value, Set<String> values, String fallback) {
        return value != null && values.contains(value) ? value : fallback;
    }

    @Nullable
    public static Integer dimension(@Nullable Integer pixels) {
        return pixels != null && pixels >= 0 && pixels <= 65535 ? pixels : null;
    }

    @Nullable
    public static Long unsigned32(@Nullable Long value) {
        return value != null && value >= 0 && value <= 4294967295L ? value : null;
    }

    // The 16 bytes that tie the connections of one RDP session together, as the tap writes them.
    @Nullable
    public static String correlationId(@Nullable String id) {
        return id != null && id.matches("[0-9a-f]{32}") ? id : null;
    }

    private static boolean validPort(int port) {
        return port >= 0 && port <= 65535;
    }

}
