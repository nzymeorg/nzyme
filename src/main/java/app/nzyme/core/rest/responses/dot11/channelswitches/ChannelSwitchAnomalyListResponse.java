package app.nzyme.core.rest.responses.dot11.channelswitches;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class ChannelSwitchAnomalyListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("types")
    public abstract List<ChannelSwitchAnomalyTypeCountResponse> types();

    @JsonProperty("announcements")
    public abstract List<ChannelSwitchDetailsResponse> announcements();

    public static ChannelSwitchAnomalyListResponse create(long total, List<ChannelSwitchAnomalyTypeCountResponse> types, List<ChannelSwitchDetailsResponse> announcements) {
        return builder()
                .total(total)
                .types(types)
                .announcements(announcements)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_ChannelSwitchAnomalyListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);
        public abstract Builder types(List<ChannelSwitchAnomalyTypeCountResponse> types);
        public abstract Builder announcements(List<ChannelSwitchDetailsResponse> announcements);

        public abstract ChannelSwitchAnomalyListResponse build();
    }

}
