package app.nzyme.core.connect.reports;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

// The runtime name a tap read from its environment must not reach Nzyme Connect. It is reported as "other".
@AutoValue
public abstract class ConnectTapContainerReport {

    @JsonProperty("docker")
    public abstract boolean docker();

    @JsonProperty("podman")
    public abstract boolean podman();

    @JsonProperty("kubernetes")
    public abstract boolean kubernetes();

    @JsonProperty("other")
    public abstract boolean other();

    public static ConnectTapContainerReport fromTapContainer(@Nullable String container) {
        if (container == null) {
            return new AutoValue_ConnectTapContainerReport(false, false, false, false);
        }

        return switch (container) {
            case "docker" -> new AutoValue_ConnectTapContainerReport(true, false, false, false);
            case "podman" -> new AutoValue_ConnectTapContainerReport(false, true, false, false);
            case "kubernetes" -> new AutoValue_ConnectTapContainerReport(false, false, true, false);
            default -> new AutoValue_ConnectTapContainerReport(false, false, false, true);
        };
    }

}
