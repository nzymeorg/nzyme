package app.nzyme.core.assets.recognition;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinitions;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.core.util.MetricNames;
import com.codahale.metrics.Timer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

public class DeviceRecognitionThread extends Periodical {

    private static final Logger LOG = LogManager.getLogger(DeviceRecognitionThread.class);

    private static final long BUDGET_MILLIS = 40_000;
    private static final long ALERT_BUDGET_MILLIS = 15_000;
    private static final long HOURS_INTERVAL_MILLIS = 10*60*1000;
    private static final int END_BATCH = 5000;

    private final NzymeNode nzyme;
    private final DeviceRecognition recognition;
    private final RecognitionEvaluator evaluator;
    private final VampireAlerts alerts;

    private final Timer evaluationTimer;
    private final Timer alertTimer;

    private int firstTenant = 0;
    private long hoursRecordedAt = 0;

    public DeviceRecognitionThread(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.recognition = nzyme.getAssetsManager().recognition();
        this.evaluator = new RecognitionEvaluator(nzyme, recognition);
        this.alerts = new VampireAlerts(nzyme, recognition);

        this.evaluationTimer = nzyme.getMetrics().timer(MetricNames.DEVICE_RECOGNITION_EVALUATION_RUN_TIMER);
        this.alertTimer = nzyme.getMetrics().timer(MetricNames.DEVICE_RECOGNITION_VAMPIRE_ALERT_RUN_TIMER);
    }

    @Override
    protected void execute() {
        recognition.runStarted();

        Optional<DeviceDefinitions> catalog = recognition.catalog();
        long applied = recognition.appliedVersion();

        if (catalog.isEmpty()) {
            if (recognition.definitionsWithdrawn() && applied != 0) {
                // Recorded before the first result ends: definitions that return then find everything due.
                if (applied != DeviceRecognition.WITHDRAWN_VERSION) {
                    recognition.setAppliedVersion(DeviceRecognition.WITHDRAWN_VERSION);
                }

                long started = System.currentTimeMillis();
                int ended = END_BATCH;
                while (ended == END_BATCH && System.currentTimeMillis() - started < BUDGET_MILLIS) {
                    ended = evaluator.endAll(END_BATCH);
                }

                if (ended < END_BATCH) {
                    recognition.setAppliedVersion(0);
                }
            }
            return;
        }

        // A node that still holds older definitions than the cluster evaluated with would take results back.
        if (catalog.get().version() < applied) {
            return;
        }

        if (catalog.get().version() > applied) {
            // In this order: no node starts a run with older definitions after the time of the mark.
            recognition.setAppliedVersion(catalog.get().version());
            recognition.markAllDueEverywhere();
        }

        List<TenantEntry> tenants = nzyme.getAuthenticationService().findAllTenantsOfAllOrganizations();
        if (tenants.isEmpty()) {
            return;
        }

        try (Timer.Context ignored = evaluationTimer.time()) {
            long deadline = System.currentTimeMillis() + BUDGET_MILLIS;

            List<TenantEntry> waiting = new ArrayList<>();
            int start = firstTenant % tenants.size();
            for (int i = 0; i < tenants.size(); i++) {
                waiting.add(tenants.get((start + i) % tenants.size()));
            }
            firstTenant = (start + 1) % tenants.size();

            while (!waiting.isEmpty() && System.currentTimeMillis() < deadline) {
                long slice = Math.max(1000, (deadline - System.currentTimeMillis())/waiting.size());

                Iterator<TenantEntry> round = waiting.iterator();
                while (round.hasNext() && System.currentTimeMillis() < deadline) {
                    TenantEntry tenant = round.next();
                    try {
                        RecognitionEvaluator.Outcome outcome = evaluator.runForTenant(tenant.organizationUuid(),
                                tenant.uuid(), catalog.get(), Math.min(deadline, System.currentTimeMillis() + slice));
                        if (!outcome.moreDue()) {
                            round.remove();
                        }
                    } catch (Exception e) {
                        LOG.error("Could not run device recognition for tenant [{}/{}]. Skipping.",
                                tenant.organizationUuid(), tenant.uuid(), e);
                        round.remove();
                    }
                }
            }

            recordHours(tenants);
        }

        try (Timer.Context ignored = alertTimer.time()) {
            long deadline = System.currentTimeMillis() + ALERT_BUDGET_MILLIS;
            for (TenantEntry tenant : tenants) {
                try {
                    alerts.runForTenant(tenant.organizationUuid(), tenant.uuid(), deadline);
                } catch (Exception e) {
                    LOG.error("Could not run vampire alerts for tenant [{}/{}]. Skipping.",
                            tenant.organizationUuid(), tenant.uuid(), e);
                }
            }
        }
    }

    private void recordHours(List<TenantEntry> tenants) {
        if (System.currentTimeMillis() - hoursRecordedAt < HOURS_INTERVAL_MILLIS) {
            return;
        }
        hoursRecordedAt = System.currentTimeMillis();

        for (TenantEntry tenant : tenants) {
            try {
                recognition.vampireFindings().recordHours(tenant.organizationUuid(), tenant.uuid());
            } catch (Exception e) {
                LOG.error("Could not record the hours of vampire findings of tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }
        }
    }

    @Override
    public String getName() {
        return "DeviceRecognitionThread";
    }

}
