package app.nzyme.core.connect;

import app.nzyme.core.NzymeNode;
import app.nzyme.plugin.RegistryChangeMonitor;
import com.google.common.util.concurrent.ThreadFactoryBuilder;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class ConnectDataRefresher {

    private static final Logger LOG = LogManager.getLogger(ConnectDataRefresher.class);

    private final String name;
    private final Runnable reload;
    private final ScheduledExecutorService executor;

    private final AtomicBoolean queued = new AtomicBoolean(false);

    public ConnectDataRefresher(NzymeNode nzyme, String name, long interval, TimeUnit intervalUnit, Runnable reload) {
        this.name = name;
        this.reload = reload;

        this.executor = Executors.newSingleThreadScheduledExecutor(
                new ThreadFactoryBuilder()
                        .setDaemon(true)
                        .setNameFormat(name + "-refresher-%d")
                        .build()
        );

        // The registry change monitor has one thread for all subscribers. A reload can be a download of minutes.
        RegistryChangeMonitor monitor = nzyme.getRegistryChangeMonitor();
        monitor.onChange("core", ConnectRegistryKeys.CONNECT_API_KEY.key(), this::refresh);
        monitor.onChange("core", ConnectRegistryKeys.CONNECT_ENABLED.key(), this::refresh);
        monitor.onChange("core", ConnectRegistryKeys.PROVIDED_SERVICES.key(), this::refresh);

        executor.scheduleAtFixedRate(this::refresh, interval, interval, intervalUnit);
    }

    public void refresh() {
        if (queued.compareAndSet(false, true)) {
            executor.execute(this::run);
        }
    }

    private void run() {
        // Cleared before the reload: a request that arrives while it runs is about a newer state.
        queued.set(false);

        try {
            reload.run();
        } catch (Throwable e) {
            LOG.error("Could not reload Connect data [{}].", name, e);
        }
    }

}
