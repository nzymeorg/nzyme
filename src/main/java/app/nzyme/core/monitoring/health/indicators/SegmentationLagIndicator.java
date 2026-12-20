package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.ethernet.segmentation.Segmentation;
import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.util.TenantCacheKey;
import com.google.common.collect.Sets;
import org.joda.time.DateTime;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// A tenant that is behind but catching up is expected: a first run reads back in time, and so does the first run
// after a break.
public class SegmentationLagIndicator extends Indicator {

    private static final int BEHIND_AFTER_MINUTES = 20;
    private static final int STUCK_AFTER_MINUTES = 15;

    /*
     * The evaluation works in chunks and takes the tenants in turns, so the lag of a tenant that is catching up
     * goes up between two of its turns. Progress is judged over a time that holds several turns.
     */
    private static final int PROGRESS_MINUTES = 10;

    private record Sample(DateTime at, long lagSeconds) { }

    private final Segmentation segmentation;

    private final DateTime startedAt = DateTime.now();

    private final Map<TenantCacheKey, Deque<Sample>> samples = new ConcurrentHashMap<>();

    public SegmentationLagIndicator(Segmentation segmentation) {
        this.segmentation = segmentation;
    }

    @Override
    protected IndicatorStatus doRun() {
        DateTime now = DateTime.now();
        List<Segmentation.Progress> all = segmentation.progress();

        boolean behind = false;
        boolean unknown = false;
        DateTime lastProgress = null;
        Set<TenantCacheKey> seen = Sets.newHashSet();
        for (Segmentation.Progress progress : all) {
            if (lastProgress == null || progress.updatedAt().isAfter(lastProgress)) {
                lastProgress = progress.updatedAt();
            }

            TenantCacheKey tenant = TenantCacheKey.create(progress.organizationId(), progress.tenantId());
            seen.add(tenant);

            long lag = (now.getMillis() - progress.watermark().getMillis()) / 1000;
            Deque<Sample> history = samples.computeIfAbsent(tenant, t -> new ArrayDeque<>());
            history.addLast(new Sample(now, lag));

            DateTime compareBefore = now.minusMinutes(PROGRESS_MINUTES);
            while (history.size() > 1 && !secondOf(history).at().isAfter(compareBefore)) {
                history.removeFirst();
            }
            Sample earlier = history.getFirst().at().isAfter(compareBefore) ? null : history.getFirst();

            // What piled up while no node ran is not the evaluation falling behind.
            long monitoredLag = (now.getMillis() - notBeforeMonitoring(progress.watermark()).getMillis()) / 1000;
            if (monitoredLag > BEHIND_AFTER_MINUTES * 60) {
                if (earlier == null) {
                    unknown = true;
                } else if (lag >= earlier.lagSeconds()) {
                    behind = true;
                }
            }
        }
        samples.keySet().retainAll(seen);

        if (lastProgress != null && lastProgress.isBefore(now.minusMinutes(STUCK_AFTER_MINUTES))) {
            // Nothing was evaluated while no node ran, and a node that just started tells nothing about the others.
            if (!monitoredFor(STUCK_AFTER_MINUTES) || startedAt.isAfter(now.minusMinutes(STUCK_AFTER_MINUTES))) {
                return NO_RESULT;
            }

            return IndicatorStatus.red(this);
        }

        if (behind) {
            return IndicatorStatus.orange(this);
        }

        return unknown ? NO_RESULT : IndicatorStatus.green(this);
    }

    private static Sample secondOf(Deque<Sample> history) {
        Iterator<Sample> iterator = history.iterator();
        iterator.next();
        return iterator.next();
    }

    @Override
    public String getId() {
        return "segmentation_lag";
    }

    @Override
    public String getName() {
        return "Segmentation Lag";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_SEGMENTATION_LAG_TOGGLED;
    }

}
