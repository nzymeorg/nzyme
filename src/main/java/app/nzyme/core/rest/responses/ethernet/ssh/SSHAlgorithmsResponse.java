package app.nzyme.core.rest.responses.ethernet.ssh;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "The algorithms one side of an SSH session offered in its key exchange init, each list in the "
        + "order of preference of that side. At most 64 names are recorded per list, and names over 64 characters are "
        + "not recorded.")
@AutoValue
public abstract class SSHAlgorithmsResponse {

    @JsonProperty("kex")
    public abstract List<String> kex();

    @JsonProperty("host_key")
    public abstract List<String> hostKey();

    @JsonProperty("encryption_client_to_server")
    public abstract List<String> encryptionClientToServer();

    @JsonProperty("encryption_server_to_client")
    public abstract List<String> encryptionServerToClient();

    @JsonProperty("mac_client_to_server")
    public abstract List<String> macClientToServer();

    @JsonProperty("mac_server_to_client")
    public abstract List<String> macServerToClient();

    @JsonProperty("compression_client_to_server")
    public abstract List<String> compressionClientToServer();

    @JsonProperty("compression_server_to_client")
    public abstract List<String> compressionServerToClient();

    public static SSHAlgorithmsResponse create(Map<String, List<String>> algorithms) {
        return new AutoValue_SSHAlgorithmsResponse(
                algorithms.getOrDefault("kex", List.of()),
                algorithms.getOrDefault("host_key", List.of()),
                algorithms.getOrDefault("encryption_client_to_server", List.of()),
                algorithms.getOrDefault("encryption_server_to_client", List.of()),
                algorithms.getOrDefault("mac_client_to_server", List.of()),
                algorithms.getOrDefault("mac_server_to_client", List.of()),
                algorithms.getOrDefault("compression_client_to_server", List.of()),
                algorithms.getOrDefault("compression_server_to_client", List.of())
        );
    }

}
