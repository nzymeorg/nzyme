package app.nzyme.core.floorplans.db;

import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

public class InfrastructureEntryMapper implements RowMapper<InfrastructureEntry> {

    @Override
    public InfrastructureEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return new InfrastructureEntry(
                rs.getLong("id"),
                rs.getObject("uuid", UUID.class),
                rs.getObject("floor_id", UUID.class),
                rs.getString("device_type"),
                rs.getString("type_label"),
                rs.getString("name"),
                rs.getString("mac_address"),
                rs.getDouble("x"),
                rs.getDouble("y"),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

}
