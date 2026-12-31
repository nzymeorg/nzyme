package app.nzyme.core.rest.resources.taps.reports.tables.ssh;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.List;

@AutoValue
public abstract class SshAlgorithmsReport {

    @Nullable
    public abstract List<String> kex();
    @Nullable
    public abstract List<String> hostKey();
    @Nullable
    public abstract List<String> encryptionClientToServer();
    @Nullable
    public abstract List<String> encryptionServerToClient();
    @Nullable
    public abstract List<String> macClientToServer();
    @Nullable
    public abstract List<String> macServerToClient();
    @Nullable
    public abstract List<String> compressionClientToServer();
    @Nullable
    public abstract List<String> compressionServerToClient();

    @JsonCreator
    public static SshAlgorithmsReport create(@JsonProperty("kex") List<String> kex,
                                             @JsonProperty("host_key") List<String> hostKey,
                                             @JsonProperty("encryption_client_to_server") List<String> encryptionClientToServer,
                                             @JsonProperty("encryption_server_to_client") List<String> encryptionServerToClient,
                                             @JsonProperty("mac_client_to_server") List<String> macClientToServer,
                                             @JsonProperty("mac_server_to_client") List<String> macServerToClient,
                                             @JsonProperty("compression_client_to_server") List<String> compressionClientToServer,
                                             @JsonProperty("compression_server_to_client") List<String> compressionServerToClient) {
        return new AutoValue_SshAlgorithmsReport(
                kex,
                hostKey,
                encryptionClientToServer,
                encryptionServerToClient,
                macClientToServer,
                macServerToClient,
                compressionClientToServer,
                compressionServerToClient
        );
    }

}
