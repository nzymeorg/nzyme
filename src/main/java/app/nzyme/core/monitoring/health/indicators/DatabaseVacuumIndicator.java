package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.database.maintenance.DatabaseMaintenance;
import app.nzyme.core.database.maintenance.DatabaseStatistics;
import app.nzyme.core.database.maintenance.DatabaseStatistics.TableStatistics;
import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import com.google.common.collect.Sets;
import org.joda.time.DateTime;

import java.util.Optional;
import java.util.Set;

public class DatabaseVacuumIndicator extends Indicator {

    public static final long MINIMUM_TABLE_BYTES = 100L * 1024L * 1024L;
    public static final int ORANGE_DEAD_PERCENT = 20;
    public static final int RED_DEAD_PERCENT = 50;

    /*
     * Every bulk delete takes a table over the limits until the next vacuum. PostgreSQL usually follows within
     * minutes, and the maintenance vacuums a table that was left alone, which can take most of an hour after a
     * vacuum of its own. Only a table that stays over a limit longer has a vacuum that does not run or does not
     * get the rows away.
     */
    public static final int LASTING_MINUTES = 60;

    private static final int STALE_AFTER_MINUTES = 5;

    private final DatabaseMaintenance maintenance;

    public DatabaseVacuumIndicator(DatabaseMaintenance maintenance) {
        this.maintenance = maintenance;
    }

    @Override
    protected IndicatorStatus doRun() {
        Optional<DatabaseStatistics> stats = maintenance.getStatistics();
        if (stats.isEmpty() || stats.get().collectedAt().isBefore(DateTime.now().minusMinutes(STALE_AFTER_MINUTES))) {
            return NO_RESULT;
        }

        Set<String> orange = Sets.newHashSet();
        Set<String> red = Sets.newHashSet();
        for (TableStatistics t : stats.get().tables()) {
            if (t.totalBytes() < MINIMUM_TABLE_BYTES) {
                continue;
            }

            if (t.deadRatioPercent() >= ORANGE_DEAD_PERCENT) {
                orange.add(t.name());
            }

            if (t.deadRatioPercent() >= RED_DEAD_PERCENT) {
                red.add(t.name());
            }
        }

        DatabaseMaintenance.LastingDeadRows lasting = maintenance
                .trackDeadRows(orange, red, STALE_AFTER_MINUTES, LASTING_MINUTES);
        if (lasting.red()) {
            return IndicatorStatus.red(this);
        }

        return lasting.orange() ? IndicatorStatus.orange(this) : IndicatorStatus.green(this);
    }

    @Override
    public String getId() {
        return "db_vacuum";
    }

    @Override
    public String getName() {
        return "Database Vacuum";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_DB_VACUUM_TOGGLED;
    }

}
