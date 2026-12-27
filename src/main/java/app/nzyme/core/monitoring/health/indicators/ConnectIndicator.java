package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.distributed.MetricExternalName;
import app.nzyme.core.distributed.Node;
import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;

import java.util.Optional;

// Unavailable while Connect is off.
public class ConnectIndicator extends Indicator {

    private final NzymeNode nzyme;

    public ConnectIndicator(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    @Override
    protected IndicatorStatus doRun() {
        switch (nzyme.getConnect().connectionState().summary()) {
            case DISABLED:
                return IndicatorStatus.unavailable(this);
            case PENDING:
                return NO_RESULT;
            case FAIL:
                return IndicatorStatus.red(this);
            default:
                break;
        }

        return nzyme.getDatabase().withHandle(handle -> {
            for (Node node : nzyme.getNodeManager().getNodes()) {
                if (node.deleted()) {
                    continue;
                }

                Optional<Double> failing = nzyme.getNodeManager().findLatestActiveMetricsGaugeValue(
                        node.uuid(), MetricExternalName.CONNECT_DATA_FAILING.database_label, handle
                );

                if (failing.isPresent() && failing.get() > 0) {
                    return IndicatorStatus.red(this);
                }
            }

            return IndicatorStatus.green(this);
        });
    }

    @Override
    public String getId() {
        return "connect";
    }

    @Override
    public String getName() {
        return "Connect";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_CONNECT_TOGGLED;
    }

}
