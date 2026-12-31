package app.nzyme.core.database;

import app.nzyme.core.assets.db.AssetEntryMapper;
import app.nzyme.core.assets.db.AssetHostnameEntryMapper;
import app.nzyme.core.assets.db.AssetIpAddressEntryMapper;
import app.nzyme.core.bluetooth.db.BluetoothDeviceEntryMapper;
import app.nzyme.core.bluetooth.db.BluetoothDeviceSummaryMapper;
import app.nzyme.core.configuration.node.NodeConfiguration;
import app.nzyme.core.context.db.NetworkContextEntryMapper;
import app.nzyme.core.context.db.MacAddressContextEntryMapper;
import app.nzyme.core.context.db.MacAddressTransparentContextEntryMapper;
import app.nzyme.core.crypto.database.TLSKeyAndCertificateEntryMapper;
import app.nzyme.core.dashboards.db.DashboardEntryMapper;
import app.nzyme.core.dashboards.db.DisplayEntryMapper;
import app.nzyme.core.crypto.database.TLSWildcardKeyAndCertificateEntryMapper;
import app.nzyme.core.database.generic.*;
import app.nzyme.core.detection.alerts.db.DetectionAlertAttributeEntryMapper;
import app.nzyme.core.detection.alerts.db.DetectionAlertEntryMapper;
import app.nzyme.core.detection.alerts.db.DetectionAlertSearchEntryMapper;
import app.nzyme.core.detection.alerts.db.DetectionAlertTimelineEntryMapper;
import app.nzyme.core.distributed.database.NodeEntryMapper;
import app.nzyme.core.distributed.database.metrics.GaugeHistogramBucketMapper;
import app.nzyme.core.distributed.database.metrics.TimerSnapshotMapper;
import app.nzyme.core.distributed.messaging.postgres.PostgresMessageEntryMapper;
import app.nzyme.core.distributed.tasksqueue.postgres.PostgresTasksQueueEntryMapper;
import app.nzyme.core.dot11.db.*;
import app.nzyme.core.dot11.db.monitoring.*;
import app.nzyme.core.dot11.db.monitoring.probereq.MonitoredProbeRequestEntryMapper;
import app.nzyme.core.ethernet.arp.db.ARPStatisticsBucketMapper;
import app.nzyme.core.ethernet.arp.db.ArpPacketEntryMapper;
import app.nzyme.core.ethernet.dhcp.db.DHCPFingerprintExclusionEntryMapper;
import app.nzyme.core.assets.identity.db.DuplicateMacFindingEntryMapper;
import app.nzyme.core.assets.identity.db.IdentityChangeFindingEntryMapper;
import app.nzyme.core.assets.identity.db.AssetLinkEntryMapper;
import app.nzyme.core.assets.identity.db.AssetIdentityExclusionEntryMapper;
import app.nzyme.core.ethernet.dhcp.db.DHCPFlakyFingerprintAssetMapper;
import app.nzyme.core.ethernet.dhcp.db.DHCPStatisticsBucketMapper;
import app.nzyme.core.ethernet.dhcp.db.DHCPTransactionMapper;
import app.nzyme.core.ethernet.dns.db.*;
import app.nzyme.core.ethernet.l4.db.L4AddressDataMapper;
import app.nzyme.core.ethernet.l4.db.L4NumbersMapper;
import app.nzyme.core.ethernet.l4.db.L4SessionMapper;
import app.nzyme.core.ethernet.l4.db.L4SessionsTimelineBucketMapper;
import app.nzyme.core.ethernet.l4.db.L4StatisticsBucketMapper;
import app.nzyme.core.ethernet.nat.db.NATTraversalDiscoveryEntryMapper;
import app.nzyme.core.ethernet.nat.db.NATTraversalDiscoveryHistogramBucketMapper;
import app.nzyme.core.ethernet.nat.db.STUNNegotiationEntryMapper;
import app.nzyme.core.ethernet.portalintegrity.db.PortalIntegrityControlUrlEntryMapper;
import app.nzyme.core.ethernet.portalintegrity.db.PortalIntegrityReportEntryMapper;
import app.nzyme.core.ethernet.portalintegrity.db.PortalIntegrityReportHopEntryMapper;
import app.nzyme.core.ethernet.rtsp.db.RTSPStreamEntryMapper;
import app.nzyme.core.ethernet.socks.db.SocksTunnelEntryMapper;
import app.nzyme.core.ethernet.vpn.db.VpnTunnelEntryMapper;
import app.nzyme.core.ethernet.ipv6transition.db.Ipv6TransitionTunnelEntryMapper;
import app.nzyme.core.ethernet.rdp.db.RDPSessionEntryMapper;
import app.nzyme.core.ethernet.rdp.db.RDPUdpTransportEntryMapper;
import app.nzyme.core.ethernet.ssh.db.SSHSessionEntryMapper;
import app.nzyme.core.ethernet.vnc.db.VNCSessionEntryMapper;
import app.nzyme.core.ethernet.tls.db.TLSCertificateEntryMapper;
import app.nzyme.core.ethernet.tls.db.TLSSessionEntryMapper;
import app.nzyme.core.ethernet.tls.db.TLSSessionTapEntryMapper;
import app.nzyme.core.ethernet.tls.db.TLSChainCertificateEntryMapper;
import app.nzyme.core.ethernet.tls.db.TLSCertificateDetailsEntryMapper;
import app.nzyme.core.ethernet.l4.tcp.db.TcpSessionEntryMapper;
import app.nzyme.core.ethernet.l4.udp.db.UdpConversationEntryMapper;
import app.nzyme.core.ethernet.time.ntp.db.NTPTransactionEntryMapper;
import app.nzyme.core.ethernet.webrtc.db.WebRTCSessionEntryMapper;
import app.nzyme.core.events.db.EventActionEntryMapper;
import app.nzyme.core.events.db.EventEntryMapper;
import app.nzyme.core.events.db.SubscriptionEntryMapper;
import app.nzyme.core.floorplans.db.TenantLocationEntryMapper;
import app.nzyme.core.floorplans.db.TenantLocationFloorEntryMapper;
import app.nzyme.core.floorplans.db.FloorShapeEntryMapper;
import app.nzyme.core.floorplans.db.InfrastructureEntryMapper;
import app.nzyme.core.floorplans.db.ConnectionEntryMapper;
import app.nzyme.core.floorplans.db.TapAttachmentEntryMapper;
import app.nzyme.core.monitoring.GaugeEntryAverageMapper;
import app.nzyme.core.monitoring.TimerEntryAverageMapper;
import app.nzyme.core.monitoring.TimerEntryMapper;
import app.nzyme.core.monitoring.health.db.IndicatorStatusMapper;
import app.nzyme.core.monitors.db.MonitorEntryMapper;
import app.nzyme.core.ethernet.beacons.db.BeaconEntryMapper;
import app.nzyme.core.ethernet.beacons.db.BeaconSourceEntryMapper;
import app.nzyme.core.ethernet.beacons.db.BeaconCheckinEntryMapper;
import app.nzyme.core.ethernet.beacons.db.BeaconNoteEntryMapper;
import app.nzyme.core.ethernet.beacons.db.BeaconExclusionEntryMapper;
import app.nzyme.core.ethernet.recon.db.ReconScanEntryMapper;
import app.nzyme.core.ethernet.recon.db.ReconScanTargetEntryMapper;
import app.nzyme.core.ethernet.recon.db.ReconExclusionEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.ArpSpoofingFindingEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.ArpSpoofingVictimEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.SpoofingExclusionEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.DhcpSpoofingFindingEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.DhcpSpoofingServerEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.DhcpSpoofingVictimEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.DnsSpoofingFindingEntryMapper;
import app.nzyme.core.ethernet.dns.tunnels.db.DnsTunnelFindingEntryMapper;
import app.nzyme.core.ethernet.dns.tunnels.db.DnsTunnelExclusionEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.DnsSpoofingVictimEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.NameResolutionSpoofingFindingEntryMapper;
import app.nzyme.core.ethernet.spoofing.db.NameResolutionSpoofingVictimEntryMapper;
import app.nzyme.core.ethernet.icmp.db.IcmpPacketEntryMapper;
import app.nzyme.core.ethernet.icmp.db.IcmpRedirectEntryMapper;
import app.nzyme.core.ethernet.icmp.db.IcmpTracerouteEntryMapper;
import app.nzyme.core.ethernet.icmp.db.IcmpTunnelEntryMapper;
import app.nzyme.core.ethernet.icmp.db.IcmpExclusionEntryMapper;
import app.nzyme.core.registry.RegistryEntryMapper;
import app.nzyme.core.security.authentication.db.*;
import app.nzyme.core.security.sessions.db.SessionEntryMapper;
import app.nzyme.core.security.sessions.db.SessionEntryWithUserDetailsMapper;
import app.nzyme.core.shared.db.GenericIntegerHistogramEntryMapper;
import app.nzyme.core.shared.db.TapBasedSignalStrengthResultMapper;
import app.nzyme.core.taps.db.metrics.*;
import app.nzyme.core.timelines.db.TimelineEventEntryMapper;
import app.nzyme.core.uav.db.UavEntryMapper;
import app.nzyme.core.uav.db.UavTimelineEntryMapper;
import app.nzyme.core.uav.db.UavTypeEntryMapper;
import app.nzyme.core.uav.db.UavVectorEntryMapper;
import app.nzyme.plugin.Database;
import app.nzyme.core.crypto.database.PGPKeyFingerprintMapper;
import app.nzyme.core.taps.db.*;
import com.codahale.metrics.MetricRegistry;
import com.google.common.collect.Lists;
import java.util.Optional;
import com.google.common.collect.Maps;
import app.nzyme.core.database.maintenance.DatabaseMaintenanceRegistryKeys;
import app.nzyme.core.database.maintenance.ServerSettingRecommendations;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.util.DriverDataSource;
import liquibase.*;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.LiquibaseException;
import liquibase.resource.ClassLoaderResourceAccessor;
import liquibase.ui.LoggerUIService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.ConnectionException;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.HandleCallback;
import org.jdbi.v3.core.HandleConsumer;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.statement.SqlLogger;
import org.jdbi.v3.core.statement.StatementContext;
import org.jdbi.v3.jodatime2.JodaTimePlugin;
import org.jdbi.v3.postgres.PostgresPlugin;
import org.joda.time.DateTime;

