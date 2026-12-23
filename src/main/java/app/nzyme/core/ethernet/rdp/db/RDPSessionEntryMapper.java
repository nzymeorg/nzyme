package app.nzyme.core.ethernet.rdp.db;

import app.nzyme.core.ethernet.remote.RemoteSessionMapperTools;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;

public class RDPSessionEntryMapper implements RowMapper<RDPSessionEntry> {

    @Override
    public RDPSessionEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return RDPSessionEntry.create(
                rs.getString("tcp_session_key"),
                RemoteSessionMapperTools.address("client", rs),
                RemoteSessionMapperTools.address("server", rs),
                rs.getString("cookie"),
                rs.getString("routing_token"),
                RemoteSessionMapperTools.textArray("requested_protocols", rs),
                RemoteSessionMapperTools.textArray("client_flags", rs),
                rs.getString("negotiation"),
                rs.getString("security_protocol"),
                rs.getString("negotiation_failure"),
                rs.getString("client_name"),
                RemoteSessionMapperTools.nullableLong("client_build", rs),
                RemoteSessionMapperTools.nullableLong("keyboard_layout", rs),
                RemoteSessionMapperTools.nullableInteger("desktop_width", rs),
                RemoteSessionMapperTools.nullableInteger("desktop_height", rs),
                rs.getString("correlation_id"),
                rs.getString("udp_transport"),
                rs.getLong("udp_bytes_count"),
                rs.getString("connection_status"),
                rs.getLong("bytes_count"),
                new DateTime(rs.getTimestamp("established_at")),
                rs.getTimestamp("terminated_at") == null ? null : new DateTime(rs.getTimestamp("terminated_at")),
                new DateTime(rs.getTimestamp("most_recent_segment_time")),
                rs.getLong("duration_ms")
        );
    }

}
