package app.nzyme.core.assets.profile;

import app.nzyme.core.taps.intake.StorageErrors;
import app.nzyme.core.assets.AssetManager;
import app.nzyme.core.assets.recognition.DeviceRecognition;
import app.nzyme.core.ethernet.InternalAddresses;
import app.nzyme.core.ethernet.l4.tcp.TcpSignature;

import app.nzyme.core.integrations.geoip.GeoIpLookupResult;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.Tools;
import com.google.common.base.Strings;
import com.google.common.net.InetAddresses;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.joda.time.LocalDate;

import javax.annotation.Nullable;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.*;

public class AssetProfileBatch {

    private static final Logger LOG = LogManager.getLogger(AssetProfileBatch.class);

    public static final String NULL_MAC = "00:00:00:00:00:00";

    private static final Set<String> CAPPED_DIMENSIONS = Set.of(
            AssetAttributeDimension.INBOUND_PORT.name(), AssetAttributeDimension.INBOUND_PORT_PROTOCOL.name(),
            AssetAttributeDimension.TCP_STACK.name(), AssetAttributeDimension.TCP_FINGERPRINT.name(),
            AssetAttributeDimension.TCP_SIGNATURE.name(), AssetAttributeDimension.TCP_FINGERPRINT_FORWARDED.name(),
            AssetAttributeDimension.TCP_SERVER_FINGERPRINT.name(), AssetAttributeDimension.TCP_SERVER_SIGNATURE.name(),
            AssetAttributeDimension.DHCP_PARAMETER_REQUEST_LIST.name(), AssetAttributeDimension.DHCP_CLIENT_IDENTIFIER.name(),
            AssetAttributeDimension.DHCP_VENDOR_CLASS.name(),
            AssetAttributeDimension.DHCP6_CLIENT_DUID.name(), AssetAttributeDimension.JA4.name(),
            AssetAttributeDimension.WATCHED_DOMAIN.name(), AssetAttributeDimension.SSH_CLIENT_SOFTWARE.name(),
            AssetAttributeDimension.SSH_SERVER_SOFTWARE.name(), AssetAttributeDimension.RTSP_SERVER.name(),
            AssetAttributeDimension.TLS_CERTIFICATE_SUBJECT.name(), AssetAttributeDimension.MDNS_SERVICE.name()
    );
    private static final int MAX_VALUES_PER_DIMENSION = 1000;
    private static final int MAX_PORTS_PER_EDGE = 64;
    // Per report. A server that does not fit gets its role with a later report, without the count of this one.
    private static final int MAX_SERVER_ROLES = 2000;
    private static final int MAX_CLAIMED_ATTRIBUTES = 5000;
    private static final int MAX_CLAIMED_VALUE_LENGTH = 256;
    // An address that nobody announced for longer is no longer taken as the address of the asset.
    private static final int CLAIM_MAX_AGE_DAYS = 7;
    public static final String BROADCAST_MAC = "FF:FF:FF:FF:FF:FF";

    public enum ActivityKind { ARP, DHCP, DNS, TCP, UDP, NDP }

    // An activity row is one counter per kind, then bytes received, bytes sent and the bucket.
    private static final int KINDS = ActivityKind.values().length;

    public record TcpIdentity(@Nullable TcpSignature client,
                              int sourcePort,
                              @Nullable String timestampRateBucket,
                              @Nullable String ipIdBehavior,
                              @Nullable TcpSignature server) { }
    public enum Direction { OUTBOUND, INBOUND }
    public enum L4Type { TCP, UDP }
    public enum PeerType { INTERNAL, EXTERNAL }

    private final UUID organizationId;
    private final UUID tenantId;
    private final UUID tapUuid;

    private static final String SAVEPOINT = "asset_profile";

    // Sorted maps so every flush upserts rows in the same conflict key order. Concurrent report handlers for
    // the same tap would otherwise lock overlapping rows in HashMap order and deadlock each other.
    private final Map<String, long[]> activity = new TreeMap<>();
    private final Map<String, Object[]> attributes = new TreeMap<>();
    private final Map<String, Object[]> communication = new TreeMap<>();

    private record ServerRole(String mac, InetAddress address, AssetRole role) { }

    // Decided at flush, when it is known which of the assets claimed which address. A server role holds its
    // count, first and last time.
    private final Map<ServerRole, Object[]> serverRoles = new LinkedHashMap<>();
    private long serverRolesDropped = 0;

    private record ClaimedAttribute(@Nullable String mac, InetAddress address, AssetAttributeDimension dimension,
                                    String value) { }

    private final Map<ClaimedAttribute, Object[]> claimedAttributes = new LinkedHashMap<>();

    private final InternalAddresses.Rules internalAddresses;

    public AssetProfileBatch(Tap tap, InternalAddresses.Rules internalAddresses) {
        this(tap.organizationId(), tap.tenantId(), tap.uuid(), internalAddresses);
    }

    public AssetProfileBatch(UUID organizationId, UUID tenantId, UUID tapUuid,
                             InternalAddresses.Rules internalAddresses) {
        this.organizationId = organizationId;
        this.tenantId = tenantId;
        this.tapUuid = tapUuid;
        this.internalAddresses = internalAddresses;
    }

    public static boolean isUsableMac(@Nullable String mac) {
        return !Strings.isNullOrEmpty(mac)
                && !NULL_MAC.equals(mac)
                && !BROADCAST_MAC.equalsIgnoreCase(mac)
                && !mac.startsWith("01:00:5E")  // IPv4 multicast.
                && !mac.startsWith("01:00:5e")
                && !mac.startsWith("33:33");    // IPv6 multicast.
    }