import java.sql.Timestamp;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Properties;

public class DatabaseImpl implements Database {

    private static final Logger LOG = LogManager.getLogger(DatabaseImpl.class);

    public static final int DEFAULT_POOL_SIZE = 20;
    public static final String POOL_NAME = "nzyme-db";

    private final NodeConfiguration configuration;

    private HikariDataSource dataSource;
    private SessionSettingsDataSource connections;
    private Jdbi jdbi;

    public DatabaseImpl(NodeConfiguration configuration) {
        this.configuration = configuration;
    }

    public void initialize() throws LiquibaseException {
        Jdbi probe = Jdbi.create("jdbc:" + configuration.databasePath());
        while (true) {
            try (Handle ignored = probe.open()) {
                break;
            } catch (ConnectionException e) {
                LOG.warn("Could not connect to PostgreSQL. Retrying.", e);

                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
            }
        }

        assertSupportedServerVersion(probe);

        this.connections = new SessionSettingsDataSource(new DriverDataSource(
                "jdbc:" + configuration.databasePath(), null, new Properties(), null, null));

        HikariConfig poolConfig = new HikariConfig();
        poolConfig.setDataSource(connections);
        poolConfig.setPoolName(POOL_NAME);
        poolConfig.setMaximumPoolSize(configuration.performance().databasePoolSize());
        poolConfig.setConnectionTimeout(5_000);
        poolConfig.setValidationTimeout(3_000);

        buildConnectionInitSql(probe).ifPresent(sql -> {
            LOG.info("Applying session settings to all pooled database connections: [{}]", sql);
            connections.setInitSql(sql);
        });

        LOG.info("Initializing database connection pool with <{}> maximum connections.",
                configuration.performance().databasePoolSize());

        this.dataSource = new HikariDataSource(poolConfig);

        // TODO use reflection here at some point.
        this.jdbi = Jdbi.create(dataSource)
                .installPlugin(new PostgresPlugin())
                .installPlugin(new JodaTimePlugin())
                .registerRowMapper(new TapMapper())
                .registerRowMapper(new BusMapper())
                .registerRowMapper(new ChannelMapper())
                .registerRowMapper(new CaptureMapper())
                .registerRowMapper(new TapMetricsGaugeMapper())
                .registerRowMapper(new TapMetricsAggregationMapper())
                .registerRowMapper(new DNSStatisticsBucketMapper())
                .registerRowMapper(new DNSTrafficSummaryMapper())
                .registerRowMapper(new DNSPairSummaryMapper())
                .registerRowMapper(new PGPKeyFingerprintMapper())
                .registerRowMapper(new NodeEntryMapper())
                .registerRowMapper(new GaugeHistogramBucketMapper())
                .registerRowMapper(new TimerSnapshotMapper())
                .registerRowMapper(new IndicatorStatusMapper())
                .registerRowMapper(new TLSKeyAndCertificateEntryMapper())
                .registerRowMapper(new TLSWildcardKeyAndCertificateEntryMapper())
                .registerRowMapper(new PostgresMessageEntryMapper())
                .registerRowMapper(new PostgresTasksQueueEntryMapper())
                .registerRowMapper(new OrganizationEntryMapper())
                .registerRowMapper(new TenantEntryMapper())
                .registerRowMapper(new UserEntryMapper())
                .registerRowMapper(new TapPermissionEntryMapper())
                .registerRowMapper(new SessionEntryMapper())
                .registerRowMapper(new SessionEntryWithUserDetailsMapper())
                .registerRowMapper(new RegistryEntryMapper())
                .registerRowMapper(new EventEntryMapper())
                .registerRowMapper(new EventActionEntryMapper())
                .registerRowMapper(new SubscriptionEntryMapper())
                .registerRowMapper(new BSSIDSummaryMapper())
                .registerRowMapper(new SSIDChannelDetailsMapper())
                .registerRowMapper(new BSSIDAndSSIDCountHistogramEntryMapper())
                .registerRowMapper(new SSIDDetailsMapper())
                .registerRowMapper(new Dot11AdvertisementHistogramEntryMapper())
                .registerRowMapper(new SignalTrackHistogramEntryMapper())
                .registerRowMapper(new ActiveChannelMapper())
                .registerRowMapper(new ConnectedClientDetailsMapper())
                .registerRowMapper(new DisconnectedClientDetailsMapper())
                .registerRowMapper(new ClientHistogramEntryMapper())
                .registerRowMapper(new ClientActivityHistogramEntryMapper())
                .registerRowMapper(new FirstLastSeenTupleMapper())
                .registerRowMapper(new MonitoredSSIDMapper())
                .registerRowMapper(new MonitoredBSSIDMapper())
                .registerRowMapper(new MonitoredFingerprintMapper())
                .registerRowMapper(new MonitoredChannelMapper())
                .registerRowMapper(new MonitoredSecuritySuiteMapper())
                .registerRowMapper(new BSSIDWithTapMapper())
                .registerRowMapper(new DetectionAlertEntryMapper())
                .registerRowMapper(new DetectionAlertSearchEntryMapper())
                .registerRowMapper(new DetectionAlertAttributeEntryMapper())
                .registerRowMapper(new DetectionAlertTimelineEntryMapper())
                .registerRowMapper(new DiscoHistogramEntryMapper())
                .registerRowMapper(new DiscoFrameEntryMapper())
                .registerRowMapper(new ChannelSwitchEntryMapper())
                .registerRowMapper(new ChannelSwitchHistogramEntryMapper())
                .registerRowMapper(new ChannelSwitchChannelCountMapper())
                .registerRowMapper(new DiscoReasonCodeCountMapper())
                .registerRowMapper(new DiscoFrequencyCountMapper())
                .registerRowMapper(new BSSIDFrameCountMapper())
                .registerRowMapper(new BSSIDPairFrameCountMapper())
                .registerRowMapper(new MacAddressContextEntryMapper())
                .registerRowMapper(new TapBasedSignalStrengthResultMapper())
                .registerRowMapper(new RestrictedSSIDSubstringMapper())
                .registerRowMapper(new ClientSignalStrengthResultMapper())
                .registerRowMapper(new TenantLocationEntryMapper())
                .registerRowMapper(new TenantLocationFloorEntryMapper())
                .registerRowMapper(new FloorShapeEntryMapper())
                .registerRowMapper(new InfrastructureEntryMapper())
                .registerRowMapper(new ConnectionEntryMapper())
                .registerRowMapper(new TapAttachmentEntryMapper())
                .registerRowMapper(new TapBasedSignalStrengthResultHistogramEntryMapper())
                .registerRowMapper(new TapMetricsTimerHistogramAggregationMapper())
                .registerRowMapper(new Dot11FrequencyAndChannelWidthEntryMapper())
                .registerRowMapper(new TcpSessionEntryMapper())
                .registerRowMapper(new DNSLogEntryMapper())
                .registerRowMapper(new SocksTunnelEntryMapper())
                .registerRowMapper(new VpnTunnelEntryMapper())
                .registerRowMapper(new Ipv6TransitionTunnelEntryMapper())
                .registerRowMapper(new SSHSessionEntryMapper())
                .registerRowMapper(new VNCSessionEntryMapper())
                .registerRowMapper(new RDPSessionEntryMapper())
                .registerRowMapper(new RDPUdpTransportEntryMapper())
                .registerRowMapper(new TLSSessionEntryMapper())
                .registerRowMapper(new TLSCertificateEntryMapper())
                .registerRowMapper(new TLSSessionTapEntryMapper())
                .registerRowMapper(new TLSChainCertificateEntryMapper())
                .registerRowMapper(new TLSCertificateDetailsEntryMapper())
                .registerRowMapper(new DateTimeNumberAggregationResultMapper())
                .registerRowMapper(new TimerEntryMapper())
                .registerRowMapper(new BluetoothDeviceEntryMapper())
                .registerRowMapper(new BluetoothDeviceSummaryMapper())
                .registerRowMapper(new GenericIntegerHistogramEntryMapper())
                .registerRowMapper(new MonitoredProbeRequestEntryMapper())
                .registerRowMapper(new MacAddressTransparentContextEntryMapper())
                .registerRowMapper(new Dot11KnownNetworkMapper())
                .registerRowMapper(new Dot11KnownClientMapper())
                .registerRowMapper(new UavEntryMapper())
                .registerRowMapper(new UavTimelineEntryMapper())
                .registerRowMapper(new UavTypeEntryMapper())
                .registerRowMapper(new UavVectorEntryMapper())
                .registerRowMapper(new DHCPTransactionMapper())
                .registerRowMapper(new AssetEntryMapper())
                .registerRowMapper(new AssetHostnameEntryMapper())
                .registerRowMapper(new AssetIpAddressEntryMapper())
                .registerRowMapper(new UdpConversationEntryMapper())
                .registerRowMapper(new L4SessionMapper())
                .registerRowMapper(new ArpPacketEntryMapper())
                .registerRowMapper(new ARPStatisticsBucketMapper())
                .registerRowMapper(new LatLonResultMapper())
                .registerRowMapper(new TimerEntryAverageMapper())
                .registerRowMapper(new GaugeEntryAverageMapper())
                .registerRowMapper(new TapMetricsGaugeAggregationMapper())
                .registerRowMapper(new TapMetricsTimerAggregationMapper())
                .registerRowMapper(new EngagementLogEntryMapper())
                .registerRowMapper(new L4StatisticsBucketMapper())
                .registerRowMapper(new L4SessionsTimelineBucketMapper())
                .registerRowMapper(new L4NumbersMapper())
                .registerRowMapper(new NumberNumberAggregationResultMapper())
                .registerRowMapper(new StringNumberAggregationResultMapper())
                .registerRowMapper(new NumberNumberNumberAggregationResultMapper())
                .registerRowMapper(new StringNumberNumberAggregationResultMapper())
                .registerRowMapper(new L4AddressDataAddressNumberNumberAggregationResultMapper())
                .registerRowMapper(new DHCPStatisticsBucketMapper())
                .registerRowMapper(new DHCPFlakyFingerprintAssetMapper())
                .registerRowMapper(new DHCPFingerprintExclusionEntryMapper())
                .registerRowMapper(new DuplicateMacFindingEntryMapper())
                .registerRowMapper(new IdentityChangeFindingEntryMapper())
                .registerRowMapper(new AssetLinkEntryMapper())
                .registerRowMapper(new AssetIdentityExclusionEntryMapper())
                .registerRowMapper(new NTPTransactionEntryMapper())
                .registerRowMapper(new StringDoubleDoubleNumberAggregationResultMapper())
                .registerRowMapper(new StringStringNumberAggregationResultMapper())
                .registerRowMapper(new L4AddressDataMapper())
                .registerRowMapper(new MonitorEntryMapper())
                .registerRowMapper(new BeaconEntryMapper())
                .registerRowMapper(new BeaconSourceEntryMapper())
                .registerRowMapper(new BeaconCheckinEntryMapper())
                .registerRowMapper(new BeaconNoteEntryMapper())
                .registerRowMapper(new BeaconExclusionEntryMapper())
                .registerRowMapper(new ReconScanEntryMapper())
                .registerRowMapper(new ReconScanTargetEntryMapper())
                .registerRowMapper(new ReconExclusionEntryMapper())
                .registerRowMapper(new ArpSpoofingFindingEntryMapper())
                .registerRowMapper(new ArpSpoofingVictimEntryMapper())
                .registerRowMapper(new SpoofingExclusionEntryMapper())
                .registerRowMapper(new DhcpSpoofingServerEntryMapper())
                .registerRowMapper(new DhcpSpoofingFindingEntryMapper())
                .registerRowMapper(new DhcpSpoofingVictimEntryMapper())
                .registerRowMapper(new NameResolutionSpoofingFindingEntryMapper())
                .registerRowMapper(new NameResolutionSpoofingVictimEntryMapper())
                .registerRowMapper(new DnsSpoofingFindingEntryMapper())
                .registerRowMapper(new DnsSpoofingVictimEntryMapper())
                .registerRowMapper(new DnsTunnelFindingEntryMapper())
                .registerRowMapper(new DnsTunnelExclusionEntryMapper())
                .registerRowMapper(new IcmpPacketEntryMapper())
                .registerRowMapper(new IcmpRedirectEntryMapper())
                .registerRowMapper(new IcmpTracerouteEntryMapper())
                .registerRowMapper(new IcmpTunnelEntryMapper())
                .registerRowMapper(new IcmpExclusionEntryMapper())
                .registerRowMapper(new TimelineEventEntryMapper())
                .registerRowMapper(new RTSPStreamEntryMapper())
                .registerRowMapper(new NATTraversalDiscoveryEntryMapper())
                .registerRowMapper(new NATTraversalDiscoveryHistogramBucketMapper())
                .registerRowMapper(new STUNNegotiationEntryMapper())
                .registerRowMapper(new PortalIntegrityReportEntryMapper())
                .registerRowMapper(new PortalIntegrityControlUrlEntryMapper())
                .registerRowMapper(new PortalIntegrityReportHopEntryMapper())
                .registerRowMapper(new WebRTCSessionEntryMapper())
                .registerRowMapper(new AssetPairNumberAggregationResultMapper())
                .registerRowMapper(new L4AddressPairNumberAggregationResultMapper())
                .registerRowMapper(new NetworkContextEntryMapper())
                .registerRowMapper(new ApiKeyEntryMapper())
                .registerRowMapper(new DashboardEntryMapper())
                .registerRowMapper(new DisplayEntryMapper());

        if (configuration.slowQueryLogThreshold().isPresent()) {
            LOG.info("Slow query log enabled with threshold <{}ms>.", configuration.slowQueryLogThreshold().get());

            this.jdbi.setSqlLogger(new SqlLogger() {
                @Override
                public void logAfterExecution(StatementContext context) {
                    if (context.getElapsedTime(ChronoUnit.MILLIS) > configuration.slowQueryLogThreshold().get()) {
                        LOG.info("Slow query: <{}ms> [{}]",
                                context.getElapsedTime(ChronoUnit.MILLIS), context.getParsedSql().getSql());
                    }
                }
            });
        }

        JdbcConnection connection = new JdbcConnection(jdbi.open().getConnection());

        Liquibase liquibase = null;
        try {
            liquibase.database.Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(connection);
            liquibase = new liquibase.Liquibase("db/migrations.xml", new ClassLoaderResourceAccessor(), database);

            routeLiquibaseLogging(liquibase);

            if (!liquibase.listUnrunChangeSets(new Contexts(), new LabelExpression()).isEmpty()) {
                throw new RuntimeException("There are pending database changesets. Please run migrations.");
            }
        } finally {
            if (liquibase != null) {
                liquibase.close();
            }
            if (!connection.isClosed()) {
                connection.close();
            }
        }
    }

