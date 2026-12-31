package app.nzyme.core.dot11.bandits;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.dot11.fingerprints.FingerprintParameters;
import app.nzyme.core.dot11.fingerprints.FingerprintResolution;
import app.nzyme.core.dot11.fingerprints.Fingerprints;
import app.nzyme.core.rest.resources.taps.reports.tables.dot11.Dot11BSSIDReport;
import app.nzyme.core.rest.resources.taps.reports.tables.dot11.Dot11BSSIDSenderReport;
import app.nzyme.plugin.Subsystem;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.intake.StorageErrors;
import app.nzyme.core.util.Tools;
import com.codahale.metrics.Timer;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class BanditScan {

    private static final Logger LOG = LogManager.getLogger(BanditScan.class);

    public static final int MAX_DETECTIONS_PER_REPORT = 500;
    private static final int MAX_MATCHES_PER_REPORT = 5000;
    private static final long MAX_SENDER_AGE_MS = 100L * 365 * 24 * 60 * 60 * 1000;

    static final long MAX_MATCHING_MS_PER_REPORT = 5000;
    static final long LONG_MATCHING_MS = 250;

    // In bytes: a device ID is part of two indexes, and a character can take four bytes.
    public static final int MAX_DEVICE_ID_LENGTH = 128;

    public static final String TAP_DETECTION_PWNAGOTCHI = "pwnagotchi";

    private final NzymeNode nzyme;
    private final Bandits bandits;
    private final Tap tap;
    private Bandits.TenantState state;
    @Nullable
    private final BanditMatcher connect;
    private final Timer timer;

    public record Device(@Nullable String id,
                         @Nullable String name,
                         Map<String, String> details,
                         @Nullable Integer signalStrength) { }

    private record Reported(String bssid,
                            @Nullable Dot11BSSIDReport report,
                            @Nullable Map<String, Map<String, String>> fingerprintParameters,
                            List<Device> pwnagotchis) { }

    private final List<Reported> reported = new ArrayList<>();
    private final List<BanditDetections.New> detected = new ArrayList<>();
    private final Map<String, DeviceRecognitions.New> recognized = new LinkedHashMap<>();
    private final Set<Long> matchedExclusions = new LinkedHashSet<>();
    private final Set<Long> matchedRecognitionExclusions = new LinkedHashSet<>();
    private final Map<String, List<Dot11BSSIDSenderReport>> sendersOfBssids = new HashMap<>();
    private List<BanditDetections.ReportedSender> senders = List.of();
    private long matchingNanos = 0;
    private int notCompared = 0;
    private boolean stoppedForOthers = false;
    private boolean recognitionsLeftOut = false;
    @Nullable
    private BanditDetections.Recorded recorded = null;

    BanditScan(NzymeNode nzyme,
               Bandits bandits,
               Tap tap,
               Bandits.TenantState state,
               @Nullable BanditMatcher connect,
               Timer timer) {
        this.nzyme = nzyme;
        this.bandits = bandits;
        this.tap = tap;
        this.state = state;
        this.connect = connect;
        this.timer = timer;
    }

    public boolean isActive() {
        return (connect != null && !connect.isEmpty()) || (detecting() && !state.custom().isEmpty());
    }

    private boolean detecting() {
        return state.configuration().detectionEnabled();
    }

    public void observe(String bssid,
                        @Nullable Dot11BSSIDReport report,
                        @Nullable Map<String, Map<String, String>> fingerprintParameters,
                        @Nullable List<Device> pwnagotchis) {
        if (isActive() && Tools.isValidMacAddress(bssid)) {
            reported.add(new Reported(bssid.toUpperCase(), report, fingerprintParameters,
                    pwnagotchis == null ? List.of() : pwnagotchis));
        }
    }

    private void compare() {
        reported.sort(Comparator.comparing(Reported::bssid));

        String resumeAfter = bandits.resumeAfter(tap);
        int first = 0;
        if (resumeAfter != null) {
            while (first < reported.size() && reported.get(first).bssid().compareTo(resumeAfter) <= 0) {
                first++;
            }
            if (first == reported.size()) {
                first = 0;
            }
        }

        String last = null;
        String lastRecognized = null;
        boolean passedOver = false;
        boolean longRunning = false;
        try {
            for (int i = 0; i < reported.size(); i++) {
                long left = bandits.matchingBudgetMs() * 1_000_000 - matchingNanos;
                if (left <= 0) {
                    notCompared = reported.size() - i;
                    break;
                }
                if (detected.size() >= MAX_MATCHES_PER_REPORT) {
                    passedOver = true;
                    break;
                }

                // The comparison runs in the transaction of the report and holds its connection. Only some of the
                // reports of a node may do that for long at the same time, or the others find none.
                if (!longRunning && matchingNanos > LONG_MATCHING_MS * 1_000_000) {
                    if (!bandits.longMatching().tryAcquire()) {
                        notCompared = reported.size() - i;
                        stoppedForOthers = true;
                        break;
                    }
                    longRunning = true;
                }

                Reported bssid = reported.get((first + i) % reported.size());

                long started = System.nanoTime();
                try {
                    match(bssid.bssid(), bssid.report(), bssid.fingerprintParameters(), bssid.pwnagotchis(),
                            started + left);
                } catch (BanditMatcher.OutOfTimeException e) {
                    notCompared = reported.size() - i;
                    matchingNanos += System.nanoTime() - started;
                    // It comes first in the next report. One that takes all the time there is by itself is
                    // passed over.
                    if (i == 0) {
                        last = bssid.bssid();
                    }
                    break;
                } catch (Exception e) {
                    StorageErrors.rethrowIfFromDatabase(e);
                    LOG.error("Could not compare BSSID [{}] that tap [{}] reported with the WiFi device definitions. "
                            + "Skipping it.", bssid.bssid(), tap.uuid(), e);
                }
                matchingNanos += System.nanoTime() - started;
                last = bssid.bssid();
                if (!recognitionsLeftOut) {
                    lastRecognized = last;
                }
            }
        } finally {
            if (longRunning) {
                bandits.longMatching().release();
            }
        }

        // What was compared but not recorded as recognized for the limit of a report comes first in the next one,
        // or the same BSSIDs would be left out every time.
        if (recognitionsLeftOut) {
            bandits.resumeAfter(tap, lastRecognized);
        } else {
            bandits.resumeAfter(tap, notCompared > 0 || passedOver ? last : null);
        }
    }

    private void match(String bssid,
                       @Nullable Dot11BSSIDReport report,
                       @Nullable Map<String, Map<String, String>> fingerprintParameters,
                       List<Device> pwnagotchis,
                       long deadlineNanos) {
        Set<String> ssids = new LinkedHashSet<>();
        Set<String> high = new LinkedHashSet<>();
        Set<String> medium = new LinkedHashSet<>();
        Set<String> low = new LinkedHashSet<>();
        Integer signalStrength = null;

        if (report != null) {
            for (String name : report.advertisedNetworks().keySet()) {
                String ssid = Tools.sanitizeSSID(name);
                if (!ssid.isEmpty() && ssid.length() <= BanditRules.MAX_STRING_LENGTH) {
                    ssids.add(ssid);
                }
            }

            boolean lowerResolutions = uses(BanditObservable.FINGERPRINT_MEDIUM)
                    || uses(BanditObservable.FINGERPRINT_LOW);
            for (String fingerprint : Fingerprints.reported(report.fingerprints())) {
                high.add(fingerprint);

                Optional<FingerprintParameters> parameters = lowerResolutions
                        ? Fingerprints.reportedParameters(fingerprint, fingerprintParameters) : Optional.empty();
                if (parameters.isPresent()) {
                    medium.add(parameters.get().fingerprint(FingerprintResolution.MEDIUM));
                    low.add(parameters.get().fingerprint(FingerprintResolution.LOW));
                }
            }

            float average = report.signalStrength().average();
            if (average >= -128 && average <= 127) {
                signalStrength = Math.round(average);
            }
        }

        BanditObservation observation = new BanditObservation(
                bssid.toUpperCase(),
                uses(BanditObservable.OUI_VENDOR) ? nzyme.getOuiService().lookup(bssid).orElse(null) : null,
                ssids,
                high,
                medium,
                low,
                pwnagotchis.isEmpty() ? Set.of() : Set.of(TAP_DETECTION_PWNAGOTCHI),
                null,
                null,
                Map.of()
        );

        List<BanditMatcher.Match> matches = new ArrayList<>();
        if (connect != null) {
            boolean connectBandits = detecting() && state.configuration().connectEnabled();
            for (BanditMatcher.Match match : connect.match(observation, deadlineNanos)) {
                Optional<Long> excluded = state.recognitionExclusions()
                        .covering(match.definition().id(), observation.bssid());
                if (excluded.isPresent()) {
                    matchedRecognitionExclusions.add(excluded.get());
                    continue;
                }

                recognize(match, observation);

                if (connectBandits && match.definition().bandit()) {
                    matches.add(match);
                }
            }
        }
        if (detecting()) {
            matches.addAll(state.custom().match(observation, deadlineNanos));
        }

        for (BanditMatcher.Match match : matches) {
            boolean ofDevices = match.evidence().stream()
                    .anyMatch(e -> e.observable().equals(BanditObservable.TAP_DETECTION.key()));

            if (!ofDevices) {
                detect(match, observation, signalStrength);

                if (report != null && report.senders() != null) {
                    sendersOfBssids.put(observation.bssid(), report.senders());
                }

                continue;
            }

            for (Device device : pwnagotchis) {
                detect(match, observation.ofDevice(device.id(), device.name(), device.details()),
                        device.signalStrength() == null ? signalStrength : device.signalStrength());
            }
        }
    }

    private void recognize(BanditMatcher.Match match, BanditObservation observation) {
        if (recognized.size() < DeviceRecognitions.MAX_PER_REPORT) {
            recognized.putIfAbsent(observation.bssid() + "|" + match.definition().id(), new DeviceRecognitions.New(
                    observation.bssid(), match.definition().id(), match.rule().id(), match.evidence()));
        } else {
            recognitionsLeftOut = true;
        }
    }

    private void detect(BanditMatcher.Match match, BanditObservation observation, @Nullable Integer signalStrength) {
        if (detected.size() >= MAX_MATCHES_PER_REPORT || state.disabled().contains(
                Bandits.disabledKey(match.definition().source(), match.definition().id()))) {
            return;
        }

        Optional<BanditExclusions.Exclusion> exclusion = state.exclusions().stream()
                .filter(e -> e.criteria().covers(match.definition(), observation))
                .findFirst();
        if (exclusion.isPresent()) {
            matchedExclusions.add(exclusion.get().id());
            return;
        }

        detected.add(new BanditDetections.New(tap.uuid(), match, observation, signalStrength));
    }

    private boolean uses(BanditObservable observable) {
        return (connect != null && connect.uses(observable)) || (detecting() && state.custom().uses(observable));
    }

    public void store(Handle handle, DateTime at) {
        if (isActive()) {
            if (connect != null) {
                state = bandits.withCurrentRecognitionExclusions(handle, tap, state);
            }

            compare();
            timer.update(matchingNanos, TimeUnit.NANOSECONDS);
        }

        bandits.recognitions().record(handle, tap.uuid(), recognized.values(), at);

        BanditDetections.Recorded result = bandits.detections()
                .record(handle, tap.organizationId(), tap.tenantId(), withinReportLimit(), at);
        bandits.detections().recordDeviceSignals(handle, result.stored(), at);
        senders = bandits.detections().recordSenderSignals(handle, tap.uuid(), sendersOf(result.stored(), at), at);
        recorded = result;
    }

    // The bandits take turns, or forged frames that match one bandit fill the limit of every report.
    private List<BanditDetections.New> withinReportLimit() {
        if (detected.size() <= MAX_DETECTIONS_PER_REPORT) {
            return detected;
        }

        Map<String, List<BanditDetections.New>> perBandit = new LinkedHashMap<>();
        for (BanditDetections.New detection : detected) {
            BanditDefinition bandit = detection.match().definition();
            perBandit.computeIfAbsent(bandit.source() + "|" + bandit.id(), k -> new ArrayList<>()).add(detection);
        }

        for (List<BanditDetections.New> ofBandit : perBandit.values()) {
            ofBandit.sort(Comparator.comparing((BanditDetections.New detection) ->
                    detection.signalStrength() == null ? Integer.MIN_VALUE : detection.signalStrength()).reversed());
        }

        List<BanditDetections.New> selected = new ArrayList<>(MAX_DETECTIONS_PER_REPORT);
        for (int turn = 0; selected.size() < MAX_DETECTIONS_PER_REPORT; turn++) {
            for (List<BanditDetections.New> ofBandit : perBandit.values()) {
                if (turn < ofBandit.size() && selected.size() < MAX_DETECTIONS_PER_REPORT) {
                    selected.add(ofBandit.get(turn));
                }
            }
        }

        return selected;
    }

    private List<BanditDetections.ReportedSender> sendersOf(List<BanditDetections.New> stored, DateTime at) {
        Set<String> bssids = new LinkedHashSet<>();
        for (BanditDetections.New detection : stored) {
            if (detection.observation().deviceId() == null) {
                bssids.add(detection.observation().bssid());
            }
        }

        List<BanditDetections.ReportedSender> senders = new ArrayList<>();
        for (String bssid : bssids) {
            List<Dot11BSSIDSenderReport> reported = sendersOfBssids.getOrDefault(bssid, List.of());
            Map<BanditSenders.Clock, Integer> ofClocks = new EnumMap<>(BanditSenders.Clock.class);
            for (Dot11BSSIDSenderReport sender : reported.subList(0, Math.min(reported.size(),
                    BanditSenders.Clock.values().length * BanditDetections.MAX_SENDERS_PER_BSSID_CLOCK_AND_REPORT))) {
                if (sender == null) {
                    continue;
                }

                BanditSenders.Clock clock = sender.startedAgeMs() != null
                        ? BanditSenders.Clock.RUNNING : BanditSenders.Clock.FIXED;
                if (ofClocks.merge(clock, 1, Integer::sum) > BanditDetections.MAX_SENDERS_PER_BSSID_CLOCK_AND_REPORT
                        || sender.signalStrength() == null
                        || !(sender.signalStrength() >= -128 && sender.signalStrength() <= 127)) {
                    continue;
                }

                BanditSenders.Id id;
                if (clock == BanditSenders.Clock.RUNNING) {
                    if (sender.startedAgeMs() < 0 || sender.startedAgeMs() > MAX_SENDER_AGE_MS) {
                        continue;
                    }

                    id = BanditSenders.Id.running(at.minus(sender.startedAgeMs()));
                } else if (sender.fixedTimestamp() != null) {
                    id = BanditSenders.Id.fixed(sender.fixedTimestamp());
                } else {
                    continue;
                }

                senders.add(new BanditDetections.ReportedSender(bssid, id, Math.round(sender.signalStrength())));
            }
        }

        return senders;
    }

    // Runs once the report is stored. Nothing here may fail the report, it would be sent and stored again.
    public void afterStored(DateTime at) {
        if (notCompared > 0) {
            bandits.matchingStopped(tap, notCompared, stoppedForOthers);
        }

        if (detected.size() > MAX_DETECTIONS_PER_REPORT) {
            bandits.reportLimitReached(tap, detected.size(), MAX_DETECTIONS_PER_REPORT);
        }

        if (recognitionsLeftOut) {
            bandits.recognitionLimitReached(tap);
        }

        for (long exclusion : matchedExclusions) {
            try {
                bandits.exclusions().recordMatch(exclusion, at);
            } catch (Exception e) {
                LOG.error("Could not record match of bandit exclusion [{}].", exclusion, e);
            }
        }

        for (long exclusion : matchedRecognitionExclusions) {
            try {
                bandits.recognitionExclusions().recordMatch(exclusion, at);
            } catch (Exception e) {
                LOG.error("Could not record match of device recognition exclusion [{}].", exclusion, e);
            }
        }

        try {
            bandits.senderNames().seen(tap.organizationId(), tap.tenantId(), senders, at);
        } catch (Exception e) {
            LOG.error("Could not name the senders of a report of tap [{}].", tap.uuid(), e);
        }

        if (recorded == null) {
            return;
        }

        for (BanditDetections.New detection : recorded.stored()) {
            BanditDefinition bandit = detection.match().definition();
            if (alerting(bandit) && bandits.alertDue(tap.uuid() + "|" + bandit.source() + "|" + bandit.id() + "|"
                    + detection.observation().bssid() + "|" + detection.observation().deviceId())) {
                try {
                    raiseAlert(detection);
                } catch (Exception e) {
                    LOG.error("Could not raise alert for bandit [{}].", detection.match().definition().name(), e);
                }
            }
        }

        for (BanditDefinition bandit : recorded.limited()) {
            if (alerting(bandit)
                    && bandits.alertDue(tap.uuid() + "|limit|" + bandit.source() + "|" + bandit.id())) {
                try {
                    raiseLimitAlert(bandit);
                } catch (Exception e) {
                    LOG.error("Could not raise alert for the detection limit of bandit [{}].", bandit.name(), e);
                }
            }
        }
    }

    private boolean alerting(BanditDefinition bandit) {
        return bandit.source() == BanditSource.CONNECT
                ? state.configuration().alertOnConnect() : state.configuration().alertOnCustom();
    }

    private void raiseAlert(BanditDetections.New detection) {
        BanditDefinition bandit = detection.match().definition();
        String bssid = detection.observation().bssid();
        String deviceId = detection.observation().deviceId();
        String deviceName = detection.observation().deviceName();

        Map<String, String> attributes = attributes(bandit);
        attributes.put("bssid", bssid);
        if (deviceId != null) {
            attributes.put("device_id", deviceId);
        }
        if (deviceName != null) {
            attributes.put("device_name", deviceName);
        }
        attributes.put("rule_id", detection.match().rule().id());
        attributes.put("detection_uuid", BanditDetections
                .detectionUuid(tap.organizationId(), tap.tenantId(), bandit, bssid, deviceId).toString());
        detection.match().evidence().stream()
                .filter(e -> e.observable().startsWith("fingerprint"))
                .findFirst()
                .ifPresent(e -> attributes.put("fingerprint", e.observed()));

        nzyme.getDetectionAlertService().raiseAlert(
                tap.organizationId(),
                tap.tenantId(),
                null,
                AlertOrigin.tap(tap.uuid()),
                DetectionType.DOT11_BANDIT_CONTACT,
                Subsystem.DOT11,
                "Bandit \"" + bandit.name() + "\" advertising BSSID \"" + bssid + "\" detected in range."
                        + (deviceId == null ? "" : " It names itself \""
                        + (deviceName == null ? deviceId : deviceName) + "\"."),
                attributes,
                deviceId == null ? Set.of("bandit_source", "bandit_id", "bssid")
                        : Set.of("bandit_source", "bandit_id", "bssid", "device_id")
        );
    }

    private void raiseLimitAlert(BanditDefinition bandit) {
        Map<String, String> attributes = attributes(bandit);
        attributes.put("limit_reached", "true");
        attributes.put("detection_limit", String.valueOf(BanditDetections.MAX_DETECTIONS_PER_BANDIT_AND_TAP));

        nzyme.getDetectionAlertService().raiseAlert(
                tap.organizationId(),
                tap.tenantId(),
                null,
                AlertOrigin.tap(tap.uuid()),
                DetectionType.DOT11_BANDIT_CONTACT,
                Subsystem.DOT11,
                "Bandit \"" + bandit.name() + "\" reached the limit of "
                        + String.format(Locale.US, "%,d", BanditDetections.MAX_DETECTIONS_PER_BANDIT_AND_TAP)
                        + " detections at a tap, all seen within the last hour. New BSSIDs and devices of this "
                        + "bandit are not recorded by it.",
                attributes,
                Set.of("bandit_source", "bandit_id", "limit_reached")
        );
    }

    private Map<String, String> attributes(BanditDefinition bandit) {
        Map<String, String> attributes = new HashMap<>();
        attributes.put("bandit_source", bandit.source().name());
        attributes.put("bandit_id", bandit.id());
        attributes.put("bandit_name", bandit.name());
        if (bandit.description() != null) {
            attributes.put("bandit_description", bandit.description());
        }
        attributes.put("tap_uuid", tap.uuid().toString());
        attributes.put("tap_name", tap.name());

        return attributes;
    }

    public static Optional<Device> pwnagotchi(Map<String, String> reported, @Nullable Long signalStrength) {
        if (reported.get("bssid") == null) {
            return Optional.empty();
        }

        String identity = withinBytes(text(reported.get("identity"), MAX_DEVICE_ID_LENGTH), MAX_DEVICE_ID_LENGTH);
        String name = withinBytes(text(reported.get("name"), MAX_DEVICE_ID_LENGTH), MAX_DEVICE_ID_LENGTH);

        return Optional.of(new Device(
                !identity.isEmpty() ? identity : (name.isEmpty() ? null : name),
                name.isEmpty() ? null : name,
                details(reported),
                // A tap sends -1 for a frame that came without a signal strength.
                signalStrength != null && signalStrength >= -128 && signalStrength < -1
                        ? Integer.valueOf(signalStrength.intValue()) : null
        ));
    }

    static String withinBytes(String text, int maxBytes) {
        while (text.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        }

        return text;
    }

    private static String text(@Nullable String value, int maxLength) {
        String text = value == null ? "" : Tools.sanitizeSSID(value);
        return text.length() > maxLength ? text.substring(0, maxLength) : text;
    }

    private static Map<String, String> details(Map<String, String> reported) {
        Map<String, String> details = new LinkedHashMap<>();
        reported.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .filter(e -> e.getKey() != null && e.getValue() != null && !e.getKey().equals("bssid")
                        && e.getKey().matches("[a-z0-9_]{1,32}"))
                .limit(BanditDetections.MAX_DETAILS)
                .forEach(e -> details.put(e.getKey(), text(e.getValue(), BanditDetections.MAX_DETAIL_LENGTH)));

        return details;
    }

}
