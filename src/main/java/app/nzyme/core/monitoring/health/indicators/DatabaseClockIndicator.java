package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.plugin.Database;
import com.google.common.collect.Lists;
import org.apache.commons.net.ntp.NTPUDPClient;
import org.apache.commons.net.ntp.TimeInfo;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;

import java.io.IOException;
import java.net.InetAddress;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class DatabaseClockIndicator extends Indicator {

    private static final Logger LOG = LogManager.getLogger(DatabaseClockIndicator.class);

    private static final int NTP_ATTEMPTS = 3;
    private static final int NTP_ATTEMPT_TIMEOUT_MS = 2000;
    private static final int FAILED_RUNS_UNTIL_UNAVAILABLE = 2;
    private static final int FAILED_RUNS_BETWEEN_LOG_MESSAGES = 60;

    // Static because the health monitor builds a new indicator for every run.
    private static final AtomicInteger FAILED_RUNS = new AtomicInteger(0);

    private final Database database;
    private final String ntpHost;

    public DatabaseClockIndicator(Database database, String ntpHost) {
        this.database = database;
        this.ntpHost = ntpHost;
    }

    @Override
    protected IndicatorStatus doRun() {
        DateTime worldTime;
        DateTime dbTime;
        try {
            /*
             * Instead of messing around with hyper-accurate offsets, we just take the time the NTP server reported as
             * receive time. Good enough. (tm)
             */
            worldTime = queryWorldTime();
            dbTime = database.getDatabaseClock();
        } catch(Exception e) {
            int failedRuns = FAILED_RUNS.incrementAndGet();

            if (failedRuns < FAILED_RUNS_UNTIL_UNAVAILABLE) {
                return NO_RESULT;
            }

            if (failedRuns == FAILED_RUNS_UNTIL_UNAVAILABLE || failedRuns % FAILED_RUNS_BETWEEN_LOG_MESSAGES == 0) {
                LOG.warn("Could not run [{}] indicator [{}] times in a row. Marking as unavailable.",
                        getId(), failedRuns, e);
            }

            return IndicatorStatus.unavailable(this);
        }

        FAILED_RUNS.set(0);

        if (dbTime.isBefore(worldTime.minusSeconds(5)) || dbTime.isAfter(worldTime.plusSeconds(5))) {
            LOG.warn("Database time is not synchronized with world time. World time is [{}], database time is [{}]",
                    worldTime.withZone(DateTimeZone.UTC), dbTime.withZone(DateTimeZone.UTC));
            return IndicatorStatus.red(this);
        } else {
            return IndicatorStatus.green(this);
        }
    }

    private DateTime queryWorldTime() throws IOException {
        List<InetAddress> servers = Lists.newArrayList(InetAddress.getAllByName(ntpHost));
        Collections.shuffle(servers);

        IOException lastError = null;
        for (int attempt = 0; attempt < NTP_ATTEMPTS; attempt++) {
            NTPUDPClient c = new NTPUDPClient();
            c.setDefaultTimeout(NTP_ATTEMPT_TIMEOUT_MS);

            try {
                c.open();

                TimeInfo info = c.getTime(servers.get(attempt % servers.size()));
                return new DateTime(info.getMessage().getReceiveTimeStamp().getDate());
            } catch (IOException e) {
                lastError = e;
            } finally {
                c.close();
            }
        }

        throw lastError;
    }

    @Override
    public String getId() {
        return "db_clock";
    }

    @Override
    public String getName() {
        return "Database Clock";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_DB_CLOCK_TOGGLED;
    }

}
