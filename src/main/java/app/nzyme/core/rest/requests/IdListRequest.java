package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Body carrying the IDs of the records to act on.")
@AutoValue
public abstract class IdListRequest {

    public abstract List<Long> ids();

    @JsonCreator
    public static IdListRequest create(@Schema(description = "IDs of the records.", requiredMode = Schema.RequiredMode.REQUIRED)
                                       @JsonProperty("ids") List<Long> ids) {
        return builder()
                .ids(ids)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_IdListRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder ids(List<Long> ids);

        public abstract IdListRequest build();
    }
}
