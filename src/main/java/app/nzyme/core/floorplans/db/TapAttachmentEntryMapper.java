package app.nzyme.core.floorplans.db;

import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

public class TapAttachmentEntryMapper implements RowMapper<TapAttachmentEntry> {

    @Override
    public TapAttachmentEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return new TapAttachmentEntry(
                rs.getObject("uuid", UUID.class),
                rs.getObject("tap_uuid", UUID.class),
                rs.getString("attachment_type"),
                rs.getObject("infrastructure_id", UUID.class),
                rs.getObject("connection_id", UUID.class)
        );
    }

}
