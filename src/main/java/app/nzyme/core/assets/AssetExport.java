package app.nzyme.core.assets;

import app.nzyme.core.ethernet.remote.RemoteAccess;
import app.nzyme.core.ethernet.remote.RemoteAccessField;
import app.nzyme.core.ethernet.remote.RemoteAccessProtocol;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.db.AssetEntry;
import app.nzyme.core.assets.recognition.DeviceRecognition;
import app.nzyme.core.assets.recognition.db.RecognitionEntry;
import app.nzyme.core.assets.recognition.db.RecognitionEvidenceEntry;
import app.nzyme.core.context.db.MacAddressContextEntry;
import app.nzyme.core.crypto.Crypto;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.Tools;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.bouncycastle.bcpg.ArmoredOutputStream;
import org.bouncycastle.bcpg.CompressionAlgorithmTags;
import org.bouncycastle.openpgp.PGPCompressedDataGenerator;
import org.bouncycastle.openpgp.PGPEncryptedData;
import org.bouncycastle.openpgp.PGPEncryptedDataGenerator;
import org.bouncycastle.openpgp.PGPException;
import org.bouncycastle.openpgp.PGPLiteralData;
import org.bouncycastle.openpgp.PGPLiteralDataGenerator;
import org.bouncycastle.openpgp.PGPPublicKey;
import org.bouncycastle.openpgp.PGPPublicKeyRing;
import org.bouncycastle.openpgp.PGPPublicKeyRingCollection;
import org.bouncycastle.openpgp.PGPUtil;
import org.bouncycastle.openpgp.operator.jcajce.JcaKeyFingerprintCalculator;
import org.bouncycastle.openpgp.operator.jcajce.JcePGPDataEncryptorBuilder;
import org.bouncycastle.openpgp.operator.jcajce.JcePublicKeyKeyEncryptionMethodGenerator;
import org.bouncycastle.util.encoders.Hex;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.result.ResultIterable;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.postgresql.util.PGobject;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

public class AssetExport {

    private static final Logger LOG = LogManager.getLogger(AssetExport.class);

    public static final int MAX_DESCRIPTION_LENGTH = 500;

    public enum Format {
        PLAIN,
        ENCRYPTED,
        BUNDLE
    }

    private static final int FORMAT = 3;
    private static final int MAX_VALUES_PER_ATTRIBUTE = 100_000;
    private static final int MAX_ROWS = 1_000_000;
    private static final int MAX_ENDED_RECOGNITIONS = 10_000;
    private static final int BUFFER_SIZE = 1 << 16;
    private static final String KEY_RESOURCE = "/pgp/asset-export-public.asc";

    // Rows are held in memory one fetch at a time, and a row can hold a client hello of some 60 KB.
    private static final int FETCH_SIZE = 100;

    private static final String TAP_DIMENSION = "TAP";

    // No character outside of ASCII is written as it is: a name with a right-to-left override would read reversed.
    private static final JsonMapper JSON = JsonMapper.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build();

    private static final int MAX_RUNNING = 2;
    private static final Set<UUID> RUNNING = new HashSet<>();

    public record Key(PGPPublicKey encryption, String fingerprint, String user) { }

    private interface Rows {
        ResultIterable<Map<String, Object>> read(Handle handle);
    }

    private final NzymeNode nzyme;
    private final List<String> limited = new ArrayList<>();

    private Writer out;
    private boolean firstKey = true;

