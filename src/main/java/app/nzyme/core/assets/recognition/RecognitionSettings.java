package app.nzyme.core.assets.recognition;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinition;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

public class RecognitionSettings {

    public static final int MAX_ALERT_SEGMENTS = 256;

    public enum TargetType { DEFINITION, CATEGORY }

    public enum AlertScope { ALL, SEGMENTS }

    public record Setting(TargetType targetType,
                          String targetId,
                          @Nullable Boolean recognitionEnabled,
                          @Nullable Boolean alertEnabled,
                          @Nullable AlertScope alertScope,
                          List<UUID> alertSegments) { }

    public record Alerting(boolean enabled, AlertScope scope, List<UUID> segments, boolean inherited) {
        public static final Alerting OFF = new Alerting(false, AlertScope.ALL, List.of(), true);
    }

    public static class TenantSettings {

        private final Map<String, Setting> settings = new HashMap<>();

        private TenantSettings(List<Setting> rows) {
            for (Setting row : rows) {
                settings.put(key(row.targetType(), row.targetId()), row);
            }
        }

        public static TenantSettings empty() {
            return new TenantSettings(List.of());
        }

        public boolean anyAlerting() {
            for (Setting setting : settings.values()) {
                if (Boolean.TRUE.equals(setting.alertEnabled())) {
                    return true;
                }
            }

            return false;
        }

        @Nullable
        public Setting of(TargetType type, String id) {
            return settings.get(key(type, id));
        }

        public boolean categoryEnabled(String categoryId) {
            Setting category = of(TargetType.CATEGORY, categoryId);
            return category == null || !Boolean.FALSE.equals(category.recognitionEnabled());
        }

        public boolean definitionEnabled(String definitionId) {
            Setting definition = of(TargetType.DEFINITION, definitionId);
            return definition == null || !Boolean.FALSE.equals(definition.recognitionEnabled());
        }

        public boolean recognized(DeviceDefinition definition) {
            return categoryEnabled(definition.categoryId()) && definitionEnabled(definition.id());
        }

        public Alerting alerting(String definitionId, String categoryId) {
            Setting definition = of(TargetType.DEFINITION, definitionId);
            if (definition != null && definition.alertEnabled() != null) {
                return alerting(definition, false);
            }

            Setting category = of(TargetType.CATEGORY, categoryId);
            if (category != null && category.alertEnabled() != null) {
                return alerting(category, true);
            }

            return Alerting.OFF;
        }

        private static Alerting alerting(Setting setting, boolean inherited) {
            return new Alerting(Boolean.TRUE.equals(setting.alertEnabled()),
                    setting.alertScope() == null ? AlertScope.ALL : setting.alertScope(), setting.alertSegments(),
                    inherited);
        }

        private static String key(TargetType type, String id) {
            return type.name() + "|" + id;
        }

    }

    private final NzymeNode nzyme;
    private final ObjectMapper om = JsonMapper.builder().build();

    public RecognitionSettings(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public TenantSettings load(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle -> load(handle, organizationId, tenantId));
    }

    public TenantSettings load(Handle handle, UUID organizationId, UUID tenantId) {
        return new TenantSettings(handle.createQuery("SELECT target_type, target_id, recognition_enabled, " +
                        "alert_enabled, alert_scope, alert_segments FROM assets_recognition_settings " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .map((rs, ctx) -> new Setting(
                        TargetType.valueOf(rs.getString("target_type")),
                        rs.getString("target_id"),
                        (Boolean) rs.getObject("recognition_enabled"),
                        (Boolean) rs.getObject("alert_enabled"),
                        rs.getString("alert_scope") == null ? null : AlertScope.valueOf(rs.getString("alert_scope")),
                        segments(rs.getString("alert_segments"))))
                .list());
    }

    // An alerting that is limited to segments raises nothing once the segments are gone, and still counts as on.
    public Set<UUID> segmentsOfAlerting(UUID organizationId, UUID tenantId) {
        Set<UUID> segments = new HashSet<>();
        for (Setting setting : load(organizationId, tenantId).settings.values()) {
            if (Boolean.TRUE.equals(setting.alertEnabled()) && setting.alertScope() == AlertScope.SEGMENTS) {
                segments.addAll(setting.alertSegments());
            }
        }

        return segments;
    }

    public void setRecognitionEnabled(UUID organizationId, UUID tenantId, TargetType type, String targetId,
                                      boolean enabled) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("INSERT INTO assets_recognition_settings(organization_id, tenant_id, " +
                                "target_type, target_id, recognition_enabled, created_at, updated_at) " +
                                "VALUES(:organization_id, :tenant_id, :target_type, :target_id, :enabled, NOW(), NOW()) " +
                                "ON CONFLICT (organization_id, tenant_id, target_type, target_id) DO UPDATE " +
                                "SET recognition_enabled = EXCLUDED.recognition_enabled, updated_at = NOW()")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("target_type", type.name())
                        .bind("target_id", targetId)
                        .bind("enabled", enabled)
                        .execute()
        );
    }

    // A null switch gives a definition the setting of its category back.
    public void setAlerting(UUID organizationId, UUID tenantId, TargetType type, String targetId,
                            @Nullable Boolean enabled, AlertScope scope, List<UUID> segments) {
        if (segments.size() > MAX_ALERT_SEGMENTS) {
            throw new IllegalArgumentException("At most " + MAX_ALERT_SEGMENTS + " segments can be selected.");
        }

        if (enabled != null && scope == AlertScope.SEGMENTS && segments.isEmpty()) {
            throw new IllegalArgumentException("Select at least one segment.");
        }

        List<String> segmentIds = new ArrayList<>();
        for (UUID segment : new LinkedHashSet<>(segments)) {
            segmentIds.add(segment.toString());
        }

        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("INSERT INTO assets_recognition_settings(organization_id, tenant_id, " +
                                "target_type, target_id, alert_enabled, alert_scope, alert_segments, created_at, " +
                                "updated_at) VALUES(:organization_id, :tenant_id, :target_type, :target_id, " +
                                ":enabled, :scope, :segments::jsonb, NOW(), NOW()) " +
                                "ON CONFLICT (organization_id, tenant_id, target_type, target_id) DO UPDATE " +
                                "SET alert_enabled = EXCLUDED.alert_enabled, alert_scope = EXCLUDED.alert_scope, " +
                                "alert_segments = EXCLUDED.alert_segments, updated_at = NOW()")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("target_type", type.name())
                        .bind("target_id", targetId)
                        .bind("enabled", enabled)
                        .bind("scope", enabled == null ? null : scope.name())
                        .bind("segments", enabled == null ? null : om.writeValueAsString(segmentIds))
                        .execute()
        );
    }

    private List<UUID> segments(@Nullable String json) {
        if (json == null) {
            return List.of();
        }

        List<UUID> result = new ArrayList<>();
        try {
            for (String id : om.readValue(json, new TypeReference<List<String>>() { })) {
                result.add(UUID.fromString(id));
            }
        } catch (Exception e) {
            return List.of();
        }

        return result;
    }

}
