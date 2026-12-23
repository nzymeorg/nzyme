package app.nzyme.core.ethernet.remote;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.ethernet.remote.db.RemoteAccessSessionEntryMapper;
import com.google.common.collect.Maps;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

public class RemoteAccess {

    public static final String TABLE = "remote_access_sessions";
    public static final String KEY_COLUMN = "session_key";

    private static final Map<String, String> ORDER_EXPRESSIONS = Map.of(
            "session_id", "s." + KEY_COLUMN,
            "client_address", "MIN(tcp.source_address)",
            "client_mac", "MIN(tcp.source_mac)",
            "server_address", "MIN(tcp.destination_address)",
            "server_mac", "MIN(tcp.destination_mac)",
            "connection_status", "MIN(" + RemoteSessionQueries.STATUS + ")",
            "bytes_count", "MAX(s.bytes_count)",
            "established_at", "MIN(s.established_at)",
            "duration", "(MAX(s.most_recent_segment_time) - MIN(s.established_at))"
    );

    private final Map<RemoteAccessProtocol, RemoteSessionQueries> sessions;
    private final Map<RemoteAccessProtocol, RemoteAccessSessionEntryMapper> mappers;

    public RemoteAccess(NzymeNode nzyme) {
        this.sessions = new EnumMap<>(RemoteAccessProtocol.class);
        this.mappers = new EnumMap<>(RemoteAccessProtocol.class);

        for (RemoteAccessProtocol protocol : RemoteAccessProtocol.values()) {
            Map<String, String> columns = Maps.newLinkedHashMap();
            for (RemoteAccessField field : protocol.fields()) {
                columns.put(field.name(), field.aggregate());
            }

            RemoteSessionQueries.Source source = new RemoteSessionQueries.Source(
                    TABLE, KEY_COLUMN, protocol.l4Type(), "s.protocol = '" + protocol.id() + "'", columns
            );

            sessions.put(protocol, new RemoteSessionQueries(nzyme, source, () -> new RemoteAccessFilters(protocol)));
            mappers.put(protocol, new RemoteAccessSessionEntryMapper(protocol));
        }
    }

    public RemoteSessionQueries sessions(RemoteAccessProtocol protocol) {
        return sessions.get(protocol);
    }

    public RemoteAccessSessionEntryMapper mapper(RemoteAccessProtocol protocol) {
        return mappers.get(protocol);
    }

    // What a list of the protocol is sorted by for a column the API names. Empty for a name that is no column.
    public static Optional<String> orderExpression(RemoteAccessProtocol protocol, String column) {
        String common = ORDER_EXPRESSIONS.get(column);
        if (common != null) {
            return Optional.of(common);
        }

        return protocol.field(column).map(RemoteAccessField::aggregate);
    }

}
