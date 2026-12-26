package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class BanditObservableResponse {

    @JsonProperty("key")
    public abstract String key();

    @JsonProperty("title")
    public abstract String title();

    @JsonProperty("match_types")
    public abstract List<BanditMatchTypeResponse> matchTypes();

    @JsonProperty("values")
    public abstract List<String> values();

    public static BanditObservableResponse create(String key,
                                                  String title,
                                                  List<BanditMatchTypeResponse> matchTypes,
                                                  List<String> values) {
        return builder()
                .key(key)
                .title(title)
                .matchTypes(matchTypes)
                .values(values)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditObservableResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder key(String key);

        public abstract Builder title(String title);

        public abstract Builder matchTypes(List<BanditMatchTypeResponse> matchTypes);

        public abstract Builder values(List<String> values);

        public abstract BanditObservableResponse build();
    }

}
