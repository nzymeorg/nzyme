package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A condition of a rule that matched, with the value that was observed.")
@AutoValue
public abstract class BanditEvidenceResponse {

    @JsonProperty("observable")
    public abstract String observable();

    @JsonProperty("observable_title")
    public abstract String observableTitle();

    @JsonProperty("match")
    public abstract String match();

    @JsonProperty("match_title")
    public abstract String matchTitle();

    @JsonProperty("value")
    public abstract String value();

    @JsonProperty("observed")
    public abstract String observed();

    public static BanditEvidenceResponse create(String observable,
                                                String observableTitle,
                                                String match,
                                                String matchTitle,
                                                String value,
                                                String observed) {
        return builder()
                .observable(observable)
                .observableTitle(observableTitle)
                .match(match)
                .matchTitle(matchTitle)
                .value(value)
                .observed(observed)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditEvidenceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder observable(String observable);

        public abstract Builder observableTitle(String observableTitle);

        public abstract Builder match(String match);

        public abstract Builder matchTitle(String matchTitle);

        public abstract Builder value(String value);

        public abstract Builder observed(String observed);

        public abstract BanditEvidenceResponse build();
    }

}
