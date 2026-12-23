package app.nzyme.core.ethernet.remote;

import app.nzyme.core.ethernet.L4MapperTools;
import app.nzyme.core.ethernet.l4.db.L4AddressData;
import jakarta.annotation.Nullable;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class RemoteSessionMapperTools {

    // Null when the TCP session of a session is not recorded, or no longer.
    @Nullable
    public static L4AddressData address(String prefix, ResultSet rs) throws SQLException {
        if (rs.getString(prefix + "_address") == null) {
            return null;
        }

        return L4MapperTools.fieldsToAddressData(prefix, rs);
    }

    public static List<String> textArray(String column, ResultSet rs) throws SQLException {
        Array array = rs.getArray(column);
        if (array == null) {
            return Collections.emptyList();
        }

        return Arrays.asList((String[]) array.getArray());
    }

    @Nullable
    public static Integer nullableInteger(String column, ResultSet rs) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    @Nullable
    public static Long nullableLong(String column, ResultSet rs) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

}
