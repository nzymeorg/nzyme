package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.TapManager;
import org.joda.time.DateTime;

import java.util.List;
import java.util.UUID;

public class TapOffloadIndicator extends Indicator {

    private final TapManager tapManager;

    public TapOffloadIndicator(TapManager tapManager) {
        this.tapManager = tapManager;
    }

    @Override
    protected int settleMinutes() {
        return TapOfflineIndicator.OFFLINE_AFTER_MINUTES;
    }

    @Override
    protected IndicatorStatus doRun() {
        List<UUID> taps = tapManager.findAllTapsOfAllUsers().stream().map(Tap::uuid).toList();

        if (tapManager.isAnyCaptureOffloading(taps, DateTime.now().minusMinutes(1))) {
            return IndicatorStatus.red(this);
        }

        return IndicatorStatus.green(this);
    }

    @Override
    public String getId() {
        return "tap_offload";
    }

    @Override
    public String getName() {
        return "Tap Offload";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_TAP_OFFLOAD_TOGGLED;
    }

}