    public void migrate() throws LiquibaseException {
        Jdbi migrationJdbi = Jdbi.create("jdbc:" + configuration.databasePath())
                .installPlugin(new PostgresPlugin());

        JdbcConnection migrationConnection;

        // Try to establish connection, retry if connection fails.
        while (true) {
            try {
                migrationConnection = new JdbcConnection(migrationJdbi.open().getConnection());
                break;
            } catch (ConnectionException e) {
                LOG.warn("Could not connect to PostgreSQL. Retrying.", e);

                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
            }
        }

        assertSupportedServerVersion(migrationJdbi);

        Liquibase liquibase = null;
        try {
            LOG.info("Running database migrations.");
            liquibase.database.Database database = DatabaseFactory.getInstance()
                    .findCorrectDatabaseImplementation(migrationConnection);
            liquibase = new liquibase.Liquibase(
                    "db/migrations.xml", new ClassLoaderResourceAccessor(), database
            );

            routeLiquibaseLogging(liquibase);

            liquibase.update(new Contexts(), new LabelExpression());
            LOG.info("All database migrations complete.");
        } finally {
            if (liquibase != null) {
                liquibase.close();
            }
            if (!migrationConnection.isClosed()) {
                migrationConnection.close();
            }
        }
    }

    private static void assertSupportedServerVersion(Jdbi jdbi) {
        int versionNumber = jdbi.withHandle(handle ->
                handle.createQuery("SELECT current_setting('server_version_num')::int").mapTo(Integer.class).one()
        );
        String version = jdbi.withHandle(handle ->
                handle.createQuery("SELECT current_setting('server_version')").mapTo(String.class).one()
        );

        assertSupportedServerVersion(versionNumber, version);
        LOG.info("Connected to PostgreSQL {}.", version);
    }