    public void activity(@Nullable String mac, @Nullable DateTime timestamp, ActivityKind kind, long count,
                         long bytesRx, long bytesTx) {
        if (!isUsableMac(mac) || timestamp == null) {
            return;
        }

        DateTime bucket = timestamp.withZone(DateTimeZone.UTC).hourOfDay().roundFloorCopy();
        String key = mac + "|" + bucket.getMillis();

        long[] counters = activity.computeIfAbsent(key, k -> {
            long[] row = new long[KINDS + 3];
            row[KINDS + 2] = bucket.getMillis();
            return row;
        });
        counters[kind.ordinal()] += count;
        counters[KINDS] += bytesRx;
        counters[KINDS + 1] += bytesTx;
    }

    public void attribute(@Nullable String mac, AssetAttributeDimension dimension, @Nullable String value,
                          @Nullable DateTime timestamp) {
        attribute(mac, dimension, value, timestamp, 1);
    }

    public void attribute(@Nullable String mac, AssetAttributeDimension dimension, @Nullable String value,
                          @Nullable DateTime timestamp, long count) {
        attribute(mac, dimension, value, timestamp, count, 0);
    }

    public void attribute(@Nullable String mac, AssetAttributeDimension dimension, @Nullable String value,
                          @Nullable DateTime timestamp, long count, long bytes) {
        if (!isUsableMac(mac) || Strings.isNullOrEmpty(value) || timestamp == null) {
            return;
        }

        String key = mac + "|" + dimension.name() + "|" + value;
        Object[] existing = attributes.get(key);
        if (existing == null) {
            // mac, dimension, value, count, first_seen, last_seen, bytes
            attributes.put(key, new Object[]{mac, dimension.name(), value, count, timestamp, timestamp, bytes});
        } else {
            existing[3] = (long) existing[3] + count;
            existing[6] = (long) existing[6] + bytes;
            if (timestamp.isBefore((DateTime) existing[4])) {
                existing[4] = timestamp;
            }
            if (timestamp.isAfter((DateTime) existing[5])) {
                existing[5] = timestamp;
            }
        }
    }

    public void tap(@Nullable String mac, @Nullable DateTime timestamp, long count) {
        attribute(mac, AssetAttributeDimension.TAP, tapUuid.toString(), timestamp, count);
    }

    /*
     * A role an asset has because it serves on an address. A router is the destination MAC of everything it
     * forwards, also to servers in other internal networks, so the role is only written if the asset claimed the
     * address by ARP or neighbor discovery.
     */
    public void serverRole(@Nullable String mac, @Nullable InetAddress address, AssetRole role,
                           @Nullable DateTime timestamp, long count) {
        if (!isUsableMac(mac) || !Tools.isValidMacAddress(mac) || address == null || timestamp == null
                || !internalAddresses.isSiteLocal(address) || address.isMulticastAddress()
                || address.isLoopbackAddress() || address.isAnyLocalAddress()
                || (address instanceof Inet6Address v6 && (v6.getScopeId() != 0 || v6.getScopedInterface() != null))) {
            return;
        }

        ServerRole key = new ServerRole(mac, address, role);
        Object[] seen = serverRoles.get(key);
        if (seen == null) {
            if (serverRoles.size() < MAX_SERVER_ROLES) {
                serverRoles.put(key, new Object[]{count, timestamp, timestamp});
            } else {
                serverRolesDropped++;
            }
            return;
        }

        seen[0] = (long) seen[0] + count;
        if (timestamp.isBefore((DateTime) seen[1])) {
            seen[1] = timestamp;
        }
        if (timestamp.isAfter((DateTime) seen[2])) {
            seen[2] = timestamp;
        }
    }

    // A router sends the traffic of everything behind it under its own MAC address, so this is only written for
    // the asset that claimed the address by ARP or neighbor discovery. A null MAC stands for that asset.
    public void claimedAttribute(@Nullable String mac, @Nullable String address, AssetAttributeDimension dimension,
                                 @Nullable String value, @Nullable DateTime timestamp) {
        if (address == null || Strings.isNullOrEmpty(value) || timestamp == null
                || (mac != null && (!isUsableMac(mac) || !Tools.isValidMacAddress(mac)))) {
            return;
        }

        InetAddress parsed;
        try {
            parsed = InetAddresses.forString(address);
        } catch (IllegalArgumentException e) {
            return;
        }

        if (!claimable(parsed)) {
            return;
        }

        String cleaned = value.replace("\0", "");
        if (cleaned.length() > MAX_CLAIMED_VALUE_LENGTH) {
            cleaned = cleaned.substring(0, MAX_CLAIMED_VALUE_LENGTH);
        }
        if (cleaned.isEmpty()) {
            return;
        }

        ClaimedAttribute key = new ClaimedAttribute(mac, parsed, dimension, cleaned);
        Object[] seen = claimedAttributes.get(key);
        if (seen == null) {
            if (claimedAttributes.size() < MAX_CLAIMED_ATTRIBUTES) {
                claimedAttributes.put(key, new Object[]{1L, timestamp, timestamp});
            }
            return;
        }

        seen[0] = (long) seen[0] + 1;
        if (timestamp.isBefore((DateTime) seen[1])) {
            seen[1] = timestamp;
        }
        if (timestamp.isAfter((DateTime) seen[2])) {
            seen[2] = timestamp;
        }
    }

    private boolean claimable(InetAddress address) {
        return internalAddresses.isSiteLocal(address) && !address.isMulticastAddress() && !address.isLoopbackAddress()
                && !address.isAnyLocalAddress();
    }

    public record Sender(String mac, InetAddress address) { }

    public Set<Sender> claimedSenders(Handle handle, Collection<Sender> senders) {
        Set<String> pairs = new LinkedHashSet<>();
        for (Sender sender : senders) {
            if (isUsableMac(sender.mac()) && Tools.isValidMacAddress(sender.mac()) && claimable(sender.address())) {
                pairs.add(claimKey(sender.mac(), sender.address()));
            }
        }

        Set<String> claims = claims(handle, pairs);
        Set<Sender> claimed = new HashSet<>();
        for (Sender sender : senders) {
            if (claims.contains(claimKey(sender.mac(), sender.address()))) {
                claimed.add(sender);
            }
        }

        return claimed;
    }