    // One instance writes one export.
    public AssetExport(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    @Nullable
    public static Closeable tryStart(UUID userId) {
        synchronized (RUNNING) {
            if (RUNNING.size() >= MAX_RUNNING || !RUNNING.add(userId)) {
                return null;
            }
        }

        AtomicBoolean given = new AtomicBoolean(true);
        return () -> {
            if (given.compareAndSet(true, false)) {
                synchronized (RUNNING) {
                    RUNNING.remove(userId);
                }
            }
        };
    }

    public static String fileName(AssetEntry asset) {
        // Goes into a response header: nothing but the digits of the address.
        return "nzyme-asset-export-" + asset.mac().toLowerCase(Locale.ROOT).replaceAll("[^0-9a-f]", "") + "-"
                + DateTime.now(DateTimeZone.UTC).toString("yyyyMMdd-HHmmss");
    }

    // taps: the taps of the tenant whose records the user may read. Sessions and logs are read from them only.
    public void write(AssetEntry asset, TimeRange timeRange, List<UUID> taps, @Nullable String description,
                      Format format, String fileName, OutputStream target) throws IOException {
        Key key;
        try {
            key = key();
        } catch (Exception e) {
            throw new IOException("Could not read the key for asset exports.", e);
        }

        switch (format) {
            case PLAIN -> {
                OutputStream plain = new BufferedOutputStream(target, BUFFER_SIZE);
                document(asset, timeRange, taps, description, plain);
                plain.flush();
            }
            case ENCRYPTED -> {
                // Not closed when the document fails: an unfinished message does not decrypt, a closed one would.
                OutputStream encrypted = encrypting(new BufferedOutputStream(target, BUFFER_SIZE), key.encryption(),
                        fileName + ".json");
                document(asset, timeRange, taps, description, encrypted);
                encrypted.close();
            }
            case BUNDLE -> {
                Map<String, Object> about = new LinkedHashMap<>();
                about.put("file_name", fileName);
                about.put("key_fingerprint", key.fingerprint());
                about.put("key_user", key.user());

                DataOutputStream frames = new DataOutputStream(new BufferedOutputStream(target, BUFFER_SIZE));
                frame(frames, 'M', JSON.writeValueAsBytes(about));

                OutputStream encrypted = encrypting(new BufferedOutputStream(new Frames(frames, 'E'), BUFFER_SIZE),
                        key.encryption(), fileName + ".json");
                OutputStream plain = new BufferedOutputStream(new Frames(frames, 'P'), BUFFER_SIZE);
                OutputStream both = new OutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        plain.write(b);
                        encrypted.write(b);
                    }

                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        plain.write(b, off, len);
                        encrypted.write(b, off, len);
                    }

                    @Override
                    public void flush() throws IOException {
                        plain.flush();
                    }
                };

                document(asset, timeRange, taps, description, both);
                both.flush();
                encrypted.close();

                frame(frames, 'D', JSON.writeValueAsBytes(Map.of("limited", limited)));
                frames.flush();
            }
        }
    }

    private static void frame(DataOutputStream frames, char type, byte[] payload) throws IOException {
        frames.writeByte(type);
        frames.writeInt(payload.length);
        frames.write(payload);
    }

    private static final class Frames extends OutputStream {

        private final DataOutputStream frames;
        private final char type;

        private Frames(DataOutputStream frames, char type) {
            this.frames = frames;
            this.type = type;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return;
            }

            frames.writeByte(type);
            frames.writeInt(len);
            frames.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            frames.flush();
        }

    }

    private static OutputStream encrypting(OutputStream target, PGPPublicKey key, String name) throws IOException {
        try {
            ArmoredOutputStream armor = ArmoredOutputStream.builder().clearHeaders().build(target);

            PGPEncryptedDataGenerator encryption = new PGPEncryptedDataGenerator(
                    new JcePGPDataEncryptorBuilder(PGPEncryptedData.AES_256)
                            .setWithIntegrityPacket(true)
                            .setSecureRandom(new SecureRandom())
                            .setProvider("BC")
            );
            encryption.addMethod(new JcePublicKeyKeyEncryptionMethodGenerator(key).setProvider("BC"));
            OutputStream encrypted = encryption.open(armor, new byte[BUFFER_SIZE]);

            PGPCompressedDataGenerator compression = new PGPCompressedDataGenerator(CompressionAlgorithmTags.ZLIB);
            OutputStream compressed = compression.open(encrypted, new byte[BUFFER_SIZE]);

            PGPLiteralDataGenerator literal = new PGPLiteralDataGenerator();
            OutputStream content = literal.open(compressed, PGPLiteralData.BINARY, name, new Date(), new byte[BUFFER_SIZE]);

            return new FilterOutputStream(content) {
                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    content.write(b, off, len);
                }

                @Override
                public void close() throws IOException {
                    literal.close();
                    compression.close();
                    encryption.close();
                    armor.close();
                    target.flush();
                }
            };
        } catch (PGPException e) {
            throw new IOException("Could not encrypt the asset export.", e);
        }
    }

    private void document(AssetEntry asset, TimeRange timeRange, List<UUID> taps, @Nullable String description,
                          OutputStream target) throws IOException {
        // Read before the first byte is written: a failure here is still answered as one.
        Map<String, Object> device = asset(asset);
        List<Map<String, Object>> mdnsServices = mdnsServices(asset, timeRange);
        List<Map<String, Object>> recognizedAs = recognitions(nzyme.getAssetsManager().recognition()
                .findActiveOfAsset(asset.organizationId(), asset.tenantId(), asset.mac()));
        List<Map<String, Object>> previouslyRecognizedAs = recognitions(nzyme.getAssetsManager().recognition()
                .findEndedOfAsset(asset.organizationId(), asset.tenantId(), asset.mac(), MAX_ENDED_RECOGNITIONS + 1));
        if (previouslyRecognizedAs.size() > MAX_ENDED_RECOGNITIONS) {
            previouslyRecognizedAs.remove(MAX_ENDED_RECOGNITIONS);
            limited.add("previously_recognized_as: cut to the " + MAX_ENDED_RECOGNITIONS + " most recent");
        }
        Map<String, Object> tapsRead = tapsRead(asset, taps);

        out = new OutputStreamWriter(target, StandardCharsets.UTF_8);
        out.write("{");

        value("format", FORMAT);
        value("kind", "nzyme_asset_export");
        value("created_at", time(DateTime.now()));
        value("nzyme_version", nzyme.getVersion().getShortVersionString());
        value("device_description", description == null || description.isBlank() ? null : description.trim());

        Map<String, Object> range = new LinkedHashMap<>();
        range.put("from", time(timeRange.from()));
        range.put("to", time(timeRange.to()));
        value("time_range", range);
        value("taps", tapsRead);

        key("asset");
        out.write("{");
        boolean first = true;
        for (Map.Entry<String, Object> field : device.entrySet()) {
            out.write((first ? "\n    " : ",\n    ") + JSON.writeValueAsString(field.getKey()) + ": "
                    + JSON.writeValueAsString(field.getValue()));
            first = false;
        }
        out.write("\n  }");

        section("ip_addresses", handle -> ipAddresses(handle, asset, timeRange));
        section("hostnames", handle -> hostnames(handle, asset, timeRange));
        attributes(asset, timeRange);
        list("mdns_services", mdnsServices);
        list("recognized_as", recognizedAs);
        list("previously_recognized_as", previouslyRecognizedAs);
        section("tags", handle -> tags(handle, asset));
        section("identity_duplicates", handle -> identityDuplicates(handle, asset, timeRange));
        section("identity_changes", handle -> identityChanges(handle, asset, timeRange));
        section("mac_address_links", handle -> macAddressLinks(handle, asset));
        section("connections", handle -> connections(handle, asset, timeRange));
        section("activity_by_hour", handle -> activity(handle, asset, timeRange));
        section("beacons", handle -> beacons(handle, asset, timeRange));

        if (taps.isEmpty()) {
            limited.add("sessions and logs (everything from dhcp_transactions on): left out, the user who created "
                    + "the export has access to none of the taps");
        } else {
            section("dhcp_transactions", handle -> dhcp(handle, asset, timeRange, taps));
            section("dns_names", handle -> dnsNames(handle, asset, timeRange, taps));
            section("tls_as_client", handle -> tls(handle, asset, timeRange, taps, true));
            section("tls_as_server", handle -> tls(handle, asset, timeRange, taps, false));
            section("ntp", handle -> ntp(handle, asset, timeRange, taps));
            section("names_answered", handle -> namesAnswered(handle, asset, timeRange, taps));
            section("dhcp_as_server", handle -> dhcpAsServer(handle, asset, timeRange, taps));
            section("tls_client_hellos", handle -> tlsHellos(handle, asset, timeRange, taps, true));
            section("tls_server_hellos", handle -> tlsHellos(handle, asset, timeRange, taps, false));
            section("sessions_as_client", handle -> sessions(handle, asset, timeRange, taps, true));
            section("sessions_as_server", handle -> sessions(handle, asset, timeRange, taps, false));
            section("ssh_as_client", handle -> ssh(handle, asset, timeRange, taps, true));
            section("ssh_as_server", handle -> ssh(handle, asset, timeRange, taps, false));
            section("vnc_as_client", handle -> vnc(handle, asset, timeRange, taps, true));
            section("vnc_as_server", handle -> vnc(handle, asset, timeRange, taps, false));
            section("rdp_as_client", handle -> rdp(handle, asset, timeRange, taps, true));
            section("rdp_as_server", handle -> rdp(handle, asset, timeRange, taps, false));
            for (RemoteAccessProtocol protocol : RemoteAccessProtocol.values()) {
                section(protocol.id() + "_as_client", handle -> remoteAccess(handle, protocol, asset, timeRange, taps, true));
                section(protocol.id() + "_as_server", handle -> remoteAccess(handle, protocol, asset, timeRange, taps, false));
            }
            section("snmp_as_manager", handle -> snmp(handle, asset, timeRange, taps, true));
            section("snmp_as_agent", handle -> snmp(handle, asset, timeRange, taps, false));
            section("vpn_tunnels", handle -> vpnTunnels(handle, asset, timeRange, taps));
            section("ipv6_transition_tunnels", handle -> transitionTunnels(handle, asset, timeRange, taps));
            section("arp", handle -> arp(handle, asset, timeRange, taps));
            section("ndp", handle -> ndp(handle, asset, timeRange, taps));
            section("router_advertisements", handle -> routerAdvertisements(handle, asset, timeRange, taps));
            section("icmp", handle -> icmp(handle, asset, timeRange, taps));
        }

        value("limited", limited);

        out.write("\n}\n");
        out.flush();
    }

    private Map<String, Object> tapsRead(AssetEntry asset, List<UUID> taps) {
        Map<String, Object> counts = nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FILTER (WHERE deleted = false) AS existing, " +
                                "COUNT(*) FILTER (WHERE deleted) AS deleted FROM taps " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("organization_id", asset.organizationId())
                        .bind("tenant_id", asset.tenantId())
                        .mapToMap()
                        .one()
        );
        long existing = ((Number) counts.get("existing")).longValue();

        if (!taps.isEmpty() && taps.size() < existing) {
            limited.add("sessions and logs: read from " + taps.size() + " of " + existing + " taps, the user who "
                    + "created the export has no access to the others");
        }

        Map<String, Object> read = new LinkedHashMap<>();
        read.put("sessions_and_logs_read_from", taps.size());
        read.put("existing", existing);
        read.put("deleted_and_not_read", ((Number) counts.get("deleted")).longValue());

        return read;
    }

    private void key(String name) throws IOException {
        out.write((firstKey ? "\n  " : ",\n  ") + JSON.writeValueAsString(name) + ": ");
        firstKey = false;
    }

    private void value(String name, Object value) throws IOException {
        key(name);
        out.write(JSON.writeValueAsString(value));
    }

    private void list(String name, List<Map<String, Object>> rows) throws IOException {
        key(name);
        out.write("[");
        for (int i = 0; i < rows.size(); i++) {
            out.write((i == 0 ? "\n    " : ",\n    ") + JSON.writeValueAsString(rows.get(i)));
        }
        out.write(rows.isEmpty() ? "]" : "\n  ]");
    }

    /*
     * Rows are only handed over one fetch at a time in a transaction and with a fetch size. Without them the
     * driver reads every row into memory. A section that fails keeps its rows and is named in the export.
     */
    private void section(String name, Rows rows) throws IOException {
        key(name);
        out.write("[");
        // A statement can run for long. The client has what was written so far, and one that left is noticed here.
        out.flush();

        long[] written = {0};
        try {
            nzyme.getDatabase().useTransaction(handle -> {
                try (Stream<Map<String, Object>> stream = rows.read(handle).stream()) {
                    Iterator<Map<String, Object>> all = stream.iterator();
                    while (all.hasNext()) {
                        Map<String, Object> row = all.next();
                        if (written[0] == MAX_ROWS) {
                            limited.add(name + ": cut to " + MAX_ROWS + " records");
                            break;
                        }

                        out.write((written[0] == 0 ? "\n    " : ",\n    ") + JSON.writeValueAsString(row));
                        written[0]++;
                    }
                }
            });
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            LOG.error("Could not read [{}] to its end for an asset export.", name, e);
            limited.add(name + ": incomplete, it could not be read to its end");
        }

        out.write(written[0] == 0 ? "]" : "\n  ]");
    }

    private Map<String, Object> asset(AssetEntry asset) {
        Map<String, Object> device = new LinkedHashMap<>();
        device.put("mac", asset.mac());
        device.put("mac_randomized", Tools.macAddressIsRandomized(asset.mac()));
        device.put("hardware_vendor", nzyme.getOuiService().lookup(asset.mac()).orElse(null));
        device.put("first_seen", time(asset.firstSeen()));
        device.put("last_seen", time(asset.lastSeen()));

        Optional<MacAddressContextEntry> context = nzyme.getContextService()
                .findMacAddressContext(asset.mac(), asset.organizationId(), asset.tenantId());
        device.put("name", context.map(MacAddressContextEntry::name).orElse(null));
        device.put("description", context.map(MacAddressContextEntry::description).orElse(null));
        device.put("notes", context.map(MacAddressContextEntry::notes).orElse(null));
        device.put("forwards_traffic", nzyme.getAssetsManager().recognition()
                .evaluationStateOf(asset.organizationId(), asset.tenantId(), asset.mac())
                .map(DeviceRecognition.EvaluationState::forwards).orElse(null));

        return device;
    }

    private ResultIterable<Map<String, Object>> ipAddresses(Handle handle, AssetEntry asset, TimeRange timeRange) {
        return handle.createQuery("SELECT host(i.address) AS address, i.source, " + AssetManager.ipAddressClaimed("i") +
                        "AS claimed, MIN(i.first_seen) AS first_seen, MAX(i.last_seen) AS last_seen " +
                        "FROM assets_ip_addresses AS i WHERE i.asset_id = :asset_id " +
                        "AND i.last_seen >= :from AND i.first_seen <= :to GROUP BY i.asset_id, i.address, i.source " +
                        "ORDER BY MAX(i.last_seen) DESC, i.address ASC, i.source ASC LIMIT :limit")
                .bind("asset_id", asset.id())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "address", "source", "claimed", "first_seen", "last_seen"));
    }

    private ResultIterable<Map<String, Object>> hostnames(Handle handle, AssetEntry asset, TimeRange timeRange) {
        return handle.createQuery("SELECT hostname, source, MIN(first_seen) AS first_seen, MAX(last_seen) AS last_seen " +
                        "FROM assets_hostnames WHERE asset_id = :asset_id AND last_seen >= :from " +
                        "AND first_seen <= :to GROUP BY hostname, source " +
                        "ORDER BY MAX(last_seen) DESC, hostname ASC, source ASC LIMIT :limit")
                .bind("asset_id", asset.id())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "hostname", "source", "first_seen", "last_seen"));
    }

    private void attributes(AssetEntry asset, TimeRange timeRange) throws IOException {
        key("attributes");
        out.write("{");

        String[] dimension = {null};
        long[] written = {0};
        try {
            nzyme.getDatabase().useTransaction(handle -> {
                try (Stream<Map<String, Object>> stream = handle.createQuery(
                                "SELECT dimension, value, count, first_seen, last_seen FROM (" +
                                        "SELECT dimension, value, count, first_seen, last_seen, ROW_NUMBER() OVER (" +
                                        "PARTITION BY dimension ORDER BY last_seen DESC, value ASC) AS n " +
                                        "FROM assets_attributes WHERE organization_id = :organization_id " +
                                        "AND tenant_id = :tenant_id AND mac = :mac AND dimension <> :tap " +
                                        "AND last_seen >= :from AND first_seen <= :to) AS v " +
                                        "WHERE n <= :limit ORDER BY dimension, n")
                        .bind("organization_id", asset.organizationId())
                        .bind("tenant_id", asset.tenantId())
                        .bind("mac", asset.mac())
                        .bind("tap", TAP_DIMENSION)
                        .bind("from", timeRange.from())
                        .bind("to", timeRange.to())
                        .bind("limit", MAX_VALUES_PER_ATTRIBUTE + 1)
                        .setFetchSize(FETCH_SIZE)
                        .map((rs, ctx) -> row(rs, "dimension", "value", "count", "first_seen", "last_seen"))
                        .stream()) {
                    Iterator<Map<String, Object>> all = stream.iterator();
                    while (all.hasNext()) {
                        Map<String, Object> row = all.next();
                        String of = (String) row.remove("dimension");

                        if (!of.equals(dimension[0])) {
                            out.write((dimension[0] == null ? "\n    " : "\n    ],\n    ") + JSON.writeValueAsString(of) + ": [");
                            dimension[0] = of;
                            written[0] = 0;
                        }

                        if (written[0] == MAX_VALUES_PER_ATTRIBUTE) {
                            limited.add("attributes." + of + ": cut to the " + MAX_VALUES_PER_ATTRIBUTE
                                    + " most recently seen values");
                            continue;
                        }

                        out.write((written[0] == 0 ? "\n      " : ",\n      ") + JSON.writeValueAsString(row));
                        written[0]++;
                    }
                }
            });
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            LOG.error("Could not read the attributes to their end for an asset export.", e);
            limited.add("attributes: incomplete, they could not be read to their end");
        }

        out.write(dimension[0] == null ? "}" : "\n    ]\n  }");
    }

    private List<Map<String, Object>> mdnsServices(AssetEntry asset, TimeRange timeRange) {
        List<Map<String, Object>> services = new ArrayList<>();
        for (AssetMdnsServices.Entry s : nzyme.getAssetsManager().mdnsServices()
                .findAllOfAsset(asset.organizationId(), asset.tenantId(), asset.mac())) {
            if (s.lastSeen().isBefore(timeRange.from()) || s.firstSeen().isAfter(timeRange.to())) {
                continue;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("service_type", s.serviceType());
            row.put("instance", s.instance());
            row.put("host", s.host());
            row.put("port", s.port());
            row.put("txt", s.txt());
            row.put("first_seen", time(s.firstSeen()));
            row.put("last_seen", time(s.lastSeen()));
            services.add(row);
        }

        return services;
    }

    private static List<Map<String, Object>> recognitions(List<RecognitionEntry> entries) {
        List<Map<String, Object>> recognitions = new ArrayList<>();
        for (RecognitionEntry r : entries) {
            List<Map<String, Object>> evidence = new ArrayList<>();
            for (RecognitionEvidenceEntry e : r.evidence()) {
                Map<String, Object> hit = new LinkedHashMap<>();
                hit.put("observable", e.observable());
                hit.put("value", e.value());
                hit.put("weight", e.weight());
                evidence.add(hit);
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("definition_id", r.definitionId());
            row.put("definition_name", r.definitionName());
            row.put("category", r.categoryName());
            row.put("score", r.score());
            row.put("threshold", r.threshold());
            row.put("first_recognized_at", time(r.firstRecognizedAt()));
            row.put("ended_at", r.endedAt() == null ? null : time(r.endedAt()));
            row.put("end_reason", r.endReason());
            row.put("evidence", evidence);
            recognitions.add(row);
        }

        return recognitions;
    }

    private ResultIterable<Map<String, Object>> tags(Handle handle, AssetEntry asset) {
        return handle.createQuery("SELECT t.name, t.description FROM assets_tag_assignments AS a " +
                        "JOIN assets_tags AS t ON t.id = a.tag_id WHERE a.asset_id = :asset_id " +
                        "AND t.organization_id = :organization_id AND t.tenant_id = :tenant_id " +
                        "ORDER BY lower(t.name), t.id LIMIT :limit")
                .bind("asset_id", asset.id())
                .bind("organization_id", asset.organizationId())
                .bind("tenant_id", asset.tenantId())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "name", "description"));
    }

    // The stacks name the taps that recorded them, which an export does not hold.
    private ResultIterable<Map<String, Object>> identityDuplicates(Handle handle, AssetEntry asset, TimeRange timeRange) {
        return handle.createQuery("SELECT stack_count, session_count, (SELECT jsonb_agg(CASE WHEN jsonb_typeof(s) = 'object' THEN s - 'taps' ELSE s END) " +
                        "FROM jsonb_array_elements(CASE WHEN jsonb_typeof(stacks) = 'array' THEN stacks ELSE '[]'::jsonb END) AS s) " +
                        "AS stacks, first_seen, last_seen FROM assets_identity_duplicate_findings " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id AND mac = :mac " +
                        "AND last_seen >= :from AND first_seen <= :to ORDER BY last_seen DESC, id DESC LIMIT :limit")
                .bind("organization_id", asset.organizationId())
                .bind("tenant_id", asset.tenantId())
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "stack_count", "session_count", "stacks", "first_seen", "last_seen"));
    }

    private ResultIterable<Map<String, Object>> identityChanges(Handle handle, AssetEntry asset, TimeRange timeRange) {
        return handle.createQuery("SELECT score, changes, previous_fingerprint, new_fingerprint, first_seen, last_seen " +
                        "FROM assets_identity_change_findings WHERE organization_id = :organization_id " +
                        "AND tenant_id = :tenant_id AND mac = :mac AND last_seen >= :from AND first_seen <= :to " +
                        "ORDER BY last_seen DESC, id DESC LIMIT :limit")
                .bind("organization_id", asset.organizationId())
                .bind("tenant_id", asset.tenantId())
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "score", "changes", "previous_fingerprint", "new_fingerprint", "first_seen",
                        "last_seen"));
    }

    private ResultIterable<Map<String, Object>> macAddressLinks(Handle handle, AssetEntry asset) {
        return handle.createQuery("SELECT CASE WHEN predecessor_mac = :mac THEN 'successor' ELSE 'predecessor' END AS other_is, " +
                        "CASE WHEN predecessor_mac = :mac THEN successor_mac ELSE predecessor_mac END AS other_mac, " +
                        "kind, confidence, status, evidence, predecessor_last_seen, successor_first_seen, detected_at " +
                        "FROM assets_links WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                        "AND (predecessor_mac = :mac OR successor_mac = :mac) ORDER BY detected_at DESC, id DESC LIMIT :limit")
                .bind("organization_id", asset.organizationId())
                .bind("tenant_id", asset.tenantId())
                .bind("mac", asset.mac())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "other_is", "other_mac", "kind", "confidence", "status", "evidence",
                        "predecessor_last_seen", "successor_first_seen", "detected_at"));
    }

    private ResultIterable<Map<String, Object>> connections(Handle handle, AssetEntry asset, TimeRange timeRange) {
        return handle.createQuery("SELECT direction, l4_type, peer_type, peer_mac, host(peer_address) AS peer_address, " +
                        "peer_asn_number, peer_asn_name, peer_country_code, port, protocol, SUM(sessions) AS sessions, " +
                        "SUM(bytes_rx) AS bytes_rx, SUM(bytes_tx) AS bytes_tx, MIN(first_seen) AS first_seen, " +
                        "MAX(last_seen) AS last_seen FROM assets_communication " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id AND mac = :mac " +
                        "AND last_seen >= :from AND first_seen <= :to " +
                        "GROUP BY direction, l4_type, peer_type, peer_mac, peer_address, peer_asn_number, peer_asn_name, " +
                        "peer_country_code, port, protocol ORDER BY SUM(sessions) DESC, MAX(last_seen) DESC, " +
                        "direction, l4_type, peer_type, peer_mac, peer_address, peer_asn_number, peer_asn_name, " +
                        "peer_country_code, port, protocol LIMIT :limit")
                .bind("organization_id", asset.organizationId())
                .bind("tenant_id", asset.tenantId())
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "direction", "l4_type", "peer_type", "peer_mac", "peer_address",
                        "peer_asn_number", "peer_asn_name", "peer_country_code", "port", "protocol", "sessions",
                        "bytes_rx", "bytes_tx", "first_seen", "last_seen"));
    }

    // The highest count of a tap per hour: taps that record the same traffic would add up to more than there was.
    private ResultIterable<Map<String, Object>> activity(Handle handle, AssetEntry asset, TimeRange timeRange) {
        return handle.createQuery("SELECT bucket AS hour, MAX(arp_packets) AS arp_packets, " +
                        "MAX(ndp_messages) AS ndp_messages, MAX(dhcp_transactions) AS dhcp_transactions, " +
                        "MAX(dns_queries) AS dns_queries, MAX(tcp_sessions) AS tcp_sessions, " +
                        "MAX(udp_sessions) AS udp_sessions, MAX(bytes_rx) AS bytes_rx, MAX(bytes_tx) AS bytes_tx " +
                        "FROM assets_activity WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                        "AND mac = :mac AND bucket >= date_trunc('hour', :from::timestamptz, 'UTC') AND bucket <= :to " +
                        "GROUP BY bucket ORDER BY bucket DESC LIMIT :limit")
                .bind("organization_id", asset.organizationId())
                .bind("tenant_id", asset.tenantId())
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "hour", "arp_packets", "ndp_messages", "dhcp_transactions", "dns_queries",
                        "tcp_sessions", "udp_sessions", "bytes_rx", "bytes_tx"));
    }

    private ResultIterable<Map<String, Object>> beacons(Handle handle, AssetEntry asset, TimeRange timeRange) {
        return handle.createQuery("SELECT b.type, b.destination_host, host(b.destination_address) AS destination_address, " +
                        "b.destination_port, host(s.source_address) AS source_address, s.checkin_count, " +
                        "s.interval_seconds, s.interval_jitter, s.regularity, s.first_seen, s.last_seen " +
                        "FROM beacon_sources AS s JOIN beacons AS b ON b.id = s.beacon_id " +
                        "WHERE b.organization_id = :organization_id AND b.tenant_id = :tenant_id " +
                        "AND s.source_mac = :mac AND s.last_seen >= :from AND s.first_seen <= :to " +
                        "ORDER BY s.checkin_count DESC, s.id ASC LIMIT :limit")
                .bind("organization_id", asset.organizationId())
                .bind("tenant_id", asset.tenantId())
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "type", "destination_host", "destination_address", "destination_port",
                        "source_address", "checkin_count", "interval_seconds", "interval_jitter", "regularity",
                        "first_seen", "last_seen"));
    }

    /*
     * Taps that record the same traffic each have their own records of it. What is counted is counted per tap,
     * and the count of the tap that counted the most is taken, never the sum over the taps.
     *
     * ranges: columns whose value depends on where a tap sits, like a TTL. Grouping by them would give every
     * tap rows of its own, so their lowest and highest values are given instead.
     */
    private ResultIterable<Map<String, Object>> perTap(Handle handle, AssetEntry asset, TimeRange timeRange,
                                                       List<UUID> taps, String columns, List<String> ranges,
                                                       String count, String countName, String time, String from,
                                                       String tap, String where, String... names) {
        StringBuilder positions = new StringBuilder();
        for (int i = 1; i <= names.length; i++) {
            positions.append(i).append(", ");
        }
        String grouped = String.join(", ", names);

        StringBuilder inner = new StringBuilder();
        StringBuilder outer = new StringBuilder();
        List<String> result = new ArrayList<>(List.of(names));
        for (String range : ranges) {
            inner.append(", MIN(").append(range).append(") AS ").append(range).append("_min, MAX(").append(range)
                    .append(") AS ").append(range).append("_max");
            outer.append(", MIN(").append(range).append("_min) AS ").append(range).append("_min, MAX(").append(range)
                    .append("_max) AS ").append(range).append("_max");
            result.add(range + "_min");
            result.add(range + "_max");
        }
        result.add(countName);
        result.add("last_seen");

        return handle.createQuery("SELECT " + grouped + outer + ", MAX(n) AS " + countName + ", " +
                        "MAX(last_seen) AS last_seen FROM (SELECT " + columns + inner + ", " + count + " AS n, " +
                        "MAX(" + time + ") AS last_seen FROM " + from + " WHERE " + tap + " IN (<taps>) AND " + where +
                        " GROUP BY " + positions + tap + ") AS per_tap " +
                        "GROUP BY " + grouped + " ORDER BY MAX(n) DESC, " + grouped + " LIMIT :limit")
                .bindList("taps", taps)
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, result.toArray(new String[0])));
    }

    private ResultIterable<Map<String, Object>> dhcp(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "transaction_type, ip_version, options, additional_options, fingerprint, vendor_class, "
                        + "parameter_request_list, client_identifier, client_duid, hostname, fqdn",
                List.of(),
                "COUNT(*)", "transactions", "latest_packet", "dhcp_transactions", "tap_uuid",
                "client_mac = :mac AND latest_packet >= :from AND latest_packet <= :to",
                "transaction_type", "ip_version", "options", "additional_options", "fingerprint", "vendor_class",
                "parameter_request_list", "client_identifier", "client_duid", "hostname", "fqdn");
    }

    private ResultIterable<Map<String, Object>> dnsNames(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "data_value AS name, data_type AS type, server_port",
                List.of(),
                "COUNT(*)", "queries", "timestamp", "dns_log", "tap_uuid",
                "client_mac = :mac AND dns_type = 'query' AND timestamp >= :from AND timestamp <= :to",
                "name", "type", "server_port");
    }

    private ResultIterable<Map<String, Object>> tls(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps,
                                                    boolean asClient) {
        if (asClient) {
            return perTap(handle, asset, timeRange, taps,
                    "server_name, destination_port AS port, ja4, version, client_max_version, alpn_selected",
                    List.of(),
                    "COUNT(*)", "sessions", "established_at", "tls_sessions", "tap_uuid",
                    "source_mac = :mac AND established_at >= :from AND established_at <= :to",
                    "server_name", "port", "ja4", "version", "client_max_version", "alpn_selected");
        }

        return perTap(handle, asset, timeRange, taps,
                "destination_port AS port, version, cipher_suite, key_exchange_group, key_exchange_dh_group, "
                        + "alpn_selected, server_leaf_sha256, server_leaf_self_signed, chain_trusted",
                List.of("key_exchange_dh_bits"),
                "COUNT(*)", "sessions", "established_at", "tls_sessions", "tap_uuid",
                "destination_mac = :mac AND established_at >= :from AND established_at <= :to",
                "port", "version", "cipher_suite", "key_exchange_group", "key_exchange_dh_group", "alpn_selected",
                "server_leaf_sha256", "server_leaf_self_signed", "chain_trusted");
    }

    private ResultIterable<Map<String, Object>> ntp(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "host(server_address) AS server_address, client_version, client_mode, server_version, stratum, "
                        + "poll_interval",
                List.of(),
                "COUNT(*)", "transactions", "timestamp_client_transmit", "ntp_transactions", "tap_uuid",
                "client_mac = :mac AND timestamp_client_transmit >= :from AND timestamp_client_transmit <= :to",
                "server_address", "client_version", "client_mode", "server_version", "stratum", "poll_interval");
    }

    private ResultIterable<Map<String, Object>> namesAnswered(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "protocol, name",
                List.of(),
                "SUM(response_count)", "responses", "last_seen", "name_resolution_responses", "tap_uuid",
                "responder_mac = :mac AND last_seen >= :from AND first_seen <= :to",
                "protocol", "name");
    }

    private ResultIterable<Map<String, Object>> dhcpAsServer(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "t.ip_version, r->>'message_type' AS message_type, r->>'server_address' AS server_address, "
                        + "r->>'server_identifier' AS server_identifier, r->'routers' AS routers, "
                        + "r->'dns_servers' AS dns_servers, r->>'domain_name' AS domain_name, "
                        + "r->>'subnet_mask' AS subnet_mask, r->'lease_time_seconds' AS lease_time_seconds",
                List.of(),
                "COUNT(*)", "transactions", "t.latest_packet",
                "dhcp_transactions AS t, jsonb_array_elements(CASE WHEN jsonb_typeof(t.server_responses) = 'array' "
                        + "THEN t.server_responses ELSE '[]'::jsonb END) AS r",
                "t.tap_uuid",
                "t.latest_packet >= :from AND t.latest_packet <= :to AND r->>'server_mac' = :mac",
                "ip_version", "message_type", "server_address", "server_identifier", "routers", "dns_servers",
                "domain_name", "subnet_mask", "lease_time_seconds");
    }

    /*
     * One client hello per JA4, the most recent: browsers shuffle their extensions, so that nearly every hello
     * of theirs is different while the JA4 stays the same. It is picked by its ID and read afterwards. Collecting
     * the hellos of a group to take one takes more than a gigabyte for a million sessions.
     */
    private ResultIterable<Map<String, Object>> tlsHellos(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps,
                                                          boolean asClient) {
        if (!asClient) {
            return perTap(handle, asset, timeRange, taps,
                    "server_hello AS hello",
                    List.of(),
                    "COUNT(*)", "sessions", "established_at", "tls_sessions", "tap_uuid",
                    "destination_mac = :mac AND server_hello IS NOT NULL AND established_at >= :from "
                            + "AND established_at <= :to",
                    "hello");
        }

        return handle.createQuery("SELECT g.ja4, t.client_hello AS hello, g.sessions, g.last_seen FROM (" +
                        "SELECT ja4, MAX(n) AS sessions, MAX(last_seen) AS last_seen, MAX(latest) AS latest FROM (" +
                        "SELECT ja4, tap_uuid, COUNT(*) AS n, MAX(established_at) AS last_seen, MAX(id) AS latest " +
                        "FROM tls_sessions WHERE tap_uuid IN (<taps>) AND source_mac = :mac " +
                        "AND client_hello IS NOT NULL AND established_at >= :from AND established_at <= :to " +
                        "GROUP BY ja4, tap_uuid) AS per_tap GROUP BY ja4) AS g " +
                        "JOIN tls_sessions AS t ON t.id = g.latest ORDER BY g.sessions DESC, g.ja4 LIMIT :limit")
                .bindList("taps", taps)
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "ja4", "hello", "sessions", "last_seen"));
    }

    private ResultIterable<Map<String, Object>> sessions(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps,
                                                         boolean asClient) {
        if (asClient) {
            return perTap(handle, asset, timeRange, taps,
                    "l4_type, tcp_syn_window_size, tcp_syn_maximum_segment_size, tcp_syn_window_scale_multiplier, "
                            + "tcp_syn_options, ip_tos, ip_df, tcp_syn_cwr, tcp_syn_ece, ip_id_behavior, "
                            + "tcp_timestamp_rate, fingerprint, signature",
                    List.of("ip_ttl", "ip_hop_distance"),
                    "COUNT(*)", "sessions", "most_recent_segment_time", "l4_sessions", "tap_uuid",
                    "source_mac = :mac AND most_recent_segment_time >= :from AND start_time <= :to",
                    "l4_type", "tcp_syn_window_size", "tcp_syn_maximum_segment_size", "tcp_syn_window_scale_multiplier",
                    "tcp_syn_options", "ip_tos", "ip_df", "tcp_syn_cwr", "tcp_syn_ece", "ip_id_behavior",
                    "tcp_timestamp_rate", "fingerprint", "signature");
        }

        return perTap(handle, asset, timeRange, taps,
                "l4_type, tcp_synack_ip_tos, tcp_synack_ip_df, server_fingerprint, server_signature",
                List.of("tcp_synack_ip_ttl", "server_ip_hop_distance"),
                "COUNT(*)", "sessions", "most_recent_segment_time", "l4_sessions", "tap_uuid",
                "destination_mac = :mac AND most_recent_segment_time >= :from AND start_time <= :to",
                "l4_type", "tcp_synack_ip_tos", "tcp_synack_ip_df", "server_fingerprint", "server_signature");
    }

    private ResultIterable<Map<String, Object>> ssh(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps,
                                                    boolean asClient) {
        String side = asClient ? "client" : "server";

        String columns = "s." + side + "_version_version AS version, s." + side + "_version_software AS software, s."
                + side + "_version_comments AS comments, l.destination_port AS port, s." + side
                + "_algorithms AS offered_algorithms";
        List<String> names = new ArrayList<>(List.of("version", "software", "comments", "port", "offered_algorithms"));
        if (!asClient) {
            columns += ", s.host_key_type, s.host_key_bits, s.host_key_fingerprint, s.host_key_certificate, s.kex_dh_group";
            names.addAll(List.of("host_key_type", "host_key_bits", "host_key_fingerprint", "host_key_certificate",
                    "kex_dh_group"));
        }

        return perTap(handle, asset, timeRange, taps,
                columns,
                asClient ? List.of() : List.of("kex_group_bits"),
                "COUNT(*)", "sessions", "s.most_recent_segment_time",
                "ssh_sessions AS s JOIN l4_sessions AS l ON l.tap_uuid = s.tap_uuid AND l.l4_type = 'TCP' "
                        + "AND l.session_key = s.tcp_session_key",
                "s.tap_uuid",
                "s.most_recent_segment_time >= :from AND s.most_recent_segment_time <= :to AND l."
                        + (asClient ? "source_mac" : "destination_mac") + " = :mac",
                names.toArray(new String[0]));
    }

    private ResultIterable<Map<String, Object>> vnc(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps,
                                                    boolean asClient) {
        return perTap(handle, asset, timeRange, taps,
                "s." + (asClient ? "client" : "server") + "_version AS version, "
                        + "array_to_string(s.security_types_offered, ', ') AS security_types_offered, "
                        + "s.security_type, s.desktop_name, s.framebuffer_width, s.framebuffer_height, "
                        + "s.reverse_connection, l.destination_port AS port",
                List.of(),
                "COUNT(*)", "sessions", "s.most_recent_segment_time",
                "vnc_sessions AS s JOIN l4_sessions AS l ON l.tap_uuid = s.tap_uuid AND l.l4_type = 'TCP' "
                        + "AND l.session_key = s.tcp_session_key",
                "s.tap_uuid",
                "s.most_recent_segment_time >= :from AND s.most_recent_segment_time <= :to AND l."
                        + (asClient ? "source_mac" : "destination_mac") + " = :mac",
                "version", "security_types_offered", "security_type", "desktop_name", "framebuffer_width",
                "framebuffer_height", "reverse_connection", "port");
    }

    private ResultIterable<Map<String, Object>> rdp(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps,
                                                    boolean asClient) {
        return perTap(handle, asset, timeRange, taps,
                "s.cookie, array_to_string(s.requested_protocols, ', ') AS requested_protocols, "
                        + "array_to_string(s.client_flags, ', ') AS client_flags, s.security_protocol, "
                        + "s.negotiation_failure, s.client_name, s.client_build, s.keyboard_layout, "
                        + "s.desktop_width, s.desktop_height, s.udp_transport, l.destination_port AS port",
                List.of(),
                "COUNT(*)", "sessions", "s.most_recent_segment_time",
                "rdp_sessions AS s JOIN l4_sessions AS l ON l.tap_uuid = s.tap_uuid AND l.l4_type = 'TCP' "
                        + "AND l.session_key = s.tcp_session_key",
                "s.tap_uuid",
                "s.most_recent_segment_time >= :from AND s.most_recent_segment_time <= :to AND l."
                        + (asClient ? "source_mac" : "destination_mac") + " = :mac",
                "cookie", "requested_protocols", "client_flags", "security_protocol", "negotiation_failure",
                "client_name", "client_build", "keyboard_layout", "desktop_width", "desktop_height", "udp_transport",
                "port");
    }

    private ResultIterable<Map<String, Object>> remoteAccess(Handle handle, RemoteAccessProtocol protocol, AssetEntry asset,
                                                             TimeRange timeRange, List<UUID> taps, boolean asClient) {
        List<String> names = new ArrayList<>();
        StringBuilder columns = new StringBuilder();
        for (RemoteAccessField field : protocol.fields()) {
            columns.append(field.expression()).append(" AS ").append(field.name()).append(", ");
            names.add(field.name());
        }
        names.add("port");

        return perTap(handle, asset, timeRange, taps,
                columns + "l.destination_port AS port",
                List.of(),
                "COUNT(*)", "sessions", "s.most_recent_segment_time",
                RemoteAccess.TABLE + " AS s JOIN l4_sessions AS l ON l.tap_uuid = s.tap_uuid "
                        + "AND l.l4_type = s.l4_type AND l.session_key = s.session_key",
                "s.tap_uuid",
                "s.protocol = '" + protocol.id() + "' AND s.most_recent_segment_time >= :from "
                        + "AND s.most_recent_segment_time <= :to AND l."
                        + (asClient ? "source_mac" : "destination_mac") + " = :mac",
                names.toArray(new String[0]));
    }

    /*
     * What the asset speaks as a manager, and what it speaks and says about itself as an agent. A community that
     * somebody chose is not stored, so there is none to export. Counts are those of the tap that counted the most.
     */
    private ResultIterable<Map<String, Object>> snmp(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps,
                                                     boolean asManager) {
        String spoken = "version, community_type, community, user_name, security_level";
        List<String> names = new ArrayList<>(List.of("version", "community_type", "community", "user_name",
                "security_level"));

        String said = "";
        if (!asManager) {
            for (String detail : List.of("engine_id", "system_name", "system_description")) {
                said += ", MAX(" + detail + ") AS " + detail;
                names.add(detail);
            }
        }
        names.add("messages");
        names.add("last_seen");

        return handle.createQuery("SELECT " + spoken + said + ", MAX(n) AS messages, MAX(last_seen) AS last_seen " +
                        "FROM (SELECT " + spoken + said + ", SUM(messages) AS n, MAX(last_seen) AS last_seen " +
                        "FROM snmp_pairs WHERE tap_uuid IN (<taps>) AND " +
                        (asManager ? "manager_mac" : "agent_mac") + " = :mac AND bucket >= :from AND bucket <= :to " +
                        "GROUP BY " + spoken + ", tap_uuid) AS per_tap " +
                        "GROUP BY " + spoken + " ORDER BY MAX(n) DESC, " + spoken + " LIMIT :limit")
                .bindList("taps", taps)
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, names.toArray(new String[0])));
    }

    private ResultIterable<Map<String, Object>> vpnTunnels(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "vpn_type, l4_type, provider, server_name, host(destination_address) AS destination_address, "
                        + "destination_port, handshake_status, client_confirmed",
                List.of(),
                "COUNT(*)", "tunnels", "most_recent_segment_time", "vpn_tunnels", "tap_uuid",
                "source_mac = :mac AND most_recent_segment_time >= :from AND most_recent_segment_time <= :to",
                "vpn_type", "l4_type", "provider", "server_name", "destination_address", "destination_port",
                "handshake_status", "client_confirmed");
    }

    private ResultIterable<Map<String, Object>> transitionTunnels(Handle handle, AssetEntry asset, TimeRange timeRange,
                                                                  List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "tunnel_type, transport, host(destination_address) AS destination_address, destination_port",
                List.of(),
                "COUNT(*)", "tunnels", "most_recent_segment_time", "ipv6_transition_tunnels", "tap_uuid",
                "source_mac = :mac AND most_recent_segment_time >= :from AND most_recent_segment_time <= :to",
                "tunnel_type", "transport", "destination_address", "destination_port");
    }

    private ResultIterable<Map<String, Object>> arp(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "operation, (arp_sender_address = arp_target_address) AS announcement, "
                        + "(host(arp_sender_address) = '0.0.0.0') AS probe, "
                        + "(ethernet_destination_mac = 'FF:FF:FF:FF:FF:FF') AS broadcast",
                List.of(),
                "COUNT(*)", "packets", "timestamp", "arp_packets", "tap_uuid",
                "arp_sender_mac = :mac AND timestamp >= :from AND timestamp <= :to",
                "operation", "announcement", "probe", "broadcast");
    }

    private ResultIterable<Map<String, Object>> ndp(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        return perTap(handle, asset, timeRange, taps,
                "message_type, hop_limit, router, solicited, overrides",
                List.of(),
                "SUM(packet_count)", "packets", "last_seen", "ndp_messages", "tap_uuid",
                "source_mac = :mac AND last_seen >= :from AND last_seen <= :to",
                "message_type", "hop_limit", "router", "solicited", "overrides");
    }

    // The lifetimes in the prefixes count down from one advertisement to the next. The most recent set is taken.
    private ResultIterable<Map<String, Object>> routerAdvertisements(Handle handle, AssetEntry asset, TimeRange timeRange,
                                                                     List<UUID> taps) {
        String names = "source_address, current_hop_limit, managed, other_configuration, preference, "
                + "router_lifetime, reachable_time, retransmit_timer, mtu, routes, dns_servers, dns_servers_lifetime, "
                + "dns_search_list";

        return handle.createQuery("SELECT g.*, r.prefixes FROM (SELECT " + names + ", MIN(hop_limit_min) AS hop_limit_min, " +
                        "MAX(hop_limit_max) AS hop_limit_max, MAX(n) AS packets, MAX(last_seen) AS last_seen, " +
                        "MAX(latest) AS latest FROM (SELECT host(source_address) AS source_address, current_hop_limit, " +
                        "managed, other_configuration, preference, router_lifetime, reachable_time, retransmit_timer, " +
                        "mtu, routes, dns_servers, dns_servers_lifetime, dns_search_list, tap_uuid, " +
                        "MIN(hop_limit) AS hop_limit_min, MAX(hop_limit) AS hop_limit_max, SUM(packet_count) AS n, " +
                        "MAX(last_seen) AS last_seen, MAX(id) AS latest FROM ndp_router_advertisements " +
                        "WHERE tap_uuid IN (<taps>) AND source_mac = :mac AND last_seen >= :from AND last_seen <= :to " +
                        "GROUP BY 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, tap_uuid) AS per_tap " +
                        "GROUP BY " + names + ") AS g JOIN ndp_router_advertisements AS r ON r.id = g.latest " +
                        "ORDER BY g.packets DESC, g.latest LIMIT :limit")
                .bindList("taps", taps)
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "source_address", "hop_limit_min", "hop_limit_max", "current_hop_limit",
                        "managed", "other_configuration", "preference", "router_lifetime", "reachable_time",
                        "retransmit_timer", "mtu", "prefixes", "routes", "dns_servers", "dns_servers_lifetime",
                        "dns_search_list", "packets", "last_seen"));
    }

    private ResultIterable<Map<String, Object>> icmp(Handle handle, AssetEntry asset, TimeRange timeRange, List<UUID> taps) {
        String names = "ip_version, icmp_type, icmp_code, ip_tos, ip_df";

        return handle.createQuery("SELECT " + names + ", MIN(ip_ttl_min) AS ip_ttl_min, MAX(ip_ttl_max) AS ip_ttl_max, " +
                        "MIN(bytes_min) AS bytes_min, MAX(bytes_max) AS bytes_max, MAX(n) AS packets, " +
                        "MAX(last_seen) AS last_seen FROM (SELECT " + names + ", tap_uuid, MIN(ip_ttl) AS ip_ttl_min, " +
                        "MAX(ip_ttl) AS ip_ttl_max, MIN(bytes_min) AS bytes_min, MAX(bytes_max) AS bytes_max, " +
                        "SUM(packet_count) AS n, MAX(last_seen) AS last_seen FROM icmp_packets " +
                        "WHERE tap_uuid IN (<taps>) AND source_mac = :mac AND last_seen >= :from AND last_seen <= :to " +
                        "GROUP BY " + names + ", tap_uuid) AS per_tap " +
                        "GROUP BY " + names + " ORDER BY MAX(n) DESC, " + names + " LIMIT :limit")
                .bindList("taps", taps)
                .bind("mac", asset.mac())
                .bind("from", timeRange.from())
                .bind("to", timeRange.to())
                .bind("limit", MAX_ROWS + 1)
                .setFetchSize(FETCH_SIZE)
                .map((rs, ctx) -> row(rs, "ip_version", "icmp_type", "icmp_code", "ip_tos", "ip_df", "ip_ttl_min",
                        "ip_ttl_max", "bytes_min", "bytes_max", "packets", "last_seen"));
    }

    private static Object value(Object value) throws SQLException {
        if (value instanceof java.util.Date date) {
            return time(new DateTime(date));
        }

        if (value instanceof PGobject object) {
            if (object.getValue() != null && ("jsonb".equals(object.getType()) || "json".equals(object.getType()))) {
                try {
                    return JSON.readTree(object.getValue());
                } catch (Exception e) {
                    return object.getValue();
                }
            }

            return object.getValue();
        }

        if (value instanceof java.sql.Array array) {
            List<Object> values = new ArrayList<>();
            for (Object element : (Object[]) array.getArray()) {
                values.add(value(element));
            }

            return values;
        }

        return value;
    }

    private static Map<String, Object> row(ResultSet rs, String... columns) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        for (String column : columns) {
            row.put(column, value(rs.getObject(column)));
        }

        return row;
    }

    public static Key key() throws Exception {
        byte[] file;
        try (InputStream in = AssetExport.class.getResourceAsStream(KEY_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("The key for asset exports is missing.");
            }

            file = in.readAllBytes();
        }

        PGPPublicKeyRing ring = new PGPPublicKeyRingCollection(PGPUtil.getDecoderStream(new ByteArrayInputStream(file)),
                new JcaKeyFingerprintCalculator()).getKeyRings().next();
        PGPPublicKey primary = ring.getPublicKey();

        String hex = Hex.toHexString(primary.getFingerprint()).toUpperCase(Locale.ROOT);
        List<String> groups = new ArrayList<>();
        for (int i = 0; i < hex.length(); i += 4) {
            groups.add(hex.substring(i, Math.min(hex.length(), i + 4)));
        }

        Iterator<String> users = primary.getUserIDs();

        return new Key(Crypto.readPublicKey(file), String.join(" ", groups), users.hasNext() ? users.next() : "");
    }

    private static String time(DateTime time) {
        return time.withZone(DateTimeZone.UTC).toString();
    }

}
