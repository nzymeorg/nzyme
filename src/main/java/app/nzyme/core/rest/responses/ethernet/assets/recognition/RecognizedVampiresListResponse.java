package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@AutoValue
public abstract class RecognizedVampiresListResponse {

    @JsonProperty("available")
    @Schema(description = "False while no device definitions are available. No new findings are made then, and the existing ones are listed as ended.")
    public abstract boolean available();

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("vampires")
    public abstract List<RecognizedVampireResponse> vampires();

    public static RecognizedVampiresListResponse create(boolean available, long total,
                                                        List<RecognizedVampireResponse> vampires) {
        return builder()
                .available(available)
                .total(total)
                .vampires(vampires)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_RecognizedVampiresListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder available(boolean available);
        public abstract Builder total(long total);
        public abstract Builder vampires(List<RecognizedVampireResponse> vampires);
        public abstract RecognizedVampiresListResponse build();
    }

}
