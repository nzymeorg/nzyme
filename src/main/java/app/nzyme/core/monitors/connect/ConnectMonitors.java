package app.nzyme.core.monitors.connect;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.connect.ConnectDataRefresher;
import app.nzyme.core.connect.ConnectDataset;
import app.nzyme.core.monitors.Monitors;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.util.filters.FilterValueCheck;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class ConnectMonitors {

    private static final Logger LOG = LogManager.getLogger(ConnectMonitors.class);

    private static final String DATASET = "monitor-definitions";

    private final NzymeNode nzyme;
    private final Monitors monitors;
    private final ConnectDataset dataset;
    private final ConnectDataRefresher refresher;

    private volatile MonitorDefinitions catalog = null;
    private volatile DateTime loadedAt = null;
    private volatile boolean applyPending = false;

    private volatile boolean undetermined = true;
    private volatile boolean connectEnabled = true;

    public ConnectMonitors(NzymeNode nzyme, Monitors monitors) {
        this.nzyme = nzyme;
        this.monitors = monitors;

        this.dataset = ConnectDataset.create(nzyme, DATASET, List.of("data", "monitors", "definitions"), false,
                new ConnectDataset.Consumer() {
                    @Override
                    public void load(Path file) throws Exception {
                        MonitorDefinitions loaded = MonitorDefinitions.load(file, (filters, sql) ->
                                FilterValueCheck.check(nzyme.getDatabase(), filters, sql));
                        if (loaded.skippedDefinitions() > 0 || loaded.unsupportedDefinitions() > 0) {
                            LOG.warn("<{}> monitor definitions of version [{}] are invalid and <{}> need a newer "
                                            + "version of Nzyme. They cannot be enabled. Monitors that were enabled "
                                            + "before keep running with what they last followed.",
                                    loaded.skippedDefinitions(), loaded.versionHash(),
                                    loaded.unsupportedDefinitions());
                        }

                        catalog = loaded;
                        loadedAt = DateTime.now();
                        undetermined = false;

                        apply(loaded);
                    }

                    @Override
                    public void unload() {
                        catalog = null;
                        loadedAt = null;
                    }
                });

        this.refresher = new ConnectDataRefresher(nzyme, DATASET, 1, TimeUnit.HOURS, this::reload);
    }

    public synchronized void initialize() {
        connectEnabled = nzyme.getConnect().isEnabled();
        if (!connectEnabled) {
            dataset.delete();
            undetermined = false;
            return;
        }

        if (dataset.loadFromDisk()) {
            refresher.refresh();
        } else {
            reload();
        }
    }

    private synchronized void reload() {
        try {
            connectEnabled = nzyme.getConnect().isEnabled();
            if (!connectEnabled) {
                dataset.delete();
                undetermined = false;
                return;
            }

            dataset.refresh();
            undetermined = dataset.isMissingAfterFailure();

            MonitorDefinitions c = catalog;
            if (applyPending && c != null) {
                apply(c);
            }
        } catch (Throwable e) {
            LOG.error("Could not reload monitor definitions.", e);
        }
    }

    // Tried again with the next refresh if it fails: the definitions are only loaded again when they change.
    private void apply(MonitorDefinitions definitions) {
        try {
            int updated = monitors.applyDefinitions(definitions);
            applyPending = false;

            if (updated > 0) {
                LOG.info("Updated <{}> monitors from monitor definitions of version [{}].",
                        updated, definitions.versionHash());
            }
        } catch (Exception e) {
            applyPending = true;
            LOG.warn("Could not update monitors from the monitor definitions of Nzyme Connect.", e);
        }
    }

    public Optional<MonitorDefinitions> catalog() {
        return Optional.ofNullable(catalog);
    }

    public Optional<DateTime> loadedAt() {
        return Optional.ofNullable(loadedAt);
    }

    public Optional<MonitorDefinition> definitionOf(MonitorEntry monitor) {
        MonitorDefinitions c = catalog;
        if (c == null || !monitor.fromConnect()) {
            return Optional.empty();
        }

        return c.definition(monitor.connectId()).filter(d -> d.type().name().equals(monitor.type()));
    }

    /*
     * Every node loads the definitions on its own, and a node can be behind the others or have none after a
     * failed download. Only a node that knows definitions at least as new as those the monitor was last updated
     * from decides that Connect no longer provides it. Until then the monitor runs with its stored filters.
     */
    public boolean connectEnabled() {
        return connectEnabled;
    }

    public boolean provided(MonitorEntry monitor) {
        if (!monitor.fromConnect()) {
            return false;
        }

        MonitorDefinitions c = catalog;
        if (c == null) {
            return undetermined;
        }

        if (monitor.connectVersion() != null && monitor.connectVersion() > c.version()) {
            return true;
        }

        return definitionOf(monitor).isPresent() || c.unsupportedDefinition(monitor.connectId()).isPresent();
    }

    public Optional<UnsupportedMonitorDefinition> unsupportedDefinitionOf(MonitorEntry monitor) {
        MonitorDefinitions c = catalog;
        if (c == null || !monitor.fromConnect()) {
            return Optional.empty();
        }

        if (monitor.connectVersion() != null && monitor.connectVersion() > c.version()) {
            return Optional.empty();
        }

        return c.unsupportedDefinition(monitor.connectId());
    }

    public boolean needsNewerVersion(MonitorEntry monitor) {
        return unsupportedDefinitionOf(monitor).isPresent();
    }

    public boolean runnable(MonitorEntry monitor) {
        return !monitor.fromConnect() || provided(monitor);
    }

}
