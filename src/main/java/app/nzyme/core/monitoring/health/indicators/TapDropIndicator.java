package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.TapManager;
import org.joda.time.DateTime;

import java.util.List;
import java.util.UUID;

public class TapDropIndicator extends Indicator {

    private static final int WINDOW_MINUTES = 5;

    private final TapManager tapManager;

    public TapDropIndicator(TapManager tapManager) {
        this.tapManager = tapManager;
    }

    @Override
    protected int settleMinutes() {
        return TapOfflineIndicator.OFFLINE_AFTER_MINUTES;
    }

    @Override
    protected IndicatorStatus doRun() {
        List<UUID> taps = tapManager.findAllTapsOfAllUsers().stream().map(Tap::uuid).toList();

        if (tapManager.isAnyCaptureDropping(taps, DateTime.now().minusMinutes(WINDOW_MINUTES))) {
            return IndicatorStatus.red(this);
        }

        return IndicatorStatus.green(this);
    }

    @Override
    public String getId() {
        return "tap_drop";
    }

    @Override
    public String getName() {
        return "Tap Drop";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_TAP_DROP_TOGGLED;
    }

}
