package app.nzyme.core.ethernet.rdp.db;

import app.nzyme.core.ethernet.remote.RemoteSessionMapperTools;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;

public class RDPUdpTransportEntryMapper implements RowMapper<RDPUdpTransportEntry> {

    @Override
    public RDPUdpTransportEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return RDPUdpTransportEntry.create(
                rs.getString("udp_session_key"),
                rs.getString("tcp_session_key"),
                rs.getString("link_method"),
                rs.getString("mode"),
                rs.getString("handshake"),
                RemoteSessionMapperTools.nullableInteger("requested_version", rs),
                RemoteSessionMapperTools.nullableInteger("version", rs),
                rs.getInt("upstream_mtu"),
                rs.getInt("downstream_mtu"),
                rs.getString("correlation_id"),
                rs.getString("client_address"),
                rs.getInt("client_port"),
                rs.getString("server_address"),
                rs.getInt("server_port"),
                rs.getLong("bytes_count"),
                new DateTime(rs.getTimestamp("established_at")),
                rs.getTimestamp("terminated_at") == null ? null : new DateTime(rs.getTimestamp("terminated_at")),
                new DateTime(rs.getTimestamp("most_recent_segment_time")),
                rs.getLong("duration_ms")
        );
    }

}
