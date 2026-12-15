package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class DeviceCategoriesListResponse {

    @JsonProperty("categories")
    public abstract List<DeviceCategoryResponse> categories();

    public static DeviceCategoriesListResponse create(List<DeviceCategoryResponse> categories) {
        return builder()
                .categories(categories)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceCategoriesListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder categories(List<DeviceCategoryResponse> categories);
        public abstract DeviceCategoriesListResponse build();
    }

}
