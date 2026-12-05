package app.nzyme.core.dot11.db;

import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.UUID;

@AutoValue
public abstract class Dot11KnownNetwork {

    public abstract long id();
    public abstract UUID uuid();
    public abstract String ssid();
    public abstract boolean isApproved();
    public abstract boolean isIgnored();
    public abstract UUID organizationId();
    public abstract UUID tenantId();
    public abstract DateTime firstSeen();
    public abstract DateTime lastSeen();
    @Nullable
    public abstract Integer signalStrengthLow();
    @Nullable
    public abstract Integer signalStrengthHigh();
    @Nullable
    public abstract UUID signalStrengthTap();
    @Nullable
    public abstract DateTime signalStrengthMeasuredAt();

    public static Dot11KnownNetwork create(long id, UUID uuid, String ssid, boolean isApproved, boolean isIgnored, UUID organizationId, UUID tenantId, DateTime firstSeen, DateTime lastSeen, Integer signalStrengthLow, Integer signalStrengthHigh, UUID signalStrengthTap, DateTime signalStrengthMeasuredAt) {
        return builder()
                .id(id)
                .uuid(uuid)
                .ssid(ssid)
                .isApproved(isApproved)
                .isIgnored(isIgnored)
                .organizationId(organizationId)
                .tenantId(tenantId)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .signalStrengthLow(signalStrengthLow)
                .signalStrengthHigh(signalStrengthHigh)
                .signalStrengthTap(signalStrengthTap)
                .signalStrengthMeasuredAt(signalStrengthMeasuredAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11KnownNetwork.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(long id);

        public abstract Builder uuid(UUID uuid);

        public abstract Builder ssid(String ssid);

        public abstract Builder isApproved(boolean isApproved);

        public abstract Builder isIgnored(boolean isIgnored);

        public abstract Builder organizationId(UUID organizationId);

        public abstract Builder tenantId(UUID tenantId);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder signalStrengthLow(Integer signalStrengthLow);

        public abstract Builder signalStrengthHigh(Integer signalStrengthHigh);

        public abstract Builder signalStrengthTap(UUID signalStrengthTap);

        public abstract Builder signalStrengthMeasuredAt(DateTime signalStrengthMeasuredAt);

        public abstract Dot11KnownNetwork build();
    }
}
