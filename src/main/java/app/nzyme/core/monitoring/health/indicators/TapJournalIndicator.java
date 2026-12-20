package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.TapJournalHealth;
import app.nzyme.core.taps.TapManager;

import java.util.List;
import java.util.UUID;

/*
 * A tap keeps the reports it cannot deliver in a journal. Only a tap that reaches a node again reports on its
 * journal, so a tap that is cut off shows up as offline first and here once it is back.
 */
public class TapJournalIndicator extends Indicator {

    private final TapManager tapManager;

    public TapJournalIndicator(TapManager tapManager) {
        this.tapManager = tapManager;
    }

    @Override
    protected int settleMinutes() {
        return TapOfflineIndicator.OFFLINE_AFTER_MINUTES;
    }

    @Override
    protected IndicatorStatus doRun() {
        List<UUID> taps = tapManager.findAllTapsOfAllUsers().stream().map(Tap::uuid).toList();

        return switch (TapJournalHealth.worstOf(tapManager.findJournalHealth(taps))) {
            case LOSING_REPORTS, UNUSABLE -> IndicatorStatus.red(this);
            case FILLING, NOT_CATCHING_UP -> IndicatorStatus.orange(this);
            case OK -> IndicatorStatus.green(this);
        };
    }

    @Override
    public String getId() {
        return "tap_journal";
    }

    @Override
    public String getName() {
        return "Tap Journal";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_TAP_JOURNAL_TOGGLED;
    }

}
