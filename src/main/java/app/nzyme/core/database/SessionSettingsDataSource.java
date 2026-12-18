package app.nzyme.core.database;

import jakarta.annotation.Nullable;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.Objects;
import java.util.logging.Logger;

/*
 * Runs the session settings on every connection the pool opens. The pool cannot change its own init SQL once it
 * runs, and the settings must be able to change without a restart.
 */
public class SessionSettingsDataSource implements DataSource {

    private final DataSource delegate;

    @Nullable
    private volatile String initSql;

    public SessionSettingsDataSource(DataSource delegate) {
        this.delegate = delegate;
    }

    // Only affects connections opened from now on. Returns if the SQL changed.
    public boolean setInitSql(@Nullable String initSql) {
        if (Objects.equals(this.initSql, initSql)) {
            return false;
        }

        this.initSql = initSql;
        return true;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return initialize(delegate.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return initialize(delegate.getConnection(username, password));
    }

    private Connection initialize(Connection connection) throws SQLException {
        String sql = this.initSql;
        if (sql == null) {
            return connection;
        }

        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException | RuntimeException e) {
            try {
                connection.close();
            } catch (SQLException ignored) {
            }

            throw e;
        }

        return connection;
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return delegate.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        delegate.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        delegate.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return delegate.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return delegate.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        return delegate.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return delegate.isWrapperFor(iface);
    }

}
