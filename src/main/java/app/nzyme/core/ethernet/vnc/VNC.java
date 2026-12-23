package app.nzyme.core.ethernet.vnc;

import app.nzyme.core.ethernet.Ethernet;
import app.nzyme.core.ethernet.L4Type;
import app.nzyme.core.ethernet.remote.RemoteSessionQueries;

import java.util.List;
import java.util.Map;

public class VNC {

    public enum OrderColumn {

        SESSION_ID("s.tcp_session_key"),
        CLIENT_ADDRESS("MIN(tcp.source_address)"),
        CLIENT_MAC("MIN(tcp.source_mac)"),
        SERVER_ADDRESS("MIN(tcp.destination_address)"),
        SERVER_MAC("MIN(tcp.destination_mac)"),
        SECURITY_TYPE("MIN(s.security_type)"),
        AUTHENTICATION(RemoteSessionQueries.decided("s.authentication")),
        DESKTOP_NAME("MIN(s.desktop_name)"),
        CONNECTION_STATUS("MIN(" + RemoteSessionQueries.STATUS + ")"),
        BYTES_COUNT("MAX(s.bytes_count)"),
        ESTABLISHED_AT("MIN(s.established_at)"),
        DURATION("(MAX(s.most_recent_segment_time) - MIN(s.established_at))");

        private final String expression;

        OrderColumn(String expression) {
            this.expression = expression;
        }

        public String getExpression() {
            return expression;
        }

    }

    public enum Value {

        SECURITY_TYPE("security_type"),
        DESKTOP_NAME("desktop_name");

        private final String column;

        Value(String column) {
            this.column = column;
        }

        public String getColumn() {
            return column;
        }

    }

    private final RemoteSessionQueries sessions;

    public VNC(Ethernet ethernet) {
        Map<String, String> columns = RemoteSessionQueries.Source.columns(
                List.of("client_version", "server_version", "security_types_offered", "security_type",
                        "authentication", "failure_reason", "desktop_name", "framebuffer_width",
                        "framebuffer_height")
        );
        columns.put("security_types_offered", RemoteSessionQueries.listed("s.security_types_offered"));
        columns.put("authentication", RemoteSessionQueries.decided("s.authentication"));
        columns.put("reverse_connection", "BOOL_OR(s.reverse_connection)");

        this.sessions = new RemoteSessionQueries(
                ethernet.getNzyme(),
                new RemoteSessionQueries.Source("vnc_sessions", "tcp_session_key", L4Type.TCP, null, columns),
                VNCFilters::new
        );
    }

    public RemoteSessionQueries sessions() {
        return sessions;
    }

}
