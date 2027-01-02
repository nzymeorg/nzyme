package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.util.NameInput;
import jakarta.annotation.Nullable;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.List;
import java.util.UUID;

public abstract class Dot11ExclusionsResource extends Dot11BssidScopedResource {

    protected List<UUID> accessibleTaps(SecurityContext sc, UUID organizationId, UUID tenantId) {
        return nzyme.getTapManager().allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId);
    }

    // Deleted taps count too: what they matched stays in the numbers of an exclusion.
    protected boolean accessesAllTaps(AuthenticatedUser user, UUID organizationId, UUID tenantId) {
        if (user.isSuperAdministrator() || user.isOrganizationAdministrator()) {
            return true;
        }

        List<UUID> permitted = nzyme.getAuthenticationService().findTapPermissionsOfUser(user.getUserId());
        if (permitted.isEmpty()) {
            return user.isAccessAllTenantTaps();
        }

        return permitted.containsAll(nzyme.getTapManager().findAllTapUuidsIncludingDeleted(organizationId, tenantId));
    }

    protected static String validateName(@Nullable String name, int maximumLength) {
        return NameInput.name(name, maximumLength);
    }

    @Nullable
    protected static String validateDescription(@Nullable String description, int maximumLength) {
        return NameInput.description(description, maximumLength);
    }

    protected static Response unprocessable(String message) {
        return Response.status(422).entity(ErrorResponse.create(message)).build();
    }

}
