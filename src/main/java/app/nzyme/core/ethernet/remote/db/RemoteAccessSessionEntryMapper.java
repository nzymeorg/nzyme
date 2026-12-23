package app.nzyme.core.ethernet.remote.db;

import app.nzyme.core.ethernet.remote.RemoteAccess;
import app.nzyme.core.ethernet.remote.RemoteAccessField;
import app.nzyme.core.ethernet.remote.RemoteAccessProtocol;
import app.nzyme.core.ethernet.remote.RemoteSessionMapperTools;
import com.google.common.collect.Maps;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;

public class RemoteAccessSessionEntryMapper implements RowMapper<RemoteAccessSessionEntry> {

    private final RemoteAccessProtocol protocol;

    public RemoteAccessSessionEntryMapper(RemoteAccessProtocol protocol) {
        this.protocol = protocol;
    }

    @Override
    public RemoteAccessSessionEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        Map<String, Object> attributes = Maps.newLinkedHashMap();
        for (RemoteAccessField field : protocol.fields()) {
            Object value = switch (field.type()) {
                case TEXT, ENUM -> rs.getString(field.name());
                case NUMBER -> RemoteSessionMapperTools.nullableLong(field.name(), rs);
                case FLAG -> {
                    boolean flag = rs.getBoolean(field.name());
                    yield rs.wasNull() ? null : flag;
                }
            };

            if (value != null) {
                attributes.put(field.name(), value);
            }
        }

        return RemoteAccessSessionEntry.create(
                rs.getString(RemoteAccess.KEY_COLUMN),
                RemoteSessionMapperTools.address("client", rs),
                RemoteSessionMapperTools.address("server", rs),
                attributes,
                rs.getString("connection_status"),
                rs.getLong("bytes_count"),
                new DateTime(rs.getTimestamp("established_at")),
                rs.getTimestamp("terminated_at") == null ? null : new DateTime(rs.getTimestamp("terminated_at")),
                new DateTime(rs.getTimestamp("most_recent_segment_time")),
                rs.getLong("duration_ms")
        );
    }

}
