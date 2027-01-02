package app.nzyme.core.rest.server;

import app.nzyme.core.rest.NodeHeaderAddOn;
import app.nzyme.core.rest.NodeHeaderFilter;
import app.nzyme.core.rest.StoredTextModule;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.crypto.tls.KeyStoreBootstrapResult;
import app.nzyme.core.crypto.tls.TLSKeyAndCertificate;
import app.nzyme.core.crypto.tls.TLSUtils;
import app.nzyme.core.security.NodeFilePermissions;
import app.nzyme.core.rest.CORSFilter;
import app.nzyme.core.rest.NzymeExceptionMapper;
import app.nzyme.core.rest.NzymeLeaderInjectionBinder;
import app.nzyme.core.rest.authentication.*;
import app.nzyme.core.rest.interceptors.TapTableSizeInterceptor;
import app.nzyme.core.rest.parameters.types.InetAddressParamConverterProvider;
import app.nzyme.core.rest.resources.*;
import app.nzyme.core.rest.resources.alerts.AlertsResource;
import app.nzyme.core.rest.resources.briefing.BriefingResource;
import app.nzyme.core.rest.resources.search.SearchResource;
import app.nzyme.core.rest.resources.assets.WebInterfaceAssetsResource;
import app.nzyme.core.rest.resources.bluetooth.BluetoothDevicesResource;
import app.nzyme.core.rest.resources.context.AssetContextResource;
import app.nzyme.core.rest.resources.context.NetworkContextResource;
import app.nzyme.core.rest.resources.dashboards.DashboardsResource;
import app.nzyme.core.rest.resources.dashboards.DisplayResource;
import app.nzyme.core.rest.resources.dot11.*;
import app.nzyme.core.rest.resources.dot11.BanditDetectionsResource;
import app.nzyme.core.rest.resources.dot11.BanditExclusionsResource;
import app.nzyme.core.rest.resources.dot11.BanditsResource;
import app.nzyme.core.rest.resources.dot11.Dot11ClientsResource;
import app.nzyme.core.rest.resources.dot11.Dot11MonitoredNetworksResource;
import app.nzyme.core.rest.resources.dot11.Dot11NetworksResource;
import app.nzyme.core.rest.resources.ethernet.*;
import app.nzyme.core.rest.resources.locations.LocationsResource;
import app.nzyme.core.rest.resources.monitors.ConnectMonitorsResource;
import app.nzyme.core.rest.resources.monitors.MonitorExclusionsResource;
import app.nzyme.core.rest.resources.monitors.MonitorsResource;
import app.nzyme.core.rest.resources.system.authentication.AuthenticationResource;
import app.nzyme.core.rest.resources.system.authentication.mgmt.InitialUserResource;
import app.nzyme.core.rest.resources.system.authentication.mgmt.OrganizationsResource;
import app.nzyme.core.rest.resources.monitoring.MonitoringResource;
import app.nzyme.core.rest.resources.monitoring.PrometheusResource;
import app.nzyme.core.rest.resources.system.*;
import app.nzyme.core.rest.resources.system.cluster.MessageBusResource;
import app.nzyme.core.rest.resources.system.cluster.NodesResource;
import app.nzyme.core.rest.resources.system.cluster.TasksQueueResource;
import app.nzyme.core.rest.resources.system.connect.ConnectResource;
import app.nzyme.core.rest.resources.system.integrations.SmtpIntegrationResource;
import app.nzyme.core.rest.resources.taps.StatusResource;
import app.nzyme.core.rest.resources.taps.TablesResource;
import app.nzyme.core.rest.resources.taps.TapsResource;
import app.nzyme.core.rest.resources.docs.ApiDocsResource;
import app.nzyme.core.rest.resources.timelines.TimelinesResource;
import app.nzyme.core.rest.resources.uav.UavResource;
import app.nzyme.core.rest.resources.user.UserProfileResource;
import app.nzyme.plugin.distributed.messaging.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.glassfish.grizzly.http.CompressionConfig;
import org.glassfish.grizzly.http.server.HttpServer;
import org.glassfish.grizzly.ssl.SSLContextConfigurator;
import org.glassfish.grizzly.ssl.SSLEngineConfigurator;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.media.multipart.MultiPartFeature;
import org.glassfish.jersey.message.DeflateEncoder;
import org.glassfish.jersey.message.GZipEncoder;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.filter.EncodingFilter;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.datatype.joda.JodaModule;
import tools.jackson.datatype.jsr310.JavaTimeModule;
import tools.jackson.jakarta.rs.json.JacksonJsonProvider;