    static void assertSupportedServerVersion(int versionNumber, String version) {
        if (versionNumber < ServerSettingRecommendations.REQUIRED_VERSION) {
            String message = "PostgreSQL " + version + " is not supported. Nzyme needs PostgreSQL "
                    + ServerSettingRecommendations.majorVersion(ServerSettingRecommendations.REQUIRED_VERSION)
                    + " or newer, and recommends "
                    + ServerSettingRecommendations.majorVersion(ServerSettingRecommendations.RECOMMENDED_VERSION)
                    + " or newer. Upgrade the database server before starting Nzyme.";
            LOG.fatal(message);
            throw new RuntimeException(message);
        }

        if (versionNumber < ServerSettingRecommendations.RECOMMENDED_VERSION) {
            LOG.warn("PostgreSQL {} is older than the recommended release {}. It still works, but is at or past "
                            + "the end of its upstream support. The Database Configuration health indicator will "
                            + "point this out.", version,
                    ServerSettingRecommendations.majorVersion(ServerSettingRecommendations.RECOMMENDED_VERSION));
        }
    }

    // Read with a plain connection: the registry service does not exist yet when the pool is built.
    static Optional<String> buildConnectionInitSql(Jdbi probe) {
        try {
            return readConnectionInitSql(probe);
        } catch (Exception e) {
            // The registry table does not exist before the first migration.
            LOG.debug("Could not read session settings from registry. Using defaults.", e);
            return Optional.of(buildConnectionInitSql(
                    Integer.parseInt(DatabaseMaintenanceRegistryKeys.SESSION_WORK_MEM_MB.defaultValue().orElse("64"))));
        }
    }

