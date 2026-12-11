package app.nzyme.core.floorplans.db;

import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

public class TenantLocationFloorEntryMapper implements RowMapper<TenantLocationFloorEntry> {

    @Override
    public TenantLocationFloorEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return new TenantLocationFloorEntry(
                rs.getLong("id"),
                rs.getObject("uuid", UUID.class),
                rs.getObject("location_id", UUID.class),
                rs.getLong("number"),
                rs.getString("name"),
                rs.getFloat("ceiling_height"),
                rs.getFloat("path_loss_exponent"),
                rs.getObject("layout_floor_id", UUID.class),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

}
