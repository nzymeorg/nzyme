package app.nzyme.core.ethernet.vnc.db;

import app.nzyme.core.ethernet.remote.RemoteSessionMapperTools;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;

public class VNCSessionEntryMapper implements RowMapper<VNCSessionEntry> {

    @Override
    public VNCSessionEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return VNCSessionEntry.create(
                rs.getString("tcp_session_key"),
                RemoteSessionMapperTools.address("client", rs),
                RemoteSessionMapperTools.address("server", rs),
                rs.getString("client_version"),
                rs.getString("server_version"),
                RemoteSessionMapperTools.textArray("security_types_offered", rs),
                rs.getString("security_type"),
                rs.getString("authentication"),
                rs.getString("failure_reason"),
                rs.getString("desktop_name"),
                RemoteSessionMapperTools.nullableInteger("framebuffer_width", rs),
                RemoteSessionMapperTools.nullableInteger("framebuffer_height", rs),
                rs.getBoolean("reverse_connection"),
                rs.getString("connection_status"),
                rs.getLong("bytes_count"),
                new DateTime(rs.getTimestamp("established_at")),
                rs.getTimestamp("terminated_at") == null ? null : new DateTime(rs.getTimestamp("terminated_at")),
                new DateTime(rs.getTimestamp("most_recent_segment_time")),
                rs.getLong("duration_ms")
        );
    }

}
