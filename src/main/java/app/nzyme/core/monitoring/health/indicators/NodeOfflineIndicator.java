package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.distributed.Node;
import app.nzyme.core.distributed.NodeManager;
import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import org.joda.time.DateTime;

public class NodeOfflineIndicator extends Indicator {

    private static final int OFFLINE_AFTER_MINUTES = 2;

    private final NodeManager nodeManager;

    public NodeOfflineIndicator(NodeManager nodeManager) {
        this.nodeManager = nodeManager;
    }

    @Override
    protected int settleMinutes() {
        return OFFLINE_AFTER_MINUTES;
    }

    @Override
    protected IndicatorStatus doRun() {
        DateTime offlineSince = DateTime.now().minusMinutes(OFFLINE_AFTER_MINUTES);

        for (Node node : nodeManager.getNodes()) {
            if (!node.deleted() && !node.isEphemeral() && node.lastSeen().isBefore(offlineSince)) {
                return IndicatorStatus.orange(this);
            }
        }

        return IndicatorStatus.green(this);
    }

    @Override
    public String getId() {
        return "node_offline";
    }

    @Override
    public String getName() {
        return "Node Offline";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_NODE_OFFLINE_TOGGLED;
    }

}
