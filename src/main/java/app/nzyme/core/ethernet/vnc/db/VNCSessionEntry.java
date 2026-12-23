package app.nzyme.core.ethernet.vnc.db;

import app.nzyme.core.ethernet.l4.db.L4AddressData;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class VNCSessionEntry {

    public abstract String tcpSessionKey();
    @Nullable
    public abstract L4AddressData client();
    @Nullable
    public abstract L4AddressData server();
    public abstract String clientVersion();
    public abstract String serverVersion();
    public abstract List<String> securityTypesOffered();
    @Nullable
    public abstract String securityType();
    public abstract String authentication();
    @Nullable
    public abstract String failureReason();
    @Nullable
    public abstract String desktopName();
    @Nullable
    public abstract Integer framebufferWidth();
    @Nullable
    public abstract Integer framebufferHeight();
    public abstract boolean reverseConnection();
    public abstract String connectionStatus();
    public abstract long bytesCount();
    public abstract DateTime establishedAt();
    @Nullable
    public abstract DateTime terminatedAt();
    public abstract DateTime mostRecentSegmentTime();
    public abstract long durationMs();

    public static VNCSessionEntry create(String tcpSessionKey, L4AddressData client, L4AddressData server, String clientVersion, String serverVersion, List<String> securityTypesOffered, String securityType, String authentication, String failureReason, String desktopName, Integer framebufferWidth, Integer framebufferHeight, boolean reverseConnection, String connectionStatus, long bytesCount, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return new AutoValue_VNCSessionEntry(tcpSessionKey, client, server, clientVersion, serverVersion, securityTypesOffered, securityType, authentication, failureReason, desktopName, framebufferWidth, framebufferHeight, reverseConnection, connectionStatus, bytesCount, establishedAt, terminatedAt, mostRecentSegmentTime, durationMs);
    }

}