    private static Optional<String> readConnectionInitSql(Jdbi jdbi) {
        Map<String, String> values = Maps.newHashMap();
        jdbi.useHandle(handle -> handle.createQuery("SELECT key, value FROM registry WHERE key IN (<keys>) " +
                        "AND organization_id IS NULL AND tenant_id IS NULL")
                .bindList("keys", List.of(
                        "core." + DatabaseMaintenanceRegistryKeys.SESSION_TUNING_ENABLED.key(),
                        "core." + DatabaseMaintenanceRegistryKeys.SESSION_WORK_MEM_MB.key()))
                .map((rs, ctx) -> values.put(rs.getString("key"), rs.getString("value")))
                .list());

        boolean enabled = Boolean.parseBoolean(values.getOrDefault(
                "core." + DatabaseMaintenanceRegistryKeys.SESSION_TUNING_ENABLED.key(),
                DatabaseMaintenanceRegistryKeys.SESSION_TUNING_ENABLED.defaultValue().orElse("true")));

        if (!enabled) {
            return Optional.empty();
        }

        int workMemMb = Integer.parseInt(values.getOrDefault(
                "core." + DatabaseMaintenanceRegistryKeys.SESSION_WORK_MEM_MB.key(),
                DatabaseMaintenanceRegistryKeys.SESSION_WORK_MEM_MB.defaultValue().orElse("64")));

        return Optional.of(buildConnectionInitSql(workMemMb));
    }

    // Idle connections are replaced at once, connections in use when they are returned to the pool.
    public synchronized void reloadSessionSettings() {
        Optional<String> sql;
        try {
            sql = readConnectionInitSql(jdbi);
        } catch (Exception e) {
            LOG.error("Could not read session settings from registry. Keeping the current session settings.", e);
            return;
        }

        if (!connections.setInitSql(sql.orElse(null))) {
            return;
        }

        LOG.info("Session settings changed. Replacing all pooled database connections: [{}]",
                sql.orElse("no session settings"));
        dataSource.getHikariPoolMXBean().softEvictConnections();
    }

    static String buildConnectionInitSql(int workMemMb) {
        return "SET work_mem = '" + Math.max(4, Math.min(4096, workMemMb)) + "MB'; SET jit = off";
    }

    public long getTotalSize() {
        return withHandle(handle ->
                handle.createQuery("SELECT pg_database_size(current_database())")
                .mapTo(Long.class)
                .one());
    }

    public long getTableSize(String tableName) {
        return withHandle(handle ->
                handle.createQuery("SELECT pg_total_relation_size(:table)")
                        .bind("table", tableName)
                        .mapTo(Long.class)
                        .one());
    }

