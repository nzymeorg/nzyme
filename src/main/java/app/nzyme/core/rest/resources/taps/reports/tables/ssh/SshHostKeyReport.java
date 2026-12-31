package app.nzyme.core.rest.resources.taps.reports.tables.ssh;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class SshHostKeyReport {

    @Nullable
    public abstract String keyType();
    @Nullable
    public abstract Long bits();
    @Nullable
    public abstract String fingerprint();
    public abstract boolean certificate();

    @JsonCreator
    public static SshHostKeyReport create(@JsonProperty("key_type") String keyType,
                                          @JsonProperty("bits") Long bits,
                                          @JsonProperty("fingerprint") String fingerprint,
                                          @JsonProperty("certificate") boolean certificate) {
        return new AutoValue_SshHostKeyReport(keyType, bits, fingerprint, certificate);
    }

}
