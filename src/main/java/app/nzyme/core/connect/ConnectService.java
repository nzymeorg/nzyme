package app.nzyme.core.connect;

import app.nzyme.core.NzymeNode;
import app.nzyme.plugin.Registry;
import app.nzyme.plugin.RegistryCryptoException;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.common.base.Strings;
import com.google.common.hash.Hashing;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.joda.time.Duration;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

public class ConnectService {

    private static final Logger LOG = LogManager.getLogger(ConnectService.class);

    private static final String DEFAULT_API_URI = "https://api.connect.nzyme.org/";

    static final Duration STALE_AFTER = Duration.standardMinutes(2);

    private static final ObjectMapper OM = new ObjectMapper();

    public enum Summary { DISABLED, PENDING, OK, FAIL }

    public enum Reason {
        NOT_ENABLED,
        NO_API_KEY,
        CONFIGURATION_FILE,
        API_KEY_REJECTED,
        UNREACHABLE,
        UNEXPECTED_RESPONSE,
        NOT_REPORTING
    }

    public record ConnectionState(Summary summary, @Nullable Reason reason, @Nullable DateTime lastSuccessfulReport) { }

    record ReportSuccess(@JsonProperty("at") String at,
                         @JsonProperty("api_key_fingerprint") @Nullable String apiKeyFingerprint) { }

    record ReportFailure(@JsonProperty("at") String at,
                         @JsonProperty("reason") String reason,
                         @JsonProperty("api_key_fingerprint") @Nullable String apiKeyFingerprint) { }

    private final NzymeNode nzyme;

    // Both System.nanoTime(), which does not count the time a suspended machine was off, and 0 if not set.
    private volatile long reporterLastRunNanos = 0;
    private volatile long withoutResultSinceNanos = 0;

