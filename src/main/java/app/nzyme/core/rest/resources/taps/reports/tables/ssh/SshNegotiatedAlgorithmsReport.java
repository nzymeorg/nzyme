package app.nzyme.core.rest.resources.taps.reports.tables.ssh;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class SshNegotiatedAlgorithmsReport {

    @Nullable
    public abstract String kex();
    @Nullable
    public abstract String hostKey();
    @Nullable
    public abstract String encryptionClientToServer();
    @Nullable
    public abstract String encryptionServerToClient();
    @Nullable
    public abstract String macClientToServer();
    @Nullable
    public abstract String macServerToClient();
    @Nullable
    public abstract String compressionClientToServer();
    @Nullable
    public abstract String compressionServerToClient();

    @JsonCreator
    public static SshNegotiatedAlgorithmsReport create(@JsonProperty("kex") String kex,
                                                       @JsonProperty("host_key") String hostKey,
                                                       @JsonProperty("encryption_client_to_server") String encryptionClientToServer,
                                                       @JsonProperty("encryption_server_to_client") String encryptionServerToClient,
                                                       @JsonProperty("mac_client_to_server") String macClientToServer,
                                                       @JsonProperty("mac_server_to_client") String macServerToClient,
                                                       @JsonProperty("compression_client_to_server") String compressionClientToServer,
                                                       @JsonProperty("compression_server_to_client") String compressionServerToClient) {
        return new AutoValue_SshNegotiatedAlgorithmsReport(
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
