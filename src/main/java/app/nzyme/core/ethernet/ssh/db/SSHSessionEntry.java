package app.nzyme.core.ethernet.ssh.db;

import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;
import java.util.Map;

@AutoValue
public abstract class SSHSessionEntry {

    public abstract String tcpSessionKey();
    public abstract String clientVersionVersion();
    public abstract String clientVersionSoftware();
    @Nullable
    public abstract String clientVersionComments();
    public abstract String serverVersionVersion();
    public abstract String serverVersionSoftware();
    @Nullable
    public abstract String serverVersionComments();
    @Nullable
    public abstract String kexAlgorithm();
    @Nullable
    public abstract String hostKeyAlgorithm();
    @Nullable
    public abstract String encryptionAlgorithmClientToServer();
    @Nullable
    public abstract String encryptionAlgorithmServerToClient();
    @Nullable
    public abstract String macAlgorithmClientToServer();
    @Nullable
    public abstract String macAlgorithmServerToClient();
    @Nullable
    public abstract String compressionAlgorithmClientToServer();
    @Nullable
    public abstract String compressionAlgorithmServerToClient();
    @Nullable
    public abstract String hostKeyType();
    @Nullable
    public abstract Integer hostKeyBits();
    @Nullable
    public abstract String hostKeyFingerprint();
    @Nullable
    public abstract Boolean hostKeyCertificate();
    @Nullable
    public abstract Integer kexGroupBits();
    @Nullable
    public abstract String kexDhGroup();
    // Null in lists of sessions and for sessions recorded without their algorithms.
    @Nullable
    public abstract Map<String, List<String>> clientAlgorithms();
    @Nullable
    public abstract Map<String, List<String>> serverAlgorithms();
    public abstract String connectionStatus();
    public abstract long tunneledBytes();
    public abstract DateTime establishedAt();
    @Nullable
    public abstract DateTime terminatedAt();
    public abstract DateTime mostRecentSegmentTime();
    public abstract long durationMs();

    public static Builder builder() {
        return new AutoValue_SSHSessionEntry.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder tcpSessionKey(String tcpSessionKey);

        public abstract Builder clientVersionVersion(String clientVersionVersion);

        public abstract Builder clientVersionSoftware(String clientVersionSoftware);

        public abstract Builder clientVersionComments(String clientVersionComments);

        public abstract Builder serverVersionVersion(String serverVersionVersion);

        public abstract Builder serverVersionSoftware(String serverVersionSoftware);

        public abstract Builder serverVersionComments(String serverVersionComments);

        public abstract Builder kexAlgorithm(String kexAlgorithm);

        public abstract Builder hostKeyAlgorithm(String hostKeyAlgorithm);

        public abstract Builder encryptionAlgorithmClientToServer(String encryptionAlgorithmClientToServer);

        public abstract Builder encryptionAlgorithmServerToClient(String encryptionAlgorithmServerToClient);

        public abstract Builder macAlgorithmClientToServer(String macAlgorithmClientToServer);

        public abstract Builder macAlgorithmServerToClient(String macAlgorithmServerToClient);

        public abstract Builder compressionAlgorithmClientToServer(String compressionAlgorithmClientToServer);

        public abstract Builder compressionAlgorithmServerToClient(String compressionAlgorithmServerToClient);

        public abstract Builder hostKeyType(String hostKeyType);

        public abstract Builder hostKeyBits(Integer hostKeyBits);

        public abstract Builder hostKeyFingerprint(String hostKeyFingerprint);

        public abstract Builder hostKeyCertificate(Boolean hostKeyCertificate);

        public abstract Builder kexGroupBits(Integer kexGroupBits);

        public abstract Builder kexDhGroup(String kexDhGroup);

        public abstract Builder clientAlgorithms(Map<String, List<String>> clientAlgorithms);

        public abstract Builder serverAlgorithms(Map<String, List<String>> serverAlgorithms);

        public abstract Builder connectionStatus(String connectionStatus);

        public abstract Builder tunneledBytes(long tunneledBytes);

        public abstract Builder establishedAt(DateTime establishedAt);

        public abstract Builder terminatedAt(DateTime terminatedAt);

        public abstract Builder mostRecentSegmentTime(DateTime mostRecentSegmentTime);

        public abstract Builder durationMs(long durationMs);

        public abstract SSHSessionEntry build();
    }
}
