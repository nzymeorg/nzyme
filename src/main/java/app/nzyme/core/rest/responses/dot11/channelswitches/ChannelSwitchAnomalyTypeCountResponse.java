package app.nzyme.core.rest.responses.dot11.channelswitches;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class ChannelSwitchAnomalyTypeCountResponse {

    @JsonProperty("type")
    public abstract String type();

    @JsonProperty("announcements")
    public abstract long announcements();

    public static ChannelSwitchAnomalyTypeCountResponse create(String type, long announcements) {
        return builder()
                .type(type)
                .announcements(announcements)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_ChannelSwitchAnomalyTypeCountResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder type(String type);
        public abstract Builder announcements(long announcements);

        public abstract ChannelSwitchAnomalyTypeCountResponse build();
    }

}
