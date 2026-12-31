package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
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
        String cleaned = name == null ? "" : withoutControlCharacters(name, false).trim();
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("The name cannot be empty.");
        }

        if (cleaned.length() > maximumLength) {
            throw new IllegalArgumentException("The name cannot be longer than " + maximumLength + " characters.");
        }

        return cleaned;
    }

    @Nullable
    protected static String validateDescription(@Nullable String description, int maximumLength) {
        String cleaned = description == null ? "" : withoutControlCharacters(description, true).trim();
        if (cleaned.isEmpty()) {
            return null;
        }

        if (cleaned.length() > maximumLength) {
            throw new IllegalArgumentException("The description cannot be longer than " + maximumLength
                    + " characters.");
        }

        return cleaned;
    }

    protected static Response unprocessable(String message) {
        return Response.status(422).entity(ErrorResponse.create(message)).build();
    }

    // PostgreSQL refuses a NUL in text, and characters that change the direction of text can disguise a name.
    private static String withoutControlCharacters(String text, boolean keepLineBreaks) {
        StringBuilder cleaned = new StringBuilder();
        text.codePoints()
                .filter(c -> (keepLineBreaks && c == '\n') || (!Character.isISOControl(c)
                        && Character.getType(c) != Character.FORMAT && c != 0x2028 && c != 0x2029))
                .forEach(cleaned::appendCodePoint);

        return cleaned.toString();
    }

}