import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class NzymeHttpServer {

    public static final int DEFAULT_MAX_POST_SIZE = 52428800;

    private static final int SMALLEST_MAX_POST_SIZE = 5242880;

    public static int maxPostSize(NzymeNode nzyme) {
        return Math.max(SMALLEST_MAX_POST_SIZE, nzyme.getConfiguration().httpMaxPostSize().orElse(DEFAULT_MAX_POST_SIZE));
    }

    private static final Logger LOG = LogManager.getLogger(NzymeHttpServer.class);

    private final NzymeNode nzyme;
    private final List<Object> pluginRestResources;

    private HttpServer server;
    private TLSKeyAndCertificate certificateInUse;

    public NzymeHttpServer(NzymeNode nzyme, List<Object> pluginRestResources) {
        this.nzyme = nzyme;
        this.pluginRestResources = pluginRestResources;

        // Register message handler for requested server restarts.
        nzyme.getMessageBus().onMessageReceived(MessageType.CHECK_RESTART_HTTP_SERVER, new MessageHandler() {
            @Override
            public MessageProcessingResult handle(ReceivedMessage message) {
                LOG.info("Received request to check for a potential restart of HTTP server. Current certificate: [{}]",
                        getCertificateInUse().signature());
                try {
                    Optional<TLSKeyAndCertificate> onDisk = nzyme.getCrypto().loadTLSCertificateFromDisk();
                    if (onDisk.isPresent() && !onDisk.get().signature().equals(getCertificateInUse().signature())) {
                        Optional<String> refusal = TLSUtils.findReloadRefusal(
                                onDisk.get(), new NodeFilePermissions(nzyme.getConfiguration())
                        );

                        if (refusal.isPresent()) {
                            LOG.warn("Not loading the TLS certificate on disk [{}]. Keeping the certificate in use. {}",
                                    onDisk.get().signature(), refusal.get());
                            return MessageProcessingResult.SUCCESS;
                        }
                    }

                    /*
                     * Run the whole cert bootstrap and compare against cert currently in use to determine if there is
                     * a new cert. If there is a new cert, restart the server with that cert.
                     */
                    KeyStoreBootstrapResult keyStore = nzyme.getCrypto().bootstrapTLSKeyStore(onDisk);
                    LOG.info("TLS bootstrap certificate decision: [{}]", keyStore.loadedCertificate().signature());
                    if (!keyStore.loadedCertificate().signature().equals(getCertificateInUse().signature())) {
                        LOG.info("Restarting HTTP server to load new TLS certificate.");
                        reloadHttpServer(0, TimeUnit.SECONDS, keyStore);
                    } else {
                        LOG.info("No restart of HTTP server required: Certificate did not change.");
                    }

                    return MessageProcessingResult.SUCCESS;
                } catch(Exception e) {
                    LOG.error("Could not handle requested HTTP server restart.", e);
                    return MessageProcessingResult.FAILURE;
                }
            }

            @Override
            public String getName() {
                return "Check for required HTTP server restart after TLS configuration change.";
            }
        });
    }

    public void initialize() {
        initialize(nzyme.getCrypto().bootstrapTLSKeyStore());
    }

    private void initialize(KeyStoreBootstrapResult keyStore) {
        JsonMapper om = JsonMapper.builder()
                .addModule(new JodaModule())
                .addModule(new JavaTimeModule())
                .addModule(new StoredTextModule())
                .disable(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();

        ResourceConfig resourceConfig = new ResourceConfig();
        resourceConfig.property("jersey.config.server.wadl.disableWadl", "true");
        resourceConfig.register(new PreMFAAuthenticationFilter(nzyme));
        resourceConfig.register(new RESTAuthenticationFilter(nzyme));
        resourceConfig.register(new AssetTagFilterGuard(nzyme));
        resourceConfig.register(new TapAuthenticationFilter(nzyme));
        resourceConfig.register(new DisplayAuthenticationFilter(nzyme));
        resourceConfig.register(new PrometheusBasicAuthFilter(nzyme));
        resourceConfig.register(new CORSFilter());
        resourceConfig.register(new NodeHeaderFilter());
        resourceConfig.register(new NzymeLeaderInjectionBinder(nzyme));
        resourceConfig.register(new JacksonJsonProvider(om));
        resourceConfig.register(new NzymeExceptionMapper());
        resourceConfig.register(new TapTableSizeInterceptor(nzyme));
        resourceConfig.register(MultiPartFeature.class);
        resourceConfig.register(InetAddressParamConverterProvider.class);

        // Register REST API resources.
        resourceConfig.register(AuthenticationResource.class);
        resourceConfig.register(PingResource.class);
        resourceConfig.register(SystemResource.class);
        resourceConfig.register(StatusResource.class);
        resourceConfig.register(TablesResource.class);
        resourceConfig.register(TapsResource.class);
        resourceConfig.register(ApiDocsResource.class);
        resourceConfig.register(DNSResource.class);
        resourceConfig.register(PluginResource.class);
        resourceConfig.register(PrometheusResource.class);
        resourceConfig.register(CryptoResource.class);
        resourceConfig.register(MonitoringResource.class);
        resourceConfig.register(NodesResource.class);
        resourceConfig.register(HealthResource.class);
        resourceConfig.register(RegistryResource.class);
        resourceConfig.register(MessageBusResource.class);
        resourceConfig.register(TasksQueueResource.class);
        resourceConfig.register(OrganizationsResource.class);
        resourceConfig.register(InitialUserResource.class);
        resourceConfig.register(UserProfileResource.class);
        resourceConfig.register(EventsResource.class);
        resourceConfig.register(SmtpIntegrationResource.class);
        resourceConfig.register(EventActionsResource.class);
        resourceConfig.register(Dot11NetworksResource.class);
        resourceConfig.register(DatabaseResource.class);
        resourceConfig.register(DatabaseMaintenanceResource.class);
        resourceConfig.register(Dot11ClientsResource.class);
        resourceConfig.register(Dot11MonitoredNetworksResource.class);
        resourceConfig.register(AlertsResource.class);
        resourceConfig.register(BriefingResource.class);
        resourceConfig.register(SearchResource.class);
        resourceConfig.register(BanditsResource.class);
        resourceConfig.register(Dot11DeviceDefinitionsResource.class);
        resourceConfig.register(Dot11DeviceExclusionsResource.class);
        resourceConfig.register(BanditDetectionsResource.class);
        resourceConfig.register(BanditExclusionsResource.class);
        resourceConfig.register(Dot11DiscoResource.class);
        resourceConfig.register(Dot11ChannelSwitchesResource.class);
        resourceConfig.register(Dot11DiscoAnomaliesResource.class);
        resourceConfig.register(Dot11AdvertisementAnomaliesResource.class);
        resourceConfig.register(Dot11AdvertisementExclusionsResource.class);
        resourceConfig.register(AssetContextResource.class);
        resourceConfig.register(Dot11LocationsResource.class);
        resourceConfig.register(SocksResource.class);
        resourceConfig.register(VpnResource.class);
        resourceConfig.register(Ipv6TransitionResource.class);
        resourceConfig.register(SSHResource.class);
        resourceConfig.register(VNCResource.class);
        resourceConfig.register(SNMPResource.class);
        resourceConfig.register(RDPResource.class);
        resourceConfig.register(RemoteAccessResource.class);
        resourceConfig.register(TLSResource.class);
        resourceConfig.register(ConnectResource.class);
        resourceConfig.register(BluetoothDevicesResource.class);
        resourceConfig.register(Dot11MonitoredProbeRequestResource.class);
        resourceConfig.register(Dot11MonitoredSSIDsResource.class);
        resourceConfig.register(Dot11HiddenAccessPointsResource.class);
        resourceConfig.register(UavResource.class);
        resourceConfig.register(DHCPResource.class);
        resourceConfig.register(DHCPFingerprintExclusionsResource.class);
        resourceConfig.register(AssetIdentityResource.class);
        resourceConfig.register(AssetIdentityExclusionsResource.class);
        resourceConfig.register(DeviceRecognitionResource.class);
        resourceConfig.register(DeviceRecognitionExclusionsResource.class);
        resourceConfig.register(AssetsResource.class);
        resourceConfig.register(BeaconsResource.class);
        resourceConfig.register(BeaconExclusionsResource.class);
        resourceConfig.register(ReconScansResource.class);
        resourceConfig.register(ReconProbedHostsResource.class);
        resourceConfig.register(ReconExclusionsResource.class);
        resourceConfig.register(SpoofingResource.class);
        resourceConfig.register(SpoofingArpResource.class);
        resourceConfig.register(SpoofingDhcpResource.class);
        resourceConfig.register(SpoofingNameResolutionResource.class);
        resourceConfig.register(SpoofingDnsResource.class);
        resourceConfig.register(SpoofingExclusionsResource.class);
        resourceConfig.register(DnsTunnelsResource.class);
        resourceConfig.register(DnsTunnelExclusionsResource.class);
        resourceConfig.register(SegmentationResource.class);
        resourceConfig.register(AssetTagsResource.class);
        resourceConfig.register(IcmpResource.class);
        resourceConfig.register(L4Resource.class);
        resourceConfig.register(TopologyResource.class);
        resourceConfig.register(ArpResource.class);
        resourceConfig.register(NdpResource.class);
        resourceConfig.register(TimeResource.class);
        resourceConfig.register(MonitorsResource.class);
        resourceConfig.register(ConnectMonitorsResource.class);
        resourceConfig.register(MonitorExclusionsResource.class);
        resourceConfig.register(TimelinesResource.class);
        resourceConfig.register(LocationsResource.class);
        resourceConfig.register(RTSPResource.class);
        resourceConfig.register(NATResource.class);
        resourceConfig.register(PortalIntegrityResource.class);
        resourceConfig.register(WebRTCResource.class);
        resourceConfig.register(IPAddressesResource.class);
        resourceConfig.register(NetworkContextResource.class);
        resourceConfig.register(DashboardsResource.class);
        resourceConfig.register(DisplayResource.class);

        // Plugin-supplied REST resources.
        for (Object resource : pluginRestResources) {
            try {
                resourceConfig.register(resource);
                LOG.info("Loaded plugin REST resource [{}].", resource.getClass().getCanonicalName());
            } catch(Exception e) {
                LOG.error("Could not register plugin REST resource [{}].", resource.getClass().getCanonicalName(), e);
            }
        }

        // Enable GZIP.
        resourceConfig.registerClasses(EncodingFilter.class, GZipEncoder.class, DeflateEncoder.class);

        // Register web interface asset resources.
        resourceConfig.register(WebInterfaceAssetsResource.class);

        try {
            final SSLContextConfigurator sslContextConfigurator = new SSLContextConfigurator();
            sslContextConfigurator.setKeyStorePass("".toCharArray());
            sslContextConfigurator.setKeyStoreBytes(keyStore.keystoreBytes());
            final SSLContext sslContext = sslContextConfigurator.createSSLContext(true);
            SSLEngineConfigurator sslEngineConfigurator = new SSLEngineConfigurator(sslContext, false, false, false);

            server = GrizzlyHttpServerFactory.createHttpServer(
                    nzyme.getConfiguration().restListenUri(),
                    resourceConfig,
                    true,
                    sslEngineConfigurator,
                    false
            );

            this.certificateInUse = keyStore.loadedCertificate();

            LOG.info("Loaded TLS certificate: [{}/{}]",
                    certificateInUse.sourceType(), certificateInUse.signature());
        } catch(Exception e) {
            throw new RuntimeException("Could not start web server.", e);
        }

        CompressionConfig compressionConfig = server.getListener("grizzly").getCompressionConfig();
        compressionConfig.setCompressionMode(CompressionConfig.CompressionMode.ON);
        compressionConfig.setCompressionMinSize(1);
        compressionConfig.setCompressibleMimeTypes();

        server.getListener("grizzly").registerAddOn(new NodeHeaderAddOn());

        // Max POST size. This is important for tap reports. A too low value will lead to HTTP 413 Payload Too Large.
        int maxPostSize = maxPostSize(nzyme);
        server.getServerConfiguration().setMaxPostSize(maxPostSize);
        LOG.info("Configuring web server with a max POST size of <{} byte>.", maxPostSize);

        // Start server.
        try {
            server.start();
        } catch (IOException e) {
            throw new RuntimeException("Could not start REST API.", e);
        }

        LOG.info("Started web interface and REST API at [{}]. Access it at: [{}]",
                nzyme.getConfiguration().restListenUri(),
                nzyme.getConfiguration().httpExternalUri());
    }

    public TLSKeyAndCertificate getCertificateInUse() {
        return certificateInUse;
    }

    private void reloadHttpServer(int gracePeriod, TimeUnit tu, KeyStoreBootstrapResult keyStore) {
        Executors.newSingleThreadExecutor().submit(() -> {
            LOG.info("Restarting HTTP server.");
            server.shutdown(gracePeriod, tu);
            initialize(keyStore);
        });
    }

    public void shutdownNow() {
        server.shutdownNow();
    }

}
