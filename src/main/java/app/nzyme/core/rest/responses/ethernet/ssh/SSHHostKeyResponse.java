package app.nzyme.core.rest.responses.ethernet.ssh;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class SSHHostKeyResponse {

    @JsonProperty("key_type")
    @Schema(description = "Type of the public key, like ssh-ed25519 or ssh-rsa. For a host certificate, the type of "
            + "the key the certificate is for.")
    public abstract String keyType();

    @Nullable
    @JsonProperty("bits")
    @Schema(description = "Size of the key in bits, as ssh-keygen prints it. Not set for key types that are not known.")
    public abstract Integer bits();

    @JsonProperty("fingerprint")
    @Schema(description = "SHA256 fingerprint of the public key in the format of OpenSSH. For a host certificate, the "
            + "fingerprint of the key the certificate is for.")
    public abstract String fingerprint();

    @JsonProperty("certificate")
    @Schema(description = "If the server presented the key in a host certificate.")
    public abstract boolean certificate();

    public static SSHHostKeyResponse create(String keyType, @Nullable Integer bits, String fingerprint, boolean certificate) {
        return new AutoValue_SSHHostKeyResponse(keyType, bits, fingerprint, certificate);
    }

}
