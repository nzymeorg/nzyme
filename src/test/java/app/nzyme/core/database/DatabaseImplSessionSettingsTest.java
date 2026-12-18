package app.nzyme.core.database;

import org.testng.annotations.Test;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.testng.Assert.*;

public class DatabaseImplSessionSettingsTest {

    @Test
    public void testServerVersionCheck() {
        try {
            DatabaseImpl.assertSupportedServerVersion(130014, "13.14");
            fail("Expected exception.");
        } catch (RuntimeException e) {
            assertTrue(e.getMessage().contains("needs PostgreSQL 14 or newer"));
            assertTrue(e.getMessage().contains("recommends 15 or newer"));
        }

        DatabaseImpl.assertSupportedServerVersion(140013, "14.13");
        DatabaseImpl.assertSupportedServerVersion(150008, "15.8");
        DatabaseImpl.assertSupportedServerVersion(180004, "18.4");
    }

    @Test
    public void testConnectionInitSql() {
        assertEquals(DatabaseImpl.buildConnectionInitSql(64), "SET work_mem = '64MB'; SET jit = off");
        // Clamped to the allowed range.
        assertEquals(DatabaseImpl.buildConnectionInitSql(1), "SET work_mem = '4MB'; SET jit = off");
        assertEquals(DatabaseImpl.buildConnectionInitSql(100000), "SET work_mem = '4096MB'; SET jit = off");
    }

    @Test
    public void testSessionSettingsFollowChanges() throws SQLException {
        FakeDatabase db = new FakeDatabase();
        SessionSettingsDataSource dataSource = new SessionSettingsDataSource(db.dataSource());

        dataSource.getConnection();
        assertTrue(db.executed.isEmpty());

        assertTrue(dataSource.setInitSql("SET work_mem = '64MB'; SET jit = off"));
        assertFalse(dataSource.setInitSql("SET work_mem = '64MB'; SET jit = off"));
        dataSource.getConnection();
        assertEquals(db.executed, List.of("SET work_mem = '64MB'; SET jit = off"));

        assertTrue(dataSource.setInitSql("SET work_mem = '128MB'; SET jit = off"));
        dataSource.getConnection();
        assertEquals(db.executed.get(1), "SET work_mem = '128MB'; SET jit = off");

        assertTrue(dataSource.setInitSql(null));
        dataSource.getConnection();
        assertEquals(db.executed.size(), 2);
        assertEquals(db.closedConnections, 0);
    }

    @Test
    public void testConnectionIsClosedWhenSessionSettingsFail() {
        FakeDatabase db = new FakeDatabase();
        db.failStatements = true;
        SessionSettingsDataSource dataSource = new SessionSettingsDataSource(db.dataSource());
        dataSource.setInitSql("SET work_mem = '64MB'; SET jit = off");

        try {
            dataSource.getConnection();
            fail("Expected exception.");
        } catch (SQLException e) {
            assertEquals(db.closedConnections, 1);
        }
    }

    private static class FakeDatabase {

        final List<String> executed = new ArrayList<>();
        int closedConnections = 0;
        boolean failStatements = false;

        DataSource dataSource() {
            return proxy(DataSource.class, (method, args) -> method.equals("getConnection") ? connection() : null);
        }

        private Connection connection() {
            return proxy(Connection.class, (method, args) -> {
                if (method.equals("createStatement")) {
                    return statement();
                }
                if (method.equals("close")) {
                    closedConnections++;
                }
                return null;
            });
        }

        private Statement statement() {
            return proxy(Statement.class, (method, args) -> {
                if (method.equals("execute")) {
                    if (failStatements) {
                        throw new SQLException("Statement failed.");
                    }
                    executed.add((String) args[0]);
                    return true;
                }
                return null;
            });
        }

        private interface Call {
            Object handle(String method, Object[] args) throws SQLException;
        }

        @SuppressWarnings("unchecked")
        private static <T> T proxy(Class<T> type, Call call) {
            return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> call.handle(method.getName(), args));
        }

    }

}