    public List<DataTableInformation> getTablesOfDataCategory(DataCategory category) {
        List<DataTableInformation> tables = Lists.newArrayList();

        switch (category) {
            case DOT11 -> {
                tables.add(new DataTableInformation(
                        "dot11_bssids",
                        "SELECT COUNT(*) FROM dot11_bssids WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_bssids WHERE created_at < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_bssid_clients",
                        "SELECT COUNT(*) FROM dot11_bssid_clients LEFT JOIN dot11_bssids ON dot11_bssids.id = dot11_bssid_clients.bssid_id WHERE dot11_bssids.tap_uuid IN (<taps>)",
                        null
                ));

                tables.add(new DataTableInformation(
                        "dot11_ssids",
                        "SELECT COUNT(*) FROM dot11_ssids WHERE tap_uuid IN (<taps>)",
                        null
                ));

                tables.add(new DataTableInformation(
                        "dot11_channel_histograms",
                        "SELECT COUNT(*) FROM dot11_channel_histograms LEFT JOIN dot11_ssids ON dot11_ssids.id = dot11_channel_histograms.ssid_id WHERE dot11_ssids.tap_uuid IN (<taps>)",
                        null
                ));

                tables.add(new DataTableInformation(
                        "dot11_channels",
                        "SELECT COUNT(*) FROM dot11_channels LEFT JOIN dot11_ssids ON dot11_ssids.id = dot11_channels.ssid_id WHERE dot11_ssids.tap_uuid IN (<taps>)",
                        null
                ));

                tables.add(new DataTableInformation(
                        "dot11_disco_frames",
                        "SELECT COUNT(*) FROM dot11_disco_frames WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_disco_frames WHERE created_at < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_connection_frames",
                        "SELECT COUNT(*) FROM dot11_connection_frames WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_connection_frames WHERE created_at < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_frame_overflows",
                        "SELECT COUNT(*) FROM dot11_frame_overflows WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_frame_overflows WHERE created_at < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_disco_anomalies",
                        "SELECT COUNT(*) FROM dot11_disco_anomalies WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_disco_anomalies WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_advertisement_anomalies",
                        "SELECT COUNT(*) FROM dot11_advertisement_anomalies WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_advertisement_anomalies WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_bandit_detections",
                        "SELECT COUNT(*) FROM dot11_bandit_detections WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_bandit_detections WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_device_recognitions",
                        "SELECT COUNT(*) FROM dot11_device_recognitions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_device_recognitions WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_bandit_device_signals",
                        "SELECT COUNT(*) FROM dot11_bandit_device_signals WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_bandit_device_signals WHERE bucket < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_bandit_sender_signals",
                        "SELECT COUNT(*) FROM dot11_bandit_sender_signals WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_bandit_sender_signals WHERE bucket < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_bandit_sender_names",
                        "SELECT COUNT(*) FROM dot11_bandit_sender_names WHERE <scope>",
                        "DELETE FROM dot11_bandit_sender_names WHERE <scope> AND last_seen < :since",
                        true
                ));

                tables.add(new DataTableInformation(
                        "dot11_advertisement_anomaly_ssids",
                        "SELECT COUNT(*) FROM dot11_advertisement_anomaly_ssids LEFT JOIN dot11_advertisement_anomalies ON dot11_advertisement_anomalies.id = dot11_advertisement_anomaly_ssids.anomaly_id WHERE dot11_advertisement_anomalies.tap_uuid IN (<taps>)",
                        null
                ));

                tables.add(new DataTableInformation(
                        "dot11_advertisement_anomaly_clients",
                        "SELECT COUNT(*) FROM dot11_advertisement_anomaly_clients LEFT JOIN dot11_advertisement_anomalies ON dot11_advertisement_anomalies.id = dot11_advertisement_anomaly_clients.anomaly_id WHERE dot11_advertisement_anomalies.tap_uuid IN (<taps>)",
                        null
                ));

                tables.add(new DataTableInformation(
                        "dot11_advertisement_anomaly_bssids",
                        "SELECT COUNT(*) FROM dot11_advertisement_anomaly_bssids WHERE tap_uuid IN (<taps>)",
                        null
                ));

                tables.add(new DataTableInformation(
                        "dot11_channel_switches",
                        "SELECT COUNT(*) FROM dot11_channel_switches WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_channel_switches WHERE created_at < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_fingerprints",
                        "SELECT COUNT(*) FROM dot11_fingerprints WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_fingerprints WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_clients",
                        "SELECT COUNT(*) FROM dot11_clients WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dot11_clients WHERE created_at < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dot11_client_probereq_ssids",
                        "SELECT COUNT(*) FROM dot11_client_probereq_ssids WHERE tap_uuid IN (<taps>)",
                        null
                ));
            }
            case BLUETOOTH -> {
                tables.add(new DataTableInformation(
                        "bluetooth_devices",
                        "SELECT COUNT(*) FROM bluetooth_devices WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM bluetooth_devices WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));
            }
            case ETHERNET_L4 -> {
                tables.add(new DataTableInformation(
                        "arp_packets",
                        "SELECT COUNT(*) FROM arp_packets WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM arp_packets WHERE timestamp < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "icmp_packets",
                        "SELECT COUNT(*) FROM icmp_packets WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM icmp_packets WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "ndp_messages",
                        "SELECT COUNT(*) FROM ndp_messages WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM ndp_messages WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "ndp_router_advertisements",
                        "SELECT COUNT(*) FROM ndp_router_advertisements WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM ndp_router_advertisements WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "dhcp_transactions",
                        "SELECT COUNT(*) FROM dhcp_transactions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dhcp_transactions WHERE latest_packet < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "l4_sessions",
                        "SELECT COUNT(*) FROM l4_sessions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM l4_sessions WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "tcp_probes",
                        "SELECT COUNT(*) FROM tcp_probes WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM tcp_probes WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "l4_statistics",
                        "SELECT COUNT(*) FROM l4_statistics WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM l4_statistics WHERE timestamp < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "ssh_sessions",
                        "SELECT COUNT(*) FROM ssh_sessions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM ssh_sessions WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "snmp_pairs",
                        "SELECT COUNT(*) FROM snmp_pairs WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM snmp_pairs WHERE bucket < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "vnc_sessions",
                        "SELECT COUNT(*) FROM vnc_sessions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM vnc_sessions WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "rdp_sessions",
                        "SELECT COUNT(*) FROM rdp_sessions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM rdp_sessions WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "rdp_udp_transports",
                        "SELECT COUNT(*) FROM rdp_udp_transports WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM rdp_udp_transports WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "remote_access_sessions",
                        "SELECT COUNT(*) FROM remote_access_sessions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM remote_access_sessions WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "socks_tunnels",
                        "SELECT COUNT(*) FROM socks_tunnels WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM socks_tunnels WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "vpn_tunnels",
                        "SELECT COUNT(*) FROM vpn_tunnels WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM vpn_tunnels WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "ipv6_transition_tunnels",
                        "SELECT COUNT(*) FROM ipv6_transition_tunnels WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM ipv6_transition_tunnels WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "ntp_transactions",
                        "SELECT COUNT(*) FROM ntp_transactions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM ntp_transactions WHERE (timestamp_client_tap_receive < :since OR timestamp_server_tap_receive < :since) AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "nat_traversal_discoveries",
                        "SELECT COUNT(*) FROM nat_traversal_discoveries WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM nat_traversal_discoveries WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "nat_stun_negotiation_flows",
                        "SELECT COUNT(*) FROM nat_stun_negotiation_flows WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM nat_stun_negotiation_flows WHERE last_activity < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "rtsp_streams",
                        "SELECT COUNT(*) FROM rtsp_streams WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM rtsp_streams WHERE setup_most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "webrtc_conversations",
                        "SELECT COUNT(*) FROM webrtc_conversations WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM webrtc_conversations WHERE last_activity < :since AND tap_uuid IN (<taps>)"
                ));
                tables.add(new DataTableInformation(
                        "tls_sessions",
                        "SELECT COUNT(*) FROM tls_sessions WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM tls_sessions WHERE most_recent_segment_time < :since AND tap_uuid IN (<taps>)"
                ));
            }
            case ETHERNET_DNS -> {
                tables.add(new DataTableInformation(
                        "dns_log",
                        "SELECT COUNT(*) FROM dns_log WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dns_log WHERE timestamp < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dns_pairs",
                        "SELECT COUNT(*) FROM dns_pairs WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dns_pairs WHERE created_at < :since AND tap_uuid IN (<taps>)"
                ));

                tables.add(new DataTableInformation(
                        "dns_statistics",
                        "SELECT COUNT(*) FROM dns_statistics WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM dns_statistics WHERE created_at < :since AND tap_uuid IN (<taps>)"
                ));
            }
            case PORTAL_INTEGRITY -> {
                tables.add(new DataTableInformation(
                        "portal_integrity_reports",
                        "SELECT COUNT(*) FROM portal_integrity_reports WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM portal_integrity_reports WHERE probed_at < :since AND tap_uuid IN (<taps>)"
                ));

                // Control URLs with an expectation are configuration and stay, unless their tap was deleted.
                tables.add(new DataTableInformation(
                        "portal_integrity_control_urls",
                        "SELECT COUNT(*) FROM portal_integrity_control_urls WHERE <scope>",
                        "DELETE FROM portal_integrity_control_urls WHERE <scope> AND last_report_at < :since " +
                                "AND (expectation = 'NOT_MONITORED' " +
                                "OR tap_uuid IN (SELECT uuid FROM taps WHERE deleted = true))",
                        true
                ));
            }
            case TLS_CERTIFICATES -> {
                /*
                 * Certificates are shared across taps and tenants, keyed by fingerprint. A tenant's row count is
                 * the number of distinct certificates its taps have referenced. Purging drops certificates that
                 * have not been seen for the retention time, but never one that a stored TLS session or portal
                 * integrity report still references, so no details page loses its chain.
                 */
                tables.add(new DataTableInformation(
                        "certificates",
                        "SELECT COUNT(DISTINCT sha256) FROM (" +
                                "SELECT h.sha256 FROM tls_sessions AS s " +
                                "CROSS JOIN LATERAL unnest(COALESCE(s.server_chain_sha256, '{}') || COALESCE(s.client_chain_sha256, '{}')) AS h(sha256) " +
                                "WHERE s.tap_uuid IN (<taps>) " +
                                "UNION ALL " +
                                "SELECT decode(j.hex, 'hex') AS sha256 FROM portal_integrity_hops AS hop " +
                                "JOIN portal_integrity_reports AS r ON r.uuid = hop.report_uuid " +
                                "CROSS JOIN LATERAL jsonb_array_elements_text(COALESCE(hop.tls->'chain_sha256', '[]'::jsonb)) AS j(hex) " +
                                "WHERE r.tap_uuid IN (<taps>)" +
                                ") AS refs",
                        "DELETE FROM certificates AS c WHERE c.last_seen < :since " +
                                "AND NOT EXISTS (SELECT 1 FROM tls_sessions AS s " +
                                "WHERE s.server_chain_sha256 @> ARRAY[c.sha256] OR s.client_chain_sha256 @> ARRAY[c.sha256]) " +
                                "AND NOT EXISTS (SELECT 1 FROM portal_integrity_hops AS hop " +
                                "WHERE hop.tls->'chain_sha256' ?? encode(c.sha256, 'hex'))"
                ));
            }
            case UAV -> {
                tables.add(new DataTableInformation(
                        "uavs",
                        "SELECT COUNT(*) FROM uavs WHERE tap_uuid IN (<taps>)",
                        "DELETE FROM uavs WHERE last_seen < :since AND tap_uuid IN (<taps>)"
                ));
            }
            case ASSET_ACTIVITY -> {
                tables.add(new DataTableInformation(
                        "assets_activity",
                        "SELECT COUNT(*) FROM assets_activity WHERE <scope>",
                        "DELETE FROM assets_activity WHERE <scope> AND bucket < :since",
                        true
                ));
            }
            case ASSET_ATTRIBUTES -> {
                tables.add(new DataTableInformation(
                        "assets_attributes",
                        "SELECT COUNT(*) FROM assets_attributes WHERE <scope>",
                        "DELETE FROM assets_attributes WHERE <scope> AND last_seen < :since",
                        true
                ));
                tables.add(new DataTableInformation(
                        "assets_mdns_services",
                        "SELECT COUNT(*) FROM assets_mdns_services WHERE <scope>",
                        // In the order tap reports write the rows, so that a purge waits for a report and not both.
                        "DELETE FROM assets_mdns_services WHERE id IN (SELECT id FROM assets_mdns_services " +
                                "WHERE <scope> AND last_seen < :since " +
                                "ORDER BY organization_id, tenant_id, mac, service_type, instance FOR UPDATE)",
                        true
                ));
            }
            case ASSET_COMMUNICATION -> {
                tables.add(new DataTableInformation(
                        "assets_communication",
                        "SELECT COUNT(*) FROM assets_communication WHERE <scope>",
                        "DELETE FROM assets_communication WHERE <scope> AND bucket < :since",
                        true
                ));
            }
            case ASSET_IP_ADDRESSES -> {
                tables.add(new DataTableInformation(
                        "assets_ip_addresses",
                        "SELECT COUNT(*) FROM assets_ip_addresses WHERE asset_id IN (SELECT id FROM assets WHERE <scope>)",
                        "DELETE FROM assets_ip_addresses WHERE asset_id IN (SELECT id FROM assets WHERE <scope>) " +
                                "AND last_seen < :since",
                        true
                ));
            }
            case ASSET_STATISTICS -> {
                tables.add(new DataTableInformation(
                        "assets_statistics",
                        "SELECT COUNT(*) FROM assets_statistics WHERE <scope>",
                        "DELETE FROM assets_statistics WHERE <scope> AND timestamp < :since",
                        true
                ));
            }
            case ASSET_IDENTITY -> {
                tables.add(new DataTableInformation(
                        "assets_identity_duplicate_findings",
                        "SELECT COUNT(*) FROM assets_identity_duplicate_findings WHERE <scope>",
                        "DELETE FROM assets_identity_duplicate_findings WHERE <scope> AND last_seen < :since",
                        true
                ));
                tables.add(new DataTableInformation(
                        "assets_identity_change_findings",
                        "SELECT COUNT(*) FROM assets_identity_change_findings WHERE <scope>",
                        "DELETE FROM assets_identity_change_findings WHERE <scope> AND last_seen < :since",
                        true
                ));
                tables.add(new DataTableInformation(
                        "assets_links",
                        "SELECT COUNT(*) FROM assets_links WHERE <scope>",
                        "DELETE FROM assets_links WHERE <scope> AND status <> 'CONFIRMED' AND detected_at < :since",
                        true
                ));
                tables.add(new DataTableInformation(
                        "assets_identity_successor_checks",
                        "SELECT COUNT(*) FROM assets_identity_successor_checks WHERE <scope>",
                        "DELETE FROM assets_identity_successor_checks WHERE <scope> AND created_at < :since",
                        true
                ));
            }
            case ASSET_RECOGNITION -> {
                tables.add(new DataTableInformation(
                        "assets_recognitions",
                        "SELECT COUNT(*) FROM assets_recognitions WHERE <scope>",
                        "DELETE FROM assets_recognitions WHERE <scope> AND ended_at < :since",
                        true
                ));
                tables.add(new DataTableInformation(
                        "assets_recognition_state",
                        "SELECT COUNT(*) FROM assets_recognition_state WHERE <scope>",
                        "DELETE FROM assets_recognition_state AS s WHERE <scope> AND s.created_at < :since " +
                                "AND NOT EXISTS (SELECT 1 FROM assets AS a WHERE a.organization_id = s.organization_id " +
                                "AND a.tenant_id = s.tenant_id AND a.mac = s.mac)",
                        true
                ));
                tables.add(new DataTableInformation(
                        "assets_recognition_marks",
                        "SELECT COUNT(*) FROM assets_recognition_marks WHERE <scope>",
                        "DELETE FROM assets_recognition_marks WHERE <scope> AND created_at < :since",
                        true
                ));
            }
            case ASSET_VAMPIRE_FINDINGS -> {
                // The hours go first: what is left of them belongs to findings that are still there.
                tables.add(new DataTableInformation(
                        "assets_vampire_finding_hours",
                        "SELECT COUNT(*) FROM assets_vampire_finding_hours WHERE <scope>",
                        "DELETE FROM assets_vampire_finding_hours WHERE <scope> AND bucket < :since",
                        true
                ));
                tables.add(new DataTableInformation(
                        "assets_vampire_findings",
                        "SELECT COUNT(*) FROM assets_vampire_findings WHERE <scope>",
                        "DELETE FROM assets_vampire_findings WHERE <scope> AND ended_at < :since",
                        true
                ));
            }
            case SEGMENTATION_FLOWS -> {
                tables.add(new DataTableInformation(
                        "segmentation_flows",
                        "SELECT COUNT(*) FROM segmentation_flows WHERE <scope>",
                        "DELETE FROM segmentation_flows WHERE <scope> AND bucket < :since",
                        true
                ));
                tables.add(new DataTableInformation(
                        "segmentation_crossings",
                        "SELECT COUNT(*) FROM segmentation_crossings WHERE <scope>",
                        "DELETE FROM segmentation_crossings WHERE <scope> AND bucket < :since",
                        true
                ));
            }
            case SEGMENTATION_FINDINGS -> {
                tables.add(new DataTableInformation(
                        "segmentation_findings",
                        "SELECT COUNT(*) FROM segmentation_findings WHERE <scope>",
                        "DELETE FROM segmentation_findings WHERE <scope> AND last_seen < :since",
                        true
                ));
            }
            case TIMELINE_EVENTS_DOT11 -> {
                tables.add(new DataTableInformation(
                        "dot11_timeline_events",
                        "SELECT COUNT(*) FROM dot11_timeline_events e WHERE (e.organization_id, e.tenant_id) IN (SELECT t.organization_id, t.tenant_id FROM taps t WHERE t.uuid IN (<taps>))",
                        "DELETE FROM dot11_timeline_events WHERE (organization_id, tenant_id) IN (SELECT t.organization_id, t.tenant_id FROM taps t WHERE t.uuid IN (<taps>)) AND timestamp < :since"
                ));
            }
        }

        return tables;
    }

    @Override
    public DateTime getDatabaseClock() {
        Timestamp now = withHandle(handle ->
                handle.createQuery("SELECT NOW()")
                        .mapTo(Timestamp.class)
                        .one()
        );

        return new DateTime(now);
    }

    public void registerMetrics(MetricRegistry registry) {
        dataSource.setMetricsTrackerFactory((poolName, poolStats) ->
                new PoolMetricsTracker(poolName, poolStats, registry));
    }

    public void shutdown() {
        if (dataSource != null && !dataSource.isClosed()) {
            LOG.info("Closing database connection pool.");
            dataSource.close();
        }
    }

    public <R, X extends Exception> R withHandle(HandleCallback<R, X> callback) throws X {
        return jdbi.withHandle(callback);
    }

    public <R, X extends Exception> R inTransaction(HandleCallback<R, X> callback) throws X {
        return jdbi.inTransaction(callback);
    }

    public <X extends Exception> void useHandle(final HandleConsumer<X> callback) throws X {
        jdbi.useHandle(callback);
    }

    public <X extends Exception> void useTransaction(final HandleConsumer<X> callback) throws X {
        jdbi.useTransaction(callback);
    }

    private void routeLiquibaseLogging(Liquibase liquibase) {
        try {
            liquibase.setShowSummaryOutput(UpdateSummaryOutputEnum.LOG);
            Scope.enter(Map.of(Scope.Attr.ui.name(), new NullUIService()));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static class NullUIService extends LoggerUIService {
        @Override
        public void sendMessage(String message) {
            LOG.info(message);
        }

        @Override
        public void sendErrorMessage(String message, Throwable exception) {
            LOG.error(message, exception);
        }
    }


}
