package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.assets.recognition.DeviceRecognition;
import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import org.joda.time.DateTime;

public class DeviceRecognitionBacklogIndicator extends Indicator {

    private static final int ORANGE_AFTER_MINUTES = 30;
    private static final int RED_AFTER_MINUTES = 180;

    private final DeviceRecognition recognition;

    public DeviceRecognitionBacklogIndicator(DeviceRecognition recognition) {
        this.recognition = recognition;
    }

    @Override
    protected IndicatorStatus doRun() {
        if (recognition.catalog().isEmpty()) {
            return IndicatorStatus.green(this);
        }

        DeviceRecognition.Backlog backlog = recognition.backlog();
        if (backlog.dueAssets() == 0 || backlog.oldestDueSince() == null) {
            return IndicatorStatus.green(this);
        }

        return judgeWaitingSince(backlog.oldestDueSince(), ORANGE_AFTER_MINUTES, RED_AFTER_MINUTES);
    }

    @Override
    public String getId() {
        return "device_recognition_backlog";
    }

    @Override
    public String getName() {
        return "Device Recognition Backlog";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_DEVICE_RECOGNITION_BACKLOG_TOGGLED;
    }

}
