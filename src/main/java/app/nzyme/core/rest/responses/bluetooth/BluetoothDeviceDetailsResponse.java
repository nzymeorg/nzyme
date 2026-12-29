package app.nzyme.core.rest.responses.bluetooth;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class BluetoothDeviceDetailsResponse {

    @JsonProperty("device")
    public abstract BluetoothDeviceSummaryDetailsResponse device();

    @JsonProperty("tags")
    public abstract List<BluetoothDeviceTagDetailsResponse> tags();

    public static BluetoothDeviceDetailsResponse create(BluetoothDeviceSummaryDetailsResponse device,
                                                        List<BluetoothDeviceTagDetailsResponse> tags) {
        return builder()
                .device(device)
                .tags(tags)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BluetoothDeviceDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder device(BluetoothDeviceSummaryDetailsResponse device);

        public abstract Builder tags(List<BluetoothDeviceTagDetailsResponse> tags);

        public abstract BluetoothDeviceDetailsResponse build();
    }
}
