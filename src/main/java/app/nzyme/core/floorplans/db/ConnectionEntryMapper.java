package app.nzyme.core.floorplans.db;

import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

public class ConnectionEntryMapper implements RowMapper<ConnectionEntry> {

    @Override
    public ConnectionEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return new ConnectionEntry(
                rs.getLong("id"),
                rs.getObject("uuid", UUID.class),
                rs.getObject("location_id", UUID.class),
                rs.getObject("infrastructure_a_id", UUID.class),
                rs.getObject("infrastructure_b_id", UUID.class),
                rs.getObject("speed_mbps", Integer.class),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

}
