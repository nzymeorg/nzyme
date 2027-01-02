package app.nzyme.core.ethernet.ssh.db;

import app.nzyme.core.ethernet.remote.RemoteSessionMapperTools;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

public class SSHSessionEntryMapper implements RowMapper<SSHSessionEntry> {

    private final ObjectMapper om = JsonMapper.builder().build();

    @Override
    public SSHSessionEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return SSHSessionEntry.builder()
                .tcpSessionKey(rs.getString("tcp_session_key"))
                .clientVersionVersion(rs.getString("client_version_version"))
                .clientVersionSoftware(rs.getString("client_version_software"))
                .clientVersionComments(rs.getString("client_version_comments"))
                .serverVersionVersion(rs.getString("server_version_version"))
                .serverVersionSoftware(rs.getString("server_version_software"))
                .serverVersionComments(rs.getString("server_version_comments"))
                .kexAlgorithm(rs.getString("kex_algorithm"))
                .hostKeyAlgorithm(rs.getString("host_key_algorithm"))
                .encryptionAlgorithmClientToServer(rs.getString("encryption_algorithm_client_to_server"))
                .encryptionAlgorithmServerToClient(rs.getString("encryption_algorithm_server_to_client"))
                .macAlgorithmClientToServer(rs.getString("mac_algorithm_client_to_server"))
                .macAlgorithmServerToClient(rs.getString("mac_algorithm_server_to_client"))
                .compressionAlgorithmClientToServer(rs.getString("compression_algorithm_client_to_server"))
                .compressionAlgorithmServerToClient(rs.getString("compression_algorithm_server_to_client"))
                .hostKeyType(rs.getString("host_key_type"))
                .hostKeyCertificate((Boolean) rs.getObject("host_key_certificate"))
                .hostKeyBits(RemoteSessionMapperTools.nullableInteger("host_key_bits", rs))
                .hostKeyFingerprint(rs.getString("host_key_fingerprint"))
                .kexGroupBits(RemoteSessionMapperTools.nullableInteger("kex_group_bits", rs))
                .kexDhGroup(rs.getString("kex_dh_group"))
                .clientAlgorithms(algorithms(rs.getString("client_algorithms")))
                .serverAlgorithms(algorithms(rs.getString("server_algorithms")))
                .connectionStatus(rs.getString("connection_status"))
                .tunneledBytes(rs.getLong("tunneled_bytes"))
                .establishedAt(new DateTime(rs.getTimestamp("established_at")))
                .terminatedAt(rs.getTimestamp("terminated_at") == null
                        ? null : new DateTime(rs.getTimestamp("terminated_at")))
                .mostRecentSegmentTime(new DateTime(rs.getTimestamp("most_recent_segment_time")))
                .durationMs(rs.getLong("duration_ms"))
                .build();
    }

    @Nullable
    private Map<String, List<String>> algorithms(@Nullable String json) throws SQLException {
        if (json == null) {
            return null;
        }

        try {
            return om.readValue(json, new TypeReference<>() {});
        } catch (JacksonException e) {
            throw new SQLException("Could not read the algorithms of an SSH session.", e);
        }
    }

}