    public void serverRole(@Nullable String mac, @Nullable String address, AssetRole role,
                           @Nullable DateTime timestamp, long count) {
        if (address == null) {
            return;
        }

        InetAddress parsed;
        try {
            parsed = InetAddresses.forString(address);
        } catch (IllegalArgumentException e) {
            return;
        }

        serverRole(mac, parsed, role, timestamp, count);
    }

    public void communication(@Nullable String mac,
                              Direction direction,
                              L4Type l4Type,
                              PeerType peerType,
                              String peerKey,
                              @Nullable String peerMac,
                              @Nullable String peerAddress,
                              @Nullable Integer peerAsnNumber,
                              @Nullable String peerAsnName,
                              @Nullable String peerCountryCode,
                              @Nullable String peerCity,
                              @Nullable Double peerLatitude,
                              @Nullable Double peerLongitude,
                              int port,
                              String protocol,
                              @Nullable DateTime timestamp,
                              long sessions,
                              long bytesRx,
                              long bytesTx) {
        if (!isUsableMac(mac) || Strings.isNullOrEmpty(peerKey) || timestamp == null) {
            return;
        }

        LocalDate bucket = timestamp.withZone(DateTimeZone.UTC).toLocalDate();
        String key = mac + "|" + direction + "|" + l4Type + "|" + peerType + "|" + peerKey + "|" + port + "|"
                + protocol + "|" + bucket;

        Object[] existing = communication.get(key);
        if (existing == null) {
            communication.put(key, new Object[]{
                    mac, direction.name(), l4Type.name(), peerType.name(), peerKey, peerMac, peerAddress,
                    peerAsnNumber, peerAsnName, peerCountryCode, bucket, sessions, bytesRx, bytesTx,
                    timestamp, timestamp, port, protocol, peerCity, peerLatitude, peerLongitude
            });
        } else {
            existing[11] = (long) existing[11] + sessions;
            existing[12] = (long) existing[12] + bytesRx;
            existing[13] = (long) existing[13] + bytesTx;
            if (timestamp.isBefore((DateTime) existing[14])) {
                existing[14] = timestamp;
            }
            if (timestamp.isAfter((DateTime) existing[15])) {
                existing[15] = timestamp;
            }
            if (existing[5] == null && peerMac != null) {
                existing[5] = peerMac;
            }
            // The first location seen for the network sticks, like in the database upsert.
            if (existing[19] == null && peerLatitude != null && peerLongitude != null) {
                existing[18] = peerCity;
                existing[19] = peerLatitude;
                existing[20] = peerLongitude;
            }
        }
    }

