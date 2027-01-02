package app.nzyme.core.rest.resources.monitors;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.floorplans.db.TenantLocationEntry;
import app.nzyme.core.monitors.MonitorExclusions;
import app.nzyme.core.monitors.MonitorType;
import app.nzyme.core.monitors.connect.MonitorDefinition;
import app.nzyme.core.monitors.connect.UnsupportedMonitorDefinition;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.rest.responses.monitors.MonitorConnectDetailsResponse;
import app.nzyme.core.rest.responses.monitors.MonitorDetailsResponse;
import app.nzyme.core.util.filters.FilterParser;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public abstract class MonitorHandlingResource extends TapDataHandlingResource {

    @Inject
    protected NzymeNode nzyme;

    // Without a list, a monitor counts over all taps of its tenant.
    protected record MonitoredTaps(@Nullable List<UUID> uuids) { }

    protected Map<UUID, String> locationNames(UUID organizationId, UUID tenantId) {
        Map<UUID, String> names = Maps.newHashMap();
        for (TenantLocationEntry location : nzyme.getAuthenticationService()
                .findAllTenantLocations(organizationId, tenantId, Integer.MAX_VALUE, 0)) {
            names.put(location.uuid(), location.name());
        }

        return names;
    }

    protected MonitorDetailsResponse buildMonitorDetails(AuthenticatedUser user,
                                                         MonitorEntry m,
                                                         Map<UUID, String> locationNames) {
        return buildMonitorDetails(user, m, locationNames, null);
    }

    protected MonitorDetailsResponse buildMonitorDetails(AuthenticatedUser user,
                                                         MonitorEntry m,
                                                         Map<UUID, String> locationNames,
                                                         @Nullable List<MonitorExclusions.Exclusion> exclusions) {
        List<UUID> filteredTapUUIDs;
        boolean partialData;
        if (m.taps() == null) {
            filteredTapUUIDs = null;
            partialData = !user.accessAllTenantTaps;
        } else {
            filteredTapUUIDs = parseAndValidateTapIdsDirect(
                    user,
                    nzyme,
                    m.taps()
            );
            partialData = filteredTapUUIDs.size() != m.taps().size();
        }

        return MonitorDetailsResponse.create(
                m.uuid(),
                m.organizationId(),
                m.tenantId(),
                m.enabled(),
                m.type(),
                m.name(),
                m.description(),
                filteredTapUUIDs,
                m.locationId(),
                m.locationId() == null ? null : locationNames.get(m.locationId()),
                m.triggerCondition(),
                m.interval(),
                m.lookback(),
                m.filters(),
                m.alerted(),
                m.alertingEnabled(),
                m.status(),
                m.lastRun(),
                Boolean.TRUE.equals(m.evaluationTimedOut()),
                m.lastEvent(),
                m.createdAt(),
                m.updatedAt(),
                partialData,
                m.source(),
                m.enabledAt(),
                connectDetails(user, m),
                exclusions == null ? null
                        : FilterParser.serialize(MonitorExclusions.effectiveFilters(m, exclusions)),
                exclusions == null ? null : exclusions.size()
        );
    }

    @Nullable
    private MonitorConnectDetailsResponse connectDetails(AuthenticatedUser user, MonitorEntry m) {
        if (!m.fromConnect() || m.connectId() == null) {
            return null;
        }

        Optional<MonitorDefinition> definition = nzyme.getMonitors().connect().definitionOf(m);
        Optional<UnsupportedMonitorDefinition> unsupported = nzyme.getMonitors().connect().unsupportedDefinitionOf(m);

        return MonitorConnectDetailsResponse.create(
                m.connectId(),
                definition.map(MonitorDefinition::category)
                        .orElse(unsupported.map(UnsupportedMonitorDefinition::category).orElse(null)),
                user.isSuperAdministrator() ? definition.map(MonitorDefinition::level).orElse(null) : null,
                definition.map(MonitorDefinition::guidance).orElse(null),
                nzyme.getMonitors().connect().provided(m),
                nzyme.getMonitors().connect().connectEnabled(),
                unsupported.isPresent(),
                definition.map(MonitorDefinition::triggerCondition).orElse(null),
                definition.map(MonitorDefinition::interval).orElse(null),
                definition.map(MonitorDefinition::lookback).orElse(null),
                m.connectDefaultsCustomized(),
                definition.map(MonitorDefinition::alertingEnabled).orElse(null),
                m.connectAlertingCustomized()
        );
    }

    /*
     * A monitor counts over its taps for everybody who reads its alerts, so it only takes taps of its own tenant
     * that the user can read. For a user who cannot read all of them, "all taps" are the taps the user can read.
     * Empty if a tap was named that is none of these.
     */
    protected Optional<MonitoredTaps> monitoredTaps(AuthenticatedUser user,
                                                    UUID organizationId,
                                                    UUID tenantId,
                                                    @Nullable List<String> requested) {
        List<UUID> readable = nzyme.getTapManager().allTapUUIDsAccessibleByUser(user, organizationId, tenantId);

        if (requested == null) {
            boolean readsAllTaps = user.isSuperAdministrator() || user.isOrganizationAdministrator()
                    || (user.accessAllTenantTaps && nzyme.getAuthenticationService()
                    .findTapPermissionsOfUser(user.getUserId()).isEmpty());

            return Optional.of(new MonitoredTaps(readsAllTaps ? null : readable));
        }

        List<UUID> taps = Lists.newArrayList();
        for (String tapId : requested) {
            UUID tapUuid;
            try {
                tapUuid = UUID.fromString(tapId);
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }

            if (!readable.contains(tapUuid)) {
                return Optional.empty();
            }

            taps.add(tapUuid);
        }

        return Optional.of(new MonitoredTaps(taps));
    }

    /*
     * The alerts of a monitor tell what its taps recorded: whoever changes what it counts, or from which count on it
     * alerts, can read that from them. So that takes access to every tap the monitor counts over.
     */
    protected boolean readsTapsOf(AuthenticatedUser user, MonitorEntry monitor) {
        if (monitor.taps() == null) {
            return monitoredTaps(user, monitor.organizationId(), monitor.tenantId(), null)
                    .map(taps -> taps.uuids() == null)
                    .orElse(false);
        }

        return nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(user, monitor.organizationId(), monitor.tenantId())
                .containsAll(monitor.taps());
    }

    protected static Response tapsNotReadable() {
        return Response.status(Response.Status.FORBIDDEN)
                .entity(ErrorResponse.create("The monitor counts over taps you cannot access."))
                .build();
    }

    protected static boolean countsNothing(MonitoredTaps taps) {
        return taps.uuids() != null && taps.uuids().isEmpty();
    }

    protected static Response monitorNeedsTaps() {
        return Response.status(422).entity(ErrorResponse.create("A monitor needs at least one tap.")).build();
    }

    protected boolean userHasWritePermissionsForMonitorType(AuthenticatedUser user, UUID organizationId, MonitorType monitorType) {
        if (!user.isSuperAdministrator()
                && !(user.isOrganizationAdministrator() && organizationId.equals(user.getOrganizationId()))) {
            // User is not a super admin or admin of the passed org. Check user permissions.
            List<String> userPermissions = nzyme.getAuthenticationService().findPermissionsOfUser(user.getUserId());
            String requiredPermission = monitorType.getRequiredManagePermission();

            if (!userPermissions.contains(requiredPermission)) {
                return false;
            }
        }

        return true;
    }

    protected boolean canManage(AuthenticatedUser user, MonitorEntry monitor) {
        try {
            return userHasWritePermissionsForMonitorType(
                    user, monitor.organizationId(), MonitorType.valueOf(monitor.type()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

}
