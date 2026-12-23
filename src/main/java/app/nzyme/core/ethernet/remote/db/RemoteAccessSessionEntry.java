package app.nzyme.core.ethernet.remote.db;

import app.nzyme.core.ethernet.l4.db.L4AddressData;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.Map;

@AutoValue
public abstract class RemoteAccessSessionEntry {

    public abstract String sessionKey();
    @Nullable
    public abstract L4AddressData client();
    @Nullable
    public abstract L4AddressData server();
    // By field name. A field that was not read from the session has no entry.
    public abstract Map<String, Object> attributes();
    public abstract String connectionStatus();
    public abstract long bytesCount();
    public abstract DateTime establishedAt();
    @Nullable
    public abstract DateTime terminatedAt();
    public abstract DateTime mostRecentSegmentTime();
    public abstract long durationMs();

    public static RemoteAccessSessionEntry create(String sessionKey, L4AddressData client, L4AddressData server, Map<String, Object> attributes, String connectionStatus, long bytesCount, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return new AutoValue_RemoteAccessSessionEntry(sessionKey, client, server, attributes, connectionStatus, bytesCount, establishedAt, terminatedAt, mostRecentSegmentTime, durationMs);
    }

}