    public ConnectService(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public boolean isEnabled() {
        return disabledReason().isEmpty();
    }

    private Optional<Reason> disabledReason() {
        if (nzyme.getConfiguration().connectSkip()) {
            return Optional.of(Reason.CONFIGURATION_FILE);
        }

        Optional<String> enabled = nzyme.getDatabaseCoreRegistry().getValue(ConnectRegistryKeys.CONNECT_ENABLED.key());
        if (enabled.isEmpty() || !enabled.get().equals("true")) {
            return Optional.of(Reason.NOT_ENABLED);
        }

        return getApiKey() == null ? Optional.of(Reason.NO_API_KEY) : Optional.empty();
    }

    public URI getApiUri() {
        if (nzyme.getConfiguration().connectApiUri().isPresent()) {
            return URI.create(nzyme.getConfiguration().connectApiUri().get());
        } else {
            return URI.create(DEFAULT_API_URI);
        }
    }

    @Nullable
    public String getApiKey() {
        Optional<String> apiKey;
        try {
            apiKey = nzyme.getDatabaseCoreRegistry().getEncryptedValue(ConnectRegistryKeys.CONNECT_API_KEY.key());
        } catch(RegistryCryptoException e) {
            throw new RuntimeException("Could not decrypt Connect API key.", e);
        }

        return apiKey.orElse(null);
    }

    public ConnectionState connectionState() {
        Optional<Reason> disabled = disabledReason();
        if (disabled.isPresent()) {
            return new ConnectionState(Summary.DISABLED, disabled.get(), null);
        }

        String fingerprint = apiKeyFingerprint(getApiKey());

        DateTime lastSuccess = readSuccess(fingerprint).map(success -> DateTime.parse(success.at())).orElse(null);

        ReportFailure lastFailure = readFailure()
                .filter(failure -> fingerprint.equals(failure.apiKeyFingerprint()))
                .orElse(null);

        long now = System.nanoTime();
        long lastRun = reporterLastRunNanos;
        long withoutResultSince = withoutResultSinceNanos;

        return judge(
                lastSuccess,
                lastFailure,
                lastRun == 0 ? Duration.ZERO : Duration.millis((now - lastRun) / 1_000_000),
                withoutResultSince == 0 ? Duration.ZERO : Duration.millis((now - withoutResultSince) / 1_000_000),
                DateTime.now()
        );
    }

    static ConnectionState judge(@Nullable DateTime lastSuccess,
                                 @Nullable ReportFailure lastFailure,
                                 Duration reporterSilentFor,
                                 Duration reporterWithoutResultFor,
                                 DateTime now) {
        DateTime staleBefore = now.minus(STALE_AFTER);

        if (lastSuccess != null && !lastSuccess.isBefore(staleBefore)) {
            return new ConnectionState(Summary.OK, null, lastSuccess);
        }

        if (lastFailure != null && !DateTime.parse(lastFailure.at()).isBefore(staleBefore)) {
            return new ConnectionState(Summary.FAIL, Reason.valueOf(lastFailure.reason()), lastSuccess);
        }

        // The reporter runs but has no result yet: node start, resume from suspend or a new API key.
        if (!reporterSilentFor.isLongerThan(STALE_AFTER) && !reporterWithoutResultFor.isLongerThan(STALE_AFTER)) {
            return new ConnectionState(Summary.PENDING, null, lastSuccess);
        }

        return new ConnectionState(Summary.FAIL, Reason.NOT_REPORTING, lastSuccess);
    }

    // Empty as long as no report was accepted with the current API key.
    public Optional<List<String>> providedData() {
        if (readSuccess(apiKeyFingerprint(getApiKey())).isEmpty()) {
            return Optional.empty();
        }

        Optional<String> provided = read(ConnectRegistryKeys.PROVIDED_SERVICES.key());
        if (provided.isEmpty()) {
            return Optional.empty();
        }

        try {
            return Optional.of(OM.readValue(provided.get(), new TypeReference<>() {}));
        } catch (Exception e) {
            LOG.warn("Could not read data provided by Connect from registry.", e);
            return Optional.empty();
        }
    }

    // What was reported with another API key says nothing about this one.
    private Optional<ReportSuccess> readSuccess(String apiKeyFingerprint) {
        Optional<String> success = read(ConnectRegistryKeys.LAST_SUCCESSFUL_REPORT_SUBMISSION.key());
        if (success.isEmpty()) {
            return Optional.empty();
        }

        try {
            // Older versions stored the time only.
            ReportSuccess parsed = success.get().startsWith("{")
                    ? OM.readValue(success.get(), ReportSuccess.class)
                    : new ReportSuccess(success.get(), null);
            DateTime.parse(parsed.at());

            return parsed.apiKeyFingerprint() == null || parsed.apiKeyFingerprint().equals(apiKeyFingerprint)
                    ? Optional.of(parsed) : Optional.empty();
        } catch (Exception e) {
            LOG.warn("Could not read last accepted Connect report from registry.", e);
            return Optional.empty();
        }
    }

    private Optional<ReportFailure> readFailure() {
        Optional<String> failure = read(ConnectRegistryKeys.LAST_FAILED_REPORT_SUBMISSION.key());
        if (failure.isEmpty()) {
            return Optional.empty();
        }

        try {
            ReportFailure parsed = OM.readValue(failure.get(), ReportFailure.class);
            DateTime.parse(parsed.at());
            Reason.valueOf(parsed.reason());

            return Optional.of(parsed);
        } catch (Exception e) {
            LOG.warn("Could not read last failed Connect report from registry.", e);
            return Optional.empty();
        }
    }

    /*
     * The registry does not keep two nodes from inserting the same key at the same time, and cannot read a key
     * that exists twice. These values are written again with the next report, so such a key is deleted.
     */
    private Optional<String> read(String key) {
        Registry registry = nzyme.getDatabaseCoreRegistry();

        try {
            return registry.getValue(key);
        } catch (IllegalStateException e) {
            LOG.warn("Registry key [{}] exists more than once. Deleting it.", key);
            registry.deleteValue(key);
            return Optional.empty();
        }
    }

    // Not reversible and not usable as a key: 64 bits of a hash of a random key of 64 characters.
    public static String apiKeyFingerprint(@Nullable String apiKey) {
        return Hashing.sha256().hashString(Strings.nullToEmpty(apiKey), StandardCharsets.UTF_8).toString()
                .substring(0, 16);
    }

    public void reporterScheduled() {
        reporterLastRunNanos = System.nanoTime();
    }

    public void reporterRunsDisabled() {
        reporterLastRunNanos = System.nanoTime();
        withoutResultSinceNanos = 0;
    }

    public void reporterRuns() {
        long now = System.nanoTime();
        reporterLastRunNanos = now;

        // Runs that end without a result limit how long the status stays pending.
        if (withoutResultSinceNanos == 0) {
            withoutResultSinceNanos = now;
        }
    }

    // Both take the fingerprint of the API key the report was sent with. The key can have changed since.
    public void reportSucceeded(String apiKeyFingerprint, List<String> providedData) {
        if (apiKeyFingerprint.equals(apiKeyFingerprint(getApiKey()))) {
            write(
                    ConnectRegistryKeys.LAST_SUCCESSFUL_REPORT_SUBMISSION.key(),
                    OM.writeValueAsString(new ReportSuccess(
                            DateTime.now(DateTimeZone.UTC).toString(), apiKeyFingerprint
                    ))
            );

            write(ConnectRegistryKeys.PROVIDED_SERVICES.key(), OM.writeValueAsString(providedData));
        }

        withoutResultSinceNanos = 0;
    }

    public void reportFailed(String apiKeyFingerprint, Reason reason) {
        if (apiKeyFingerprint.equals(apiKeyFingerprint(getApiKey()))) {
            write(
                    ConnectRegistryKeys.LAST_FAILED_REPORT_SUBMISSION.key(),
                    OM.writeValueAsString(new ReportFailure(
                            DateTime.now(DateTimeZone.UTC).toString(), reason.name(), apiKeyFingerprint
                    ))
            );
        }

        withoutResultSinceNanos = 0;
    }

    private void write(String key, String value) {
        // Setting a key that exists twice fails like reading it.
        read(key);
        nzyme.getDatabaseCoreRegistry().setValue(key, value);
    }

}