    // Called for every session in a report, including ones reported before: counts only grow for new sessions,
    // bytes by the incremental counters.
    public void l4Session(L4Type l4Type,
                          @Nullable String sourceMac,
                          @Nullable String destinationMac,
                          @Nullable InetAddress sourceAddress,
                          @Nullable InetAddress destinationAddress,
                          int destinationPort,
                          @Nullable List<String> tags,
                          boolean isNew,
                          long bytesRxIncremental,
                          long bytesTxIncremental,
                          @Nullable DateTime startTime,
                          @Nullable DateTime mostRecentSegmentTime,
                          Optional<GeoIpLookupResult> sourceGeo,
                          Optional<GeoIpLookupResult> destinationGeo,
                          @Nullable TcpIdentity tcpIdentity) {
        if (sourceAddress == null || destinationAddress == null) {
            return;
        }

        DateTime timestamp = mostRecentSegmentTime != null ? mostRecentSegmentTime : startTime;
        if (timestamp == null) {
            return;
        }

        ActivityKind activityKind = l4Type == L4Type.TCP ? ActivityKind.TCP : ActivityKind.UDP;
        long sessionCount = isNew ? 1 : 0;
        long sessionBytes = bytesRxIncremental + bytesTxIncremental;
        // The tags are joined into one value, so a session is never counted twice.
        String protocol = protocolOf(tags);

        boolean sourceUsable = isUsableMac(sourceMac);
        boolean destinationUsable = isUsableMac(destinationMac)
                && !destinationAddress.isMulticastAddress()
                && !destinationAddress.isLoopbackAddress()
                && !isBroadcast(destinationMac, destinationAddress);
        boolean destinationInternal = internalAddresses.isSiteLocal(destinationAddress);
        boolean sourceInternal = internalAddresses.isSiteLocal(sourceAddress);

        if (sourceUsable) {
            activity(sourceMac, timestamp, activityKind, sessionCount, bytesRxIncremental, bytesTxIncremental);
            tap(sourceMac, timestamp, sessionCount);

            if (l4Type == L4Type.TCP && tcpIdentity != null && tcpIdentity.client() != null) {
                TcpSignature client = tcpIdentity.client();
                if (client.isNative()) {
                    attribute(sourceMac, AssetAttributeDimension.TCP_STACK, client.stack(), timestamp, sessionCount);
                    attribute(sourceMac, AssetAttributeDimension.TCP_FINGERPRINT, client.fingerprint(), timestamp, sessionCount);
                    attribute(sourceMac, AssetAttributeDimension.TCP_SIGNATURE, client.signature(), timestamp, sessionCount);
                    attribute(sourceMac, AssetAttributeDimension.SOURCE_PORT_RANGE,
                            TcpSignature.sourcePortRange(tcpIdentity.sourcePort()), timestamp, sessionCount);
                    attribute(sourceMac, AssetAttributeDimension.TCP_TIMESTAMP_RATE, tcpIdentity.timestampRateBucket(),
                            timestamp, sessionCount);
                    attribute(sourceMac, AssetAttributeDimension.IP_ID_BEHAVIOR, tcpIdentity.ipIdBehavior(),
                            timestamp, sessionCount);
                } else {
                    // The MAC forwards for this stack.
                    attribute(sourceMac, AssetAttributeDimension.TCP_FINGERPRINT_FORWARDED, client.fingerprint(),
                            timestamp, sessionCount);
                }
            }

            // Multicast and broadcast sessions are not client protocol use: mDNS is tagged DNS by the tap but never
            // reaches the DNS log, and name resolution protocols have their own dimension.
            if (destinationAddress.isMulticastAddress() || isBroadcast(destinationMac, destinationAddress)
                    || destinationAddress.isLoopbackAddress()) {
                return;
            }

            if (tags != null) {
                for (String tag : tags) {
                    if ("Unencrypted".equals(tag)) {
                        continue;
                    }
                    attribute(sourceMac, AssetAttributeDimension.PROTOCOL_CLIENT, tag, timestamp, sessionCount, sessionBytes);
                }
            }

            if (destinationInternal) {
                communication(sourceMac, Direction.OUTBOUND, l4Type, PeerType.INTERNAL,
                        InetAddresses.toAddrString(destinationAddress), isUsableMac(destinationMac) ? destinationMac : null,
                        InetAddresses.toAddrString(destinationAddress), null, null, null, null, null, null, destinationPort,
                        protocol, timestamp, sessionCount, bytesRxIncremental, bytesTxIncremental);
            } else {
                Integer asnNumber = destinationGeo.map(g -> g.asn() == null ? null : g.asn().number()).orElse(null);
                String asnName = destinationGeo.map(g -> g.asn() == null ? null : g.asn().name()).orElse(null);
                String countryCode = destinationGeo.map(g -> g.geo() == null ? null : g.geo().countryCode()).orElse(null);
                String city = destinationGeo.map(g -> g.geo() == null ? null : g.geo().city()).orElse(null);
                Double latitude = destinationGeo.map(g -> g.geo() == null ? null : doubleOf(g.geo().latitude())).orElse(null);
                Double longitude = destinationGeo.map(g -> g.geo() == null ? null : doubleOf(g.geo().longitude())).orElse(null);

                communication(sourceMac, Direction.OUTBOUND, l4Type, PeerType.EXTERNAL,
                        externalPeerKey(asnNumber, countryCode), null, null, asnNumber, asnName, countryCode,
                        city, latitude, longitude, destinationPort, protocol, timestamp, sessionCount,
                        bytesRxIncremental, bytesTxIncremental);

                if (asnNumber != null) {
                    attribute(sourceMac, AssetAttributeDimension.EXTERNAL_ASN, externalAsnValue(asnNumber, asnName),
                            timestamp, sessionCount);
                }
                if (!Strings.isNullOrEmpty(countryCode)) {
                    attribute(sourceMac, AssetAttributeDimension.EXTERNAL_COUNTRY, countryCode, timestamp, sessionCount);
                }

                /*
                 * Traffic of an internal address to the outside leaves through the destination MAC: the gateway.
                 * Only of an internal address: an asset with an address that is not known as internal, like a
                 * global IPv6 address of a prefix that was not learned, is the destination MAC of everything the
                 * outside and its neighbors of the same prefix send to it.
                 */
                if (sourceInternal && isUsableMac(destinationMac)) {
                    attribute(sourceMac, AssetAttributeDimension.GATEWAY_MAC, destinationMac, timestamp, sessionCount);
                    attribute(destinationMac, AssetAttributeDimension.ROLE, AssetRole.GATEWAY.name(), timestamp, sessionCount);
                    tap(destinationMac, timestamp, sessionCount);
                }
            }
        }

        if (destinationUsable && destinationInternal) {
            // The destination asset received this session: its RX is the session TX.
            activity(destinationMac, timestamp, activityKind, sessionCount, bytesTxIncremental, bytesRxIncremental);
            tap(destinationMac, timestamp, sessionCount);
            attribute(destinationMac, AssetAttributeDimension.INBOUND_PORT, l4Type.name() + "/" + destinationPort,
                    timestamp, sessionCount, sessionBytes);

            if (l4Type == L4Type.TCP && tcpIdentity != null && tcpIdentity.server() != null
                    && tcpIdentity.server().isNative()) {
                attribute(destinationMac, AssetAttributeDimension.TCP_SERVER_FINGERPRINT,
                        tcpIdentity.server().fingerprint(), timestamp, sessionCount);
                attribute(destinationMac, AssetAttributeDimension.TCP_SERVER_SIGNATURE,
                        tcpIdentity.server().signature(), timestamp, sessionCount);
            }

            if (tags != null) {
                for (String tag : tags) {
                    if ("Unencrypted".equals(tag)) {
                        continue;
                    }
                    attribute(destinationMac, AssetAttributeDimension.PROTOCOL_SERVER, tag, timestamp, sessionCount, sessionBytes);
                    attribute(destinationMac, AssetAttributeDimension.INBOUND_PORT_PROTOCOL,
                            l4Type.name() + "/" + destinationPort + " " + tag, timestamp, sessionCount, sessionBytes);
                    if (l4Type == L4Type.TCP) {
                        AssetRole role = AssetRole.fromTcpServerSideTag(tag);
                        if (role != null) {
                            serverRole(destinationMac, destinationAddress, role, timestamp, sessionCount);
                        }
                    }
                }
            }

            if (sourceInternal) {
                communication(destinationMac, Direction.INBOUND, l4Type, PeerType.INTERNAL,
                        InetAddresses.toAddrString(sourceAddress), sourceUsable ? sourceMac : null,
                        InetAddresses.toAddrString(sourceAddress), null, null, null, null, null, null, destinationPort,
                        protocol, timestamp, sessionCount, bytesTxIncremental, bytesRxIncremental);
            } else if (!sourceAddress.isLoopbackAddress() && !sourceAddress.isMulticastAddress()) {
                Integer asnNumber = sourceGeo.map(g -> g.asn() == null ? null : g.asn().number()).orElse(null);
                String asnName = sourceGeo.map(g -> g.asn() == null ? null : g.asn().name()).orElse(null);
                String countryCode = sourceGeo.map(g -> g.geo() == null ? null : g.geo().countryCode()).orElse(null);
                String city = sourceGeo.map(g -> g.geo() == null ? null : g.geo().city()).orElse(null);
                Double latitude = sourceGeo.map(g -> g.geo() == null ? null : doubleOf(g.geo().latitude())).orElse(null);
                Double longitude = sourceGeo.map(g -> g.geo() == null ? null : doubleOf(g.geo().longitude())).orElse(null);

                communication(destinationMac, Direction.INBOUND, l4Type, PeerType.EXTERNAL,
                        externalPeerKey(asnNumber, countryCode), null, null, asnNumber, asnName, countryCode,
                        city, latitude, longitude, destinationPort, protocol, timestamp, sessionCount,
                        bytesTxIncremental, bytesRxIncremental);
            }
        }
    }

