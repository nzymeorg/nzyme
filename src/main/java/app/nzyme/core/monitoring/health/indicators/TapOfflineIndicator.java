package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.TapManager;
import org.joda.time.DateTime;

import java.util.List;
import java.util.Optional;

public class TapOfflineIndicator extends Indicator {

    static final int OFFLINE_AFTER_MINUTES = 2;

    private final TapManager tapManager;

    public TapOfflineIndicator(TapManager tapManager) {
        this.tapManager = tapManager;
    }

    @Override
    protected int settleMinutes() {
        return OFFLINE_AFTER_MINUTES;
    }

    @Override
    protected IndicatorStatus doRun() {
        List<Tap> taps = tapManager.findAllTapsOfAllUsers();
        DateTime offlineSince = DateTime.now().minusMinutes(OFFLINE_AFTER_MINUTES);

        for (Tap tap : taps) {
            if (tap.lastReport() != null && tap.lastReport().isBefore(offlineSince)) {
                return IndicatorStatus.orange(this);
            }
        }

        return IndicatorStatus.green(this);
    }

    @Override
    public String getId() {
        return "tap_offline";
    }

    @Override
    public String getName() {
        return "Tap Offline";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_TAP_OFFLINE_TOGGLED;
    }

}
