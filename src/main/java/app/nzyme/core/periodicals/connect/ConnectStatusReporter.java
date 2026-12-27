package app.nzyme.core.periodicals.connect;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.connect.*;
import app.nzyme.core.connect.reports.*;
import app.nzyme.core.distributed.MetricExternalName;
import app.nzyme.core.distributed.Node;
import app.nzyme.core.distributed.NodeInformation;
import app.nzyme.core.monitoring.GaugeEntryAverage;
import app.nzyme.core.monitoring.TimerEntryAverage;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.rest.resources.system.connect.api.ConnectApiStatusResponse;
import app.nzyme.core.security.authentication.db.OrganizationEntry;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.core.taps.Capture;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.db.metrics.BucketSize;
import app.nzyme.core.taps.db.metrics.TapMetricsGaugeAggregation;
import app.nzyme.core.taps.db.metrics.TapMetricsTimerAggregation;
import app.nzyme.core.taps.db.metrics.TapMetricsTimerHistogramAggregation;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.datatype.joda.JodaModule;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.net.HttpHeaders;
import okhttp3.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class ConnectStatusReporter extends Periodical {

    private static final Logger LOG = LogManager.getLogger(ConnectStatusReporter.class);

    private final NzymeNode nzyme;
    private final OkHttpClient httpClient;
    private final ObjectMapper om;

    public ConnectStatusReporter(NzymeNode nzyme) {
        this.nzyme = nzyme;
        nzyme.getConnect().reporterScheduled();

        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build();


        this.om = JsonMapper.builder()
                .addModule(new JodaModule())
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    @Override
    protected void execute() {
        if (!nzyme.getConnect().isEnabled()) {
            LOG.debug("Not running Connect status reporter. Connect is disabled.");
            nzyme.getConnect().reporterRunsDisabled();
            return;
        }

        nzyme.getConnect().reporterRuns();

        LOG.debug("Running Connect status reporter.");

        sendStatusReport();
        sendMetricsReport();
    }

    private void sendStatusReport() {
        ConnectService connect = nzyme.getConnect();
        String apiKeyFingerprint = null;

        try {
            String apiKey = connect.getApiKey();
            apiKeyFingerprint = ConnectService.apiKeyFingerprint(apiKey);

            NodeInformation.Info ni = new NodeInformation().collect();

            ConnectStatusReport report = ConnectStatusReport.create(
                    nzyme.getVersion().getShortVersionString(),
                    nzyme.getNodeInformation().id().toString(),
                    nzyme.getNodeInformation().name(),
                    DateTime.now(),
                    getSystemProperty("java.vendor"),
                    getSystemProperty("java.version"),
                    getSystemProperty("os.name"),
                    getSystemProperty("os.arch"),
                    getSystemProperty("os.version"),
                    buildHealthIndicatorsReport(),
                    buildThroughputReport(),
                    buildTapsReport(),
                    buildLogCountReport(),
                    ni.cpuSystemLoad(),
                    (ni.memoryUsed()*100.0)/ni.memoryTotal(),
                    (ni.heapUsed()*100.0)/ni.heapTotal()
            );

            byte[] requestBody = om.writeValueAsBytes(report);

            HttpUrl url = HttpUrl.get(nzyme.getConnect().getApiUri())
                    .newBuilder()
                    .addPathSegment("status")
                    .addPathSegment("report")
                    .build();

            Request request = new Request.Builder()
                    .post(RequestBody.create(requestBody))
                    .url(url)
                    .addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .addHeader("Content-Type", "application/json")
                    .addHeader(HttpHeaders.USER_AGENT, "nzyme-node")
                    .build();

            try (Response response = httpClient.newCall(request).execute();
                 ResponseBody responseBody = response.body()) {
                if (response.code() != 201) {
                    LOG.error("Could not report node status to Connect. Expected HTTP <201> but " +
                            "received HTTP <{}>.", response.code());
                    connect.reportFailed(apiKeyFingerprint, response.code() == 401
                            ? ConnectService.Reason.API_KEY_REJECTED : ConnectService.Reason.UNEXPECTED_RESPONSE);
                } else {
                    ConnectApiStatusResponse responseData = om.readValue(
                            responseBody.bytes(), ConnectApiStatusResponse.class
                    );

                    if (responseData == null) {
                        LOG.error("Connect answered the status report without the provided data.");
                        connect.reportFailed(apiKeyFingerprint, ConnectService.Reason.UNEXPECTED_RESPONSE);
                    } else {
                        LOG.debug("Successfully submitted Connect status report.");
                        connect.reportSucceeded(apiKeyFingerprint, responseData.providedData());
                    }
                }
            } catch (JacksonException e) {
                LOG.error("Could not read response to Connect status report.", e);
                connect.reportFailed(apiKeyFingerprint, ConnectService.Reason.UNEXPECTED_RESPONSE);
            } catch (IOException e) {
                LOG.error("Could not reach Connect to submit status report.", e);
                connect.reportFailed(apiKeyFingerprint, ConnectService.Reason.UNREACHABLE);
            }
        } catch (Exception e) {
            LOG.error("Could not submit status report to Connect.", e);

            // Without a readable API key nothing is recorded, and the status turns to an error on its own.
            if (apiKeyFingerprint != null) {
                connect.reportFailed(apiKeyFingerprint, ConnectService.Reason.NOT_REPORTING);
            }
        }
    }

    // TODO we are currently pulling some metrics twice: Once for node status and then again for metrics.

    private void sendMetricsReport() {
        try {
            DateTime cutoff = DateTime.now().minusMinutes(1);

            Map<UUID, ConnectNodeMetricsReport> nodes = Maps.newHashMap();
            Map<UUID, ConnectTapMetricsReport> taps = Maps.newHashMap();

            // Node metrics. We report each node, not just ourselves.
            for (Node node : nzyme.getNodeManager().getNodes()) {
                Map<String, Double> gauges = Maps.newHashMap();
                Map<String, ConnectNodeTimerReport> timers = Maps.newHashMap();

                for (GaugeEntryAverage g : nzyme.getNodeManager().findAverageGaugeValuesOfNode(node.uuid(), cutoff)) {
                    gauges.put(g.name(), g.value());
                }

                for (TimerEntryAverage t : nzyme.getNodeManager().findAverageTimerValuesOfNode(node.uuid(), cutoff)) {
                    timers.put(t.name(), ConnectNodeTimerReport.create(
                            t.max(), t.min(), t.mean(), t.p99(), t.stddev(), t.counter()
                    ));
                }

                nodes.put(node.uuid(), ConnectNodeMetricsReport.create(gauges, timers));
            }

            // Tap metrics.
            for (Tap tap : nzyme.getTapManager().findAllTapsOfAllUsers()) {
                Map<String, Double> gauges = Maps.newHashMap();
                Map<String, ConnectTapTimerReport> timers = Maps.newHashMap();

                for (TapMetricsGaugeAggregation g : nzyme.getTapManager()
                        .findAverageGaugeValuesOfTap(tap.uuid(), cutoff)) {
                    gauges.put(g.name(), g.value());
                }

                for (TapMetricsTimerAggregation t : nzyme.getTapManager()
                        .findAverageTimerValuesOfTap(tap.uuid(), cutoff)) {
                    timers.put(t.name(), ConnectTapTimerReport.create(t.mean(), t.p99()));
                }

                taps.put(tap.uuid(), ConnectTapMetricsReport.create(gauges, timers));
            }

            byte[] requestBody = om.writeValueAsBytes(ConnectMetricsReport.create(nodes, taps));

            HttpUrl url = HttpUrl.get(nzyme.getConnect().getApiUri())
                    .newBuilder()
                    .addPathSegment("metrics")
                    .addPathSegment("report")
                    .build();

            Request request = new Request.Builder()
                    .post(RequestBody.create(requestBody))
                    .url(url)
                    .addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + nzyme.getConnect().getApiKey())
                    .addHeader("Content-Type", "application/json")
                    .addHeader(HttpHeaders.USER_AGENT, "nzyme-node")
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (response.code() == 201) {
                    LOG.debug("Successfully submitted Connect metrics report.");
                } else {
                    LOG.error("Could not report metrics to Connect. Expected HTTP <201> but " +
                            "received HTTP <{}>.", response.code());
                }
            }

        } catch (Exception e) {
            LOG.error("Could not submit metrics report to Connect.", e);
        }
    }

    private String getSystemProperty(String key) {
        try {
            String prop = System.getProperty(key);
            if (prop == null || prop.isBlank()) {
                return "UNKNOWN";
            } else {
                return prop;
            }
        } catch(Exception e) {
            return "UNKNOWN";
        }
    }

    private List<ConnectHealthIndicatorReport> buildHealthIndicatorsReport() {
        List<IndicatorStatus> indicatorStatus = nzyme.getHealthMonitor().getIndicatorStatus();

        List<ConnectHealthIndicatorReport> report = Lists.newArrayList();
        for (IndicatorStatus status : indicatorStatus) {
            report.add(ConnectHealthIndicatorReport.create(
                    status.indicatorName(),
                    status.indicatorId(),
                    status.lastChecked(),
                    status.resultLevel().toString().toUpperCase(),
                    status.active()
            ));
        }

        return report;
    }

    private List<ConnectThroughputReport> buildThroughputReport() {
        Optional<Map<DateTime, TapMetricsTimerHistogramAggregation>> histo = nzyme.getTapManager().findMetricsGaugeHistogram(
                null,
                "system.captures.throughput_bit_sec",
                1,
                BucketSize.MINUTE
        );

        List<ConnectThroughputReport> report = Lists.newArrayList();
        if (histo.isEmpty()) {
            return report;
        } else {
            for (TapMetricsTimerHistogramAggregation e : histo.get().values()) {
                report.add(ConnectThroughputReport.create(
                        e.bucket(),
                        e.average(),
                        e.maximum(),
                        e.minimum()
                ));
            }
        }

        return report;
    }

    private List<ConnectTapStatusReport> buildTapsReport() {
        List<ConnectTapStatusReport> taps = Lists.newArrayList();

        nzyme.getDatabase().useHandle(handle -> {
            for (Tap tap : nzyme.getTapManager().findAllTapsOfAllUsers()) {
                double memoryUsed = tap.memoryUsed() == null ? 0 : tap.memoryUsed();
                double memoryTotal = tap.memoryTotal() == null ? 0 : tap.memoryTotal();

                Optional<OrganizationEntry> org = nzyme.getAuthenticationService().findOrganization(tap.organizationId());
                Optional<TenantEntry> tenant = nzyme.getAuthenticationService().findTenant(tap.tenantId());

                // The org and tenant should always exist, but just to make sure.
                String organizationName = org.isPresent() ? org.get().name() : "Unknown Organization";
                String tenantName = tenant.isPresent() ? tenant.get().name() : "Unknown Tenant";

                long trace = nzyme.getTapManager().findLatestActiveMetricsGaugeValue(
                        tap.uuid(), "logs.counts.trace", handle
                ).orElse(0D).longValue();
                long debug = nzyme.getTapManager().findLatestActiveMetricsGaugeValue(
                        tap.uuid(), "logs.counts.debug", handle
                ).orElse(0D).longValue();
                long info = nzyme.getTapManager().findLatestActiveMetricsGaugeValue(
                        tap.uuid(), "logs.counts.info", handle
                ).orElse(0D).longValue();
                long warn = nzyme.getTapManager().findLatestActiveMetricsGaugeValue(
                        tap.uuid(), "logs.counts.warn", handle
                ).orElse(0D).longValue();
                long error = nzyme.getTapManager().findLatestActiveMetricsGaugeValue(
                        tap.uuid(), "logs.counts.error", handle
                ).orElse(0D).longValue();

                // Captures.
                List<ConnectTapCaptureReport> captures = Lists.newArrayList();
                for (Capture capture : nzyme.getTapManager()
                        .findCapturesOfTap(tap.uuid(), DateTime.now().minusHours(24))) {
                    captures.add(ConnectTapCaptureReport.create(
                            capture.interfaceName(),
                            capture.captureType(),
                            capture.isRunning(),
                            capture.cycleTime(),
                            capture.updatedAt()
                    ));
                }

                taps.add(ConnectTapStatusReport.create(
                        tap.version(),
                        tap.uuid().toString(),
                        tap.name(),
                        tap.processedBytes() == null ? null : tap.processedBytes().average(),
                        tap.clock(),
                        tap.remoteAddress(),
                        tap.cpuLoad() == null ? null : tap.cpuLoad(),
                        (memoryUsed == 0 && memoryTotal == 0) ? null : (memoryUsed*100.0)/memoryTotal,
                        organizationName,
                        tenantName,
                        ConnectTapLogCountReport.create(trace, debug, info, warn, error),
                        captures,
                        tap.rpi(),
                        tap.rpiTemperature(),
                        ConnectTapContainerReport.fromTapContainer(tap.container()),
                        tap.configuration(),
                        tap.lastReport()
                ));
            }
        });

        return taps;
    }

    private ConnectNodeLogCountReport buildLogCountReport() {
        UUID nodeId = nzyme.getNodeManager().getLocalNodeId();

        return nzyme.getDatabase().withHandle(handle -> {
            long trace = nzyme.getNodeManager().findLatestActiveMetricsGaugeValue(
                    nodeId, MetricExternalName.LOG_COUNTS_TRACE.database_label, handle
            ).orElse(0D).longValue();
            long debug = nzyme.getNodeManager().findLatestActiveMetricsGaugeValue(
                    nodeId, MetricExternalName.LOG_COUNTS_DEBUG.database_label, handle
            ).orElse(0D).longValue();
            long info = nzyme.getNodeManager().findLatestActiveMetricsGaugeValue(
                    nodeId, MetricExternalName.LOG_COUNTS_INFO.database_label, handle
            ).orElse(0D).longValue();
            long warn = nzyme.getNodeManager().findLatestActiveMetricsGaugeValue(
                    nodeId, MetricExternalName.LOG_COUNTS_WARN.database_label, handle
            ).orElse(0D).longValue();
            long error = nzyme.getNodeManager().findLatestActiveMetricsGaugeValue(
                    nodeId, MetricExternalName.LOG_COUNTS_ERROR.database_label, handle
            ).orElse(0D).longValue();
            long fatal = nzyme.getNodeManager().findLatestActiveMetricsGaugeValue(
                    nodeId, MetricExternalName.LOG_COUNTS_FATAL.database_label, handle
            ).orElse(0D).longValue();

            return ConnectNodeLogCountReport.create(trace, debug, info, warn, error, fatal);
        });
    }

    @Override
    public String getName() {
        return "ConnectStatusReporter";
    }

}
