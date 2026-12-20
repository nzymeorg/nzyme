package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.taps.Bus;
import app.nzyme.core.taps.Channel;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.TapManager;
import org.apache.logging.log4j.util.InternalApi;

import java.util.List;
import java.util.Optional;

public class TapErrorIndicator extends Indicator {

    private static final int SETTLED_AFTER_MINUTES = 2;

    private final TapManager tapManager;

    public TapErrorIndicator(TapManager tapManager) {
        this.tapManager = tapManager;
    }

    // The first status of a tap after it could not reach a node counts the errors it logged about that.
    @Override
    protected int settleMinutes() {
        return SETTLED_AFTER_MINUTES;
    }

    @Override
    protected IndicatorStatus doRun() {
        List<Tap> taps = tapManager.findAllTapsOfAllUsers();

        for (Tap tap : taps) {
            // Critical logs written.
            Optional<Double> errors = tapManager.findLatestActiveMetricsGaugeValue(tap.uuid(), "logs.counts.error");
            if (errors.isPresent() && errors.get() > 0) {
                return IndicatorStatus.red(this);
            }

            // Channel / Processing error.s
            Optional<List<Bus>> buses = tapManager.findBusesOfTap(tap.uuid());

            if (buses.isPresent()) {
                for (Bus bus : buses.get()) {
                    Optional<List<Channel>> channels = tapManager.findChannelsOfBus(bus.id());

                    if (channels.isPresent()) {
                        for (Channel channel : channels.get()) {
                            if (channel.errors().average() > 0) {
                                return IndicatorStatus.red(this);
                            }
                        }
                    }
                }
            }
        }

        return IndicatorStatus.green(this);
    }

    @Override
    public String getId() {
        return "tap_error";
    }

    @Override
    public String getName() {
        return "Tap Error";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_TAP_ERROR_TOGGLED;
    }
}
