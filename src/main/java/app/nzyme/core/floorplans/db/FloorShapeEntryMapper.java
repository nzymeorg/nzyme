package app.nzyme.core.floorplans.db;

import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

public class FloorShapeEntryMapper implements RowMapper<FloorShapeEntry> {

    private static final ObjectMapper OM = JsonMapper.builder().build();

    @Override
    public FloorShapeEntry map(ResultSet rs, StatementContext ctx) throws SQLException {
        return new FloorShapeEntry(
                rs.getObject("uuid", UUID.class),
                rs.getObject("floor_id", UUID.class),
                rs.getString("kind"),
                rs.getString("outdoor_type"),
                rs.getString("name"),
                rs.getBoolean("closed"),
                rs.getObject("path_loss_exponent", Float.class),
                OM.readValue(rs.getString("points"), new TypeReference<List<double[]>>() {}),
                rs.getString("room_use"),
                rs.getString("color"),
                rs.getString("landmark_type")
        );
    }

}
