package app.nzyme.core.rest.responses.taps;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class CaptureDetailsResponse {

    @JsonProperty("interface_name")
    public abstract String interfaceName();

    @JsonProperty("capture_type")
    public abstract String captureType();

    @JsonProperty("is_running")
    public abstract Boolean isRunning();

    @JsonProperty("received")
    public abstract Long received();

    @JsonProperty("dropped_buffer")
    public abstract Long droppedBuffer();

    @JsonProperty("dropped_interface")
    public abstract Long droppedInterface();

    @Nullable
    @JsonProperty("cycle_time")
    public abstract Integer cycleTime();

    @Nullable
    @JsonProperty("offloads")
    public abstract List<CaptureOffloadResponse> offloads();

    @JsonProperty("updated_at")
    public abstract DateTime updatedAt();

    @JsonProperty("created_at")
    public abstract DateTime createdAt();

    public static CaptureDetailsResponse create(String interfaceName, String captureType, Boolean isRunning, Long received, Long droppedBuffer, Long droppedInterface, Integer cycleTime, List<CaptureOffloadResponse> offloads, DateTime updatedAt, DateTime createdAt) {
        return builder()
                .interfaceName(interfaceName)
                .captureType(captureType)
                .isRunning(isRunning)
                .received(received)
                .droppedBuffer(droppedBuffer)
                .droppedInterface(droppedInterface)
                .cycleTime(cycleTime)
                .offloads(offloads)
                .updatedAt(updatedAt)
                .createdAt(createdAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_CaptureDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder interfaceName(String interfaceName);

        public abstract Builder captureType(String captureType);

        public abstract Builder isRunning(Boolean isRunning);

        public abstract Builder received(Long received);

        public abstract Builder droppedBuffer(Long droppedBuffer);

        public abstract Builder droppedInterface(Long droppedInterface);

        public abstract Builder cycleTime(Integer cycleTime);

        public abstract Builder offloads(List<CaptureOffloadResponse> offloads);

        public abstract Builder updatedAt(DateTime updatedAt);

        public abstract Builder createdAt(DateTime createdAt);

        public abstract CaptureDetailsResponse build();
    }
}
