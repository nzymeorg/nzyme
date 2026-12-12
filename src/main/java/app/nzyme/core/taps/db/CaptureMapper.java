package app.nzyme.core.taps.db;

import app.nzyme.core.taps.Capture;
import app.nzyme.core.taps.CaptureOffload;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

public class CaptureMapper implements RowMapper<Capture> {

    private static final Logger LOG = LogManager.getLogger(CaptureMapper.class);

    private final ObjectMapper om = new ObjectMapper();

    @Override
    public Capture map(ResultSet rs, StatementContext ctx) throws SQLException {
        List<CaptureOffload> offloads = null;
        String offloadsJson = rs.getString("offloads");
        if (offloadsJson != null) {
            try {
                offloads = om.readValue(offloadsJson, new TypeReference<>() {});
            } catch (JacksonException e) {
                LOG.error("Skipping invalid offloads of capture [{}].", rs.getString("uuid"), e);
            }
        }

        return Capture.create(
                UUID.fromString(rs.getString("uuid")),
                rs.getString("interface"),
                rs.getString("capture_type"),
                rs.getBoolean("is_running"),
                rs.getLong("received"),
                rs.getLong("dropped_buffer"),
                rs.getLong("dropped_interface"),
                rs.getInt("cycle_time"),
                offloads,
                new DateTime(rs.getTimestamp("updated_at")),
                new DateTime(rs.getTimestamp("created_at"))
        );
    }

}