    @Nullable
    private static Double doubleOf(@Nullable Float f) {
        return f == null ? null : f.doubleValue();
    }

    public static String protocolOf(@Nullable List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return "";
        }

        TreeSet<String> sorted = new TreeSet<>();
        for (String tag : tags) {
            if (!Strings.isNullOrEmpty(tag) && !"Unencrypted".equals(tag)) {
                sorted.add(tag);
            }
        }

        return String.join("/", sorted);
    }

    public static String externalPeerKey(@Nullable Integer asnNumber, @Nullable String countryCode) {
        if (asnNumber != null) {
            return "asn:" + asnNumber;
        }
        if (!Strings.isNullOrEmpty(countryCode)) {
            return "cc:" + countryCode;
        }
        return "unknown";
    }

    public static String externalAsnValue(int asnNumber, @Nullable String asnName) {
        return Strings.isNullOrEmpty(asnName) ? "AS" + asnNumber : "AS" + asnNumber + " " + asnName;
    }

    // The broadcast address of a subnet looks like a host address without the netmask, so the MAC decides.
    static boolean isBroadcast(@Nullable String mac, InetAddress address) {
        if (BROADCAST_MAC.equalsIgnoreCase(mac)) {
            return true;
        }

        byte[] bytes = address.getAddress();
        if (bytes.length != 4) {
            return false;
        }
        return bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFF && bytes[2] == (byte) 0xFF && bytes[3] == (byte) 0xFF;
    }

    public boolean isEmpty() {
        return activity.isEmpty() && attributes.isEmpty() && communication.isEmpty() && serverRoles.isEmpty()
                && claimedAttributes.isEmpty();
    }

    public void flush(Handle handle) {
        if (isEmpty()) {
            return;
        }

        // Within a transaction, a statement that fails makes every statement after it fail, so nothing can be
        // skipped by catching its error alone.
        if (handle.isInTransaction()) {
            StorageErrors.isolated(handle, SAVEPOINT, () -> {
                decideRoles(handle);
                flushActivity(handle);
                flushAttributes(handle);
                flushCommunication(handle);
            }, e -> LOG.error("Could not write asset profile of a report of tap [{}]. Skipping it.", tapUuid, e));

            serverRoles.clear();
            claimedAttributes.clear();
            activity.clear();
            attributes.clear();
            communication.clear();

            return;
        }

        try {
            decideRoles(handle);
        } catch (Exception e) {
            LOG.error("Could not decide asset roles.", e);
        }
        serverRoles.clear();
        claimedAttributes.clear();

        try {
            flushActivity(handle);
        } catch (Exception e) {
            LOG.error("Could not write asset activity.", e);
        }

        try {
            flushAttributes(handle);
        } catch (Exception e) {
            LOG.error("Could not write asset attributes.", e);
        }

        try {
            flushCommunication(handle);
        } catch (Exception e) {
            LOG.error("Could not write asset communication.", e);
        }

        activity.clear();
        attributes.clear();
        communication.clear();
    }

    private void decideRoles(Handle handle) {
        if (serverRoles.isEmpty() && claimedAttributes.isEmpty()) {
            return;
        }

        if (serverRolesDropped > 0) {
            LOG.warn("Tap [{}] reported more than <{}> servers at once. Not counted for the roles of <{}> more.",
                    tapUuid, MAX_SERVER_ROLES, serverRolesDropped);
            serverRolesDropped = 0;
        }

        Set<String> pairs = new LinkedHashSet<>();
        Set<String> unattributed = new LinkedHashSet<>();
        for (ServerRole r : serverRoles.keySet()) {
            pairs.add(claimKey(r.mac(), r.address()));
        }
        for (ClaimedAttribute a : claimedAttributes.keySet()) {
            if (a.mac() == null) {
                unattributed.add(InetAddresses.toAddrString(a.address()));
            } else {
                pairs.add(claimKey(a.mac(), a.address()));
            }
        }

        Set<String> claims = claims(handle, pairs);
        Map<String, String> claimants = claimants(handle, unattributed);

        for (Map.Entry<ServerRole, Object[]> entry : serverRoles.entrySet()) {
            ServerRole r = entry.getKey();
            if (claims.contains(claimKey(r.mac(), r.address()))) {
                Object[] seen = entry.getValue();
                attribute(r.mac(), AssetAttributeDimension.ROLE, r.role().name(), (DateTime) seen[1], (long) seen[0]);
                attribute(r.mac(), AssetAttributeDimension.ROLE, r.role().name(), (DateTime) seen[2], 0);
            }
        }

        for (Map.Entry<ClaimedAttribute, Object[]> entry : claimedAttributes.entrySet()) {
            ClaimedAttribute a = entry.getKey();
            String mac = a.mac() == null
                    ? claimants.get(InetAddresses.toAddrString(a.address()))
                    : (claims.contains(claimKey(a.mac(), a.address())) ? a.mac() : null);
            if (mac != null) {
                Object[] seen = entry.getValue();
                attribute(mac, a.dimension(), a.value(), (DateTime) seen[1], (long) seen[0]);
                attribute(mac, a.dimension(), a.value(), (DateTime) seen[2], 0);
            }
        }
    }

    private Set<String> claims(Handle handle, Set<String> pairs) {
        if (pairs.isEmpty()) {
            return Set.of();
        }

        List<String> macs = new ArrayList<>();
        List<String> addresses = new ArrayList<>();
        for (String pair : pairs) {
            int separator = pair.indexOf('|');
            macs.add(pair.substring(0, separator));
            addresses.add(pair.substring(separator + 1));
        }

        // The pairs of MAC and address in question, one per position of the two lists.
        return new HashSet<>(handle.createQuery("SELECT a.mac, host(i.address) AS address " +
                        "FROM unnest(string_to_array(:macs, ','), string_to_array(:addresses, ',')::inet[]) " +
                        "AS p(mac, address) " +
                        "JOIN assets AS a ON a.mac = p.mac AND a.organization_id = :organization_id " +
                        "AND a.tenant_id = :tenant_id " +
                        "JOIN assets_ip_addresses AS i ON i.asset_id = a.id AND i.address = p.address " +
                        "WHERE i.source IN " + AssetManager.IP_ADDRESS_CLAIM_SOURCES_SQL + " " +
                        "AND i.last_seen > :claimed_since")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("macs", String.join(",", macs))
                .bind("addresses", String.join(",", addresses))
                .bind("claimed_since", DateTime.now().minusDays(CLAIM_MAX_AGE_DAYS))
                .map((rs, ctx) -> claimKey(rs.getString("mac"), InetAddresses.forString(rs.getString("address"))))
                .list());
    }

    private Map<String, String> claimants(Handle handle, Set<String> addresses) {
        if (addresses.isEmpty()) {
            return Map.of();
        }

        Map<String, String> result = new HashMap<>();
        handle.createQuery("SELECT host(i.address) AS address, MIN(a.mac) AS mac " +
                        "FROM unnest(string_to_array(:addresses, ',')::inet[]) AS p(address) " +
                        "JOIN assets_ip_addresses AS i ON i.address = p.address " +
                        "JOIN assets AS a ON a.id = i.asset_id AND a.organization_id = :organization_id " +
                        "AND a.tenant_id = :tenant_id " +
                        "WHERE i.source IN " + AssetManager.IP_ADDRESS_CLAIM_SOURCES_SQL + " " +
                        "AND i.last_seen > :claimed_since " +
                        "GROUP BY i.address HAVING COUNT(DISTINCT a.mac) = 1")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("addresses", String.join(",", addresses))
                .bind("claimed_since", DateTime.now().minusDays(CLAIM_MAX_AGE_DAYS))
                .map((rs, ctx) -> Map.entry(
                        InetAddresses.toAddrString(InetAddresses.forString(rs.getString("address"))),
                        rs.getString("mac")))
                .forEach(e -> result.put(e.getKey(), e.getValue()));

        return result;
    }

    private static String claimKey(String mac, InetAddress address) {
        return mac + "|" + InetAddresses.toAddrString(address);
    }

    private void flushActivity(Handle handle) {
        if (activity.isEmpty()) {
            return;
        }

        PreparedBatch batch = handle.prepareBatch("INSERT INTO assets_activity(organization_id, tenant_id, mac, " +
                "tap_uuid, bucket, arp_packets, ndp_messages, dhcp_transactions, dns_queries, tcp_sessions, udp_sessions, " +
                "bytes_rx, bytes_tx) VALUES(:organization_id, :tenant_id, :mac, :tap_uuid, :bucket, :arp_packets, " +
                ":ndp_messages, :dhcp_transactions, :dns_queries, :tcp_sessions, :udp_sessions, :bytes_rx, :bytes_tx) " +
                "ON CONFLICT (organization_id, tenant_id, mac, tap_uuid, bucket) DO UPDATE SET " +
                "arp_packets = assets_activity.arp_packets + EXCLUDED.arp_packets, " +
                "ndp_messages = assets_activity.ndp_messages + EXCLUDED.ndp_messages, " +
                "dhcp_transactions = assets_activity.dhcp_transactions + EXCLUDED.dhcp_transactions, " +
                "dns_queries = assets_activity.dns_queries + EXCLUDED.dns_queries, " +
                "tcp_sessions = assets_activity.tcp_sessions + EXCLUDED.tcp_sessions, " +
                "udp_sessions = assets_activity.udp_sessions + EXCLUDED.udp_sessions, " +
                "bytes_rx = assets_activity.bytes_rx + EXCLUDED.bytes_rx, " +
                "bytes_tx = assets_activity.bytes_tx + EXCLUDED.bytes_tx");

        for (Map.Entry<String, long[]> entry : activity.entrySet()) {
            String mac = entry.getKey().substring(0, entry.getKey().indexOf('|'));
            long[] c = entry.getValue();
            batch.bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("mac", mac)
                    .bind("tap_uuid", tapUuid)
                    .bind("bucket", new DateTime(c[KINDS + 2], DateTimeZone.UTC))
                    .bind("arp_packets", c[ActivityKind.ARP.ordinal()])
                    .bind("ndp_messages", c[ActivityKind.NDP.ordinal()])
                    .bind("dhcp_transactions", c[ActivityKind.DHCP.ordinal()])
                    .bind("dns_queries", c[ActivityKind.DNS.ordinal()])
                    .bind("tcp_sessions", c[ActivityKind.TCP.ordinal()])
                    .bind("udp_sessions", c[ActivityKind.UDP.ordinal()])
                    .bind("bytes_rx", c[KINDS])
                    .bind("bytes_tx", c[KINDS + 1])
                    .add();
        }

        batch.execute();
    }

    private void flushAttributes(Handle handle) {
        if (attributes.isEmpty()) {
            return;
        }

        capAttributes(handle);
        if (attributes.isEmpty()) {
            return;
        }

        /*
         * A role is observed by sessions that count only in their first report: a role row that starts with a
         * session reported before (open since before an upgrade, or its address claim came later) starts at one.
         */
        String ofTap = ofTap("assets_attributes", "count", 0);
        String bytesOfTap = ofTap("assets_attributes", "bytes", 1);

        PreparedBatch batch = handle.prepareBatch("INSERT INTO assets_attributes(organization_id, tenant_id, mac, " +
                "dimension, value, count, first_seen, last_seen, bytes, counts_by_tap) VALUES(:organization_id, " +
                ":tenant_id, :mac, :dimension, :value, :first_count, :first_seen, :last_seen, :bytes, " +
                "jsonb_build_object(:tap::text, jsonb_build_array(:first_count::bigint, :bytes::bigint))) " +
                "ON CONFLICT (organization_id, tenant_id, mac, dimension, value) DO UPDATE SET " +
                "counts_by_tap = jsonb_set(assets_attributes.counts_by_tap, ARRAY[:tap::text], jsonb_build_array(" +
                ofTap + " + :count, " + bytesOfTap + " + EXCLUDED.bytes)), " +
                "count = GREATEST(assets_attributes.count, " + ofTap + " + :count), " +
                "bytes = GREATEST(assets_attributes.bytes, " + bytesOfTap + " + EXCLUDED.bytes), " +
                "first_seen = LEAST(assets_attributes.first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(assets_attributes.last_seen, EXCLUDED.last_seen)");

        for (Object[] a : attributes.values()) {
            batch.bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("mac", (String) a[0])
                    .bind("dimension", (String) a[1])
                    .bind("value", (String) a[2])
                    .bind("count", (long) a[3])
                    .bind("first_count", AssetAttributeDimension.ROLE.name().equals(a[1])
                            ? Math.max(1, (long) a[3]) : (long) a[3])
                    .bind("first_seen", (DateTime) a[4])
                    .bind("last_seen", (DateTime) a[5])
                    .bind("bytes", (long) a[6])
                    .bind("tap", tapUuid.toString())
                    .add();
        }

        Set<String> recognitionCandidates = DeviceRecognition.candidates(handle, organizationId, tenantId,
                attributes.values());

        batch.execute();

        DeviceRecognition.markDirty(handle, organizationId, tenantId, recognitionCandidates);
    }

    /*
     * Taps that record the same traffic each report it. A row keeps what every tap counted (counts_by_tap) and
     * shows the highest of them, never their sum. This is what one tap counted so far, to which a report adds.
     * A row from before the counts were kept per tap hands what it has to the first tap that reports for it.
     */
    private static String ofTap(String table, String column, int position) {
        return "COALESCE((" + table + ".counts_by_tap->(:tap::text)->>" + position + ")::bigint, CASE WHEN " + table
                + ".counts_by_tap = '{}'::jsonb THEN " + table + "." + column + " ELSE 0 END)";
    }

    private void flushCommunication(Handle handle) {
        if (communication.isEmpty()) {
            return;
        }

        capCommunicationPorts(handle);

        String sessionsOfTap = ofTap("assets_communication", "sessions", 0);
        String rxOfTap = ofTap("assets_communication", "bytes_rx", 1);
        String txOfTap = ofTap("assets_communication", "bytes_tx", 2);

        PreparedBatch batch = handle.prepareBatch("INSERT INTO assets_communication(organization_id, tenant_id, " +
                "mac, direction, l4_type, peer_type, peer_key, peer_mac, peer_address, peer_asn_number, " +
                "peer_asn_name, peer_country_code, bucket, sessions, bytes_rx, bytes_tx, first_seen, last_seen, " +
                "port, protocol, peer_city, peer_latitude, peer_longitude, counts_by_tap) " +
                "VALUES(:organization_id, :tenant_id, :mac, :direction, :l4_type, :peer_type, :peer_key, " +
                ":peer_mac, :peer_address::inet, :peer_asn_number, :peer_asn_name, :peer_country_code, :bucket::date, " +
                ":sessions, :bytes_rx, :bytes_tx, :first_seen, :last_seen, :port, :protocol, :peer_city, " +
                ":peer_latitude, :peer_longitude, jsonb_build_object(:tap::text, " +
                "jsonb_build_array(:sessions::bigint, :bytes_rx::bigint, :bytes_tx::bigint))) " +
                "ON CONFLICT (organization_id, tenant_id, mac, direction, l4_type, peer_type, peer_key, port, " +
                "protocol, bucket) " +
                "DO UPDATE SET " +
                "counts_by_tap = jsonb_set(assets_communication.counts_by_tap, ARRAY[:tap::text], " +
                "jsonb_build_array(" + sessionsOfTap + " + EXCLUDED.sessions, " + rxOfTap + " + EXCLUDED.bytes_rx, " +
                txOfTap + " + EXCLUDED.bytes_tx)), " +
                "sessions = GREATEST(assets_communication.sessions, " + sessionsOfTap + " + EXCLUDED.sessions), " +
                "bytes_rx = GREATEST(assets_communication.bytes_rx, " + rxOfTap + " + EXCLUDED.bytes_rx), " +
                "bytes_tx = GREATEST(assets_communication.bytes_tx, " + txOfTap + " + EXCLUDED.bytes_tx), " +
                "peer_mac = COALESCE(EXCLUDED.peer_mac, assets_communication.peer_mac), " +
                "peer_asn_name = COALESCE(EXCLUDED.peer_asn_name, assets_communication.peer_asn_name), " +
                "peer_country_code = COALESCE(EXCLUDED.peer_country_code, assets_communication.peer_country_code), " +
                "peer_city = COALESCE(assets_communication.peer_city, EXCLUDED.peer_city), " +
                "peer_latitude = COALESCE(assets_communication.peer_latitude, EXCLUDED.peer_latitude), " +
                "peer_longitude = COALESCE(assets_communication.peer_longitude, EXCLUDED.peer_longitude), " +
                "first_seen = LEAST(assets_communication.first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(assets_communication.last_seen, EXCLUDED.last_seen)");

        for (Object[] c : communication.values()) {
            batch.bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("mac", (String) c[0])
                    .bind("direction", (String) c[1])
                    .bind("l4_type", (String) c[2])
                    .bind("peer_type", (String) c[3])
                    .bind("peer_key", (String) c[4])
                    .bind("peer_mac", (String) c[5])
                    .bind("peer_address", (String) c[6])
                    .bind("peer_asn_number", (Integer) c[7])
                    .bind("peer_asn_name", (String) c[8])
                    .bind("peer_country_code", (String) c[9])
                    .bind("bucket", c[10].toString())
                    .bind("sessions", (long) c[11])
                    .bind("bytes_rx", (long) c[12])
                    .bind("bytes_tx", (long) c[13])
                    .bind("first_seen", (DateTime) c[14])
                    .bind("last_seen", (DateTime) c[15])
                    .bind("port", (int) c[16])
                    .bind("protocol", (String) c[17])
                    .bind("peer_city", (String) c[18])
                    .bind("peer_latitude", (Double) c[19])
                    .bind("peer_longitude", (Double) c[20])
                    .bind("tap", tapUuid.toString())
                    .add();
        }

        batch.execute();
    }

    // Past MAX_VALUES_PER_DIMENSION values per asset and dimension, new values are dropped and existing ones still updated.
    private void capAttributes(Handle handle) {
        Map<String, Integer> inFlush = new HashMap<>();
        attributes.values().removeIf(a -> CAPPED_DIMENSIONS.contains((String) a[1])
                && inFlush.merge(a[0] + "|" + a[1], 1, Integer::sum) > MAX_VALUES_PER_DIMENSION);

        Set<String> macs = new HashSet<>();
        for (Object[] a : attributes.values()) {
            if (CAPPED_DIMENSIONS.contains((String) a[1])) {
                macs.add((String) a[0]);
            }
        }

        if (macs.isEmpty()) {
            return;
        }

        List<Map<String, Object>> saturated = handle.createQuery("SELECT mac, dimension FROM assets_attributes " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                        "AND dimension IN (<dimensions>) AND mac IN (<macs>) " +
                        "GROUP BY mac, dimension HAVING COUNT(*) >= :cap")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bindList("dimensions", new ArrayList<>(CAPPED_DIMENSIONS))
                .bindList("macs", new ArrayList<>(macs))
                .bind("cap", MAX_VALUES_PER_DIMENSION)
                .mapToMap()
                .list();

        for (Map<String, Object> row : saturated) {
            String mac = (String) row.get("mac");
            String dimension = (String) row.get("dimension");
            Set<String> existing = handle.createQuery("SELECT value FROM assets_attributes " +
                            "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                            "AND mac = :mac AND dimension = :dimension")
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("mac", mac)
                    .bind("dimension", dimension)
                    .mapTo(String.class)
                    .set();

            attributes.values().removeIf(a -> mac.equals(a[0]) && dimension.equals(a[1]) && !existing.contains((String) a[2]));
        }
    }

    // Past MAX_PORTS_PER_EDGE ports per edge and day, further ports fold into port 0. A flush accepts at most that
    // many new ports per edge, so an edge saturates after two flushes.
    private void capCommunicationPorts(Handle handle) {
        Set<String> macs = new HashSet<>();
        LocalDate minBucket = null;
        for (Object[] c : communication.values()) {
            macs.add((String) c[0]);
            LocalDate bucket = (LocalDate) c[10];
            if (minBucket == null || bucket.isBefore(minBucket)) {
                minBucket = bucket;
            }
        }

        if (macs.isEmpty()) {
            return;
        }

        Set<String> saturated = new HashSet<>();
        for (Map<String, Object> row : handle.createQuery("SELECT mac, direction, l4_type, peer_type, peer_key, " +
                        "bucket FROM assets_communication WHERE organization_id = :organization_id " +
                        "AND tenant_id = :tenant_id AND mac IN (<macs>) AND bucket >= :min_bucket::date " +
                        "GROUP BY mac, direction, l4_type, peer_type, peer_key, bucket " +
                        "HAVING COUNT(DISTINCT port) >= :cap")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bindList("macs", new ArrayList<>(macs))
                .bind("min_bucket", minBucket.toString())
                .bind("cap", MAX_PORTS_PER_EDGE)
                .mapToMap()
                .list()) {
            saturated.add(row.get("mac") + "|" + row.get("direction") + "|" + row.get("l4_type") + "|"
                    + row.get("peer_type") + "|" + row.get("peer_key") + "|" + row.get("bucket"));
        }

        Map<String, Set<Integer>> acceptedPorts = new HashMap<>();
        List<Object[]> folded = new ArrayList<>();
        Iterator<Map.Entry<String, Object[]>> it = communication.entrySet().iterator();
        while (it.hasNext()) {
            Object[] c = it.next().getValue();
            int port = (int) c[16];
            if (port == 0) {
                continue;
            }

            String edge = c[0] + "|" + c[1] + "|" + c[2] + "|" + c[3] + "|" + c[4] + "|" + c[10];
            Set<Integer> accepted = acceptedPorts.computeIfAbsent(edge, k -> new HashSet<>());
            if (!saturated.contains(edge) && (accepted.contains(port) || accepted.size() < MAX_PORTS_PER_EDGE)) {
                accepted.add(port);
                continue;
            }

            it.remove();
            c[16] = 0;
            folded.add(c);
        }

        for (Object[] c : folded) {
            String key = c[0] + "|" + c[1] + "|" + c[2] + "|" + c[3] + "|" + c[4] + "|0|" + c[17] + "|" + c[10];
            Object[] existing = communication.get(key);
            if (existing == null) {
                communication.put(key, c);
            } else {
                existing[11] = (long) existing[11] + (long) c[11];
                existing[12] = (long) existing[12] + (long) c[12];
                existing[13] = (long) existing[13] + (long) c[13];
                if (((DateTime) c[14]).isBefore((DateTime) existing[14])) {
                    existing[14] = c[14];
                }
                if (((DateTime) c[15]).isAfter((DateTime) existing[15])) {
                    existing[15] = c[15];
                }
            }
        }
    }

}
