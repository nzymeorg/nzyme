package app.nzyme.core.rest.responses.ethernet.assets.profile;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class AssetMdnsServicesResponse {

    @JsonProperty("services")
    public abstract List<AssetMdnsServiceResponse> services();
    @JsonProperty("max_services")
    public abstract int maxServices();
    @JsonProperty("max_instances_per_service")
    public abstract int maxInstancesPerService();

    public static AssetMdnsServicesResponse create(List<AssetMdnsServiceResponse> services, int maxServices, int maxInstancesPerService) {
        return builder()
                .services(services)
                .maxServices(maxServices)
                .maxInstancesPerService(maxInstancesPerService)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AssetMdnsServicesResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder services(List<AssetMdnsServiceResponse> services);
        public abstract Builder maxServices(int maxServices);
        public abstract Builder maxInstancesPerService(int maxInstancesPerService);

        public abstract AssetMdnsServicesResponse build();
    }

}
