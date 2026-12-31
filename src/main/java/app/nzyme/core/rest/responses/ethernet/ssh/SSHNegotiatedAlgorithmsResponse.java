package app.nzyme.core.rest.responses.ethernet.ssh;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "The algorithms client and server of an SSH session agreed on: the first name of each list "
        + "of the client that the server offered as well. A name is not set if the two had none in common or the "
        + "session was recorded without its algorithms.")
@AutoValue
public abstract class SSHNegotiatedAlgorithmsResponse {

    @Nullable
    @JsonProperty("kex")
    public abstract String kex();

    @Nullable
    @JsonProperty("host_key")
    public abstract String hostKey();

    @Nullable
    @JsonProperty("encryption_client_to_server")
    public abstract String encryptionClientToServer();

    @Nullable
    @JsonProperty("encryption_server_to_client")
    public abstract String encryptionServerToClient();

    @Nullable
    @JsonProperty("mac_client_to_server")
    @Schema(description = "Not set if the cipher of the direction authenticates on its own, like AES-GCM or "
            + "ChaCha20-Poly1305. No separate MAC is in use then.")
    public abstract String macClientToServer();

    @Nullable
    @JsonProperty("mac_server_to_client")
    @Schema(description = "Not set if the cipher of the direction authenticates on its own, like AES-GCM or "
            + "ChaCha20-Poly1305. No separate MAC is in use then.")
    public abstract String macServerToClient();

    @Nullable
    @JsonProperty("compression_client_to_server")
    public abstract String compressionClientToServer();

    @Nullable
    @JsonProperty("compression_server_to_client")
    public abstract String compressionServerToClient();

    public static SSHNegotiatedAlgorithmsResponse create(@Nullable String kex,
                                                         @Nullable String hostKey,
                                                         @Nullable String encryptionClientToServer,
                                                         @Nullable String encryptionServerToClient,
                                                         @Nullable String macClientToServer,
                                                         @Nullable String macServerToClient,
                                                         @Nullable String compressionClientToServer,
                                                         @Nullable String compressionServerToClient) {
        return new AutoValue_SSHNegotiatedAlgorithmsResponse(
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
