package app.nzyme.core.rest.resources.system.integrations;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Optional;
import java.util.List;
import com.google.common.base.Strings;
import app.nzyme.core.registry.RegistryChangeValidator;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.events.actions.email.EmailAction;
import app.nzyme.core.events.actions.email.EmailActionConfiguration;
import app.nzyme.core.integrations.smtp.SMTPConfigurationRegistryKeys;
import app.nzyme.core.rest.requests.SmtpIntegrationConfigurationUpdateRequest;
import app.nzyme.core.rest.requests.SmtpIntegrationTestRequest;
import app.nzyme.core.rest.responses.system.configuration.SmtpConfigurationResponse;
import app.nzyme.core.rest.responses.system.configuration.SmtpTestResponse;
import app.nzyme.plugin.RegistryCryptoException;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryResponse;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryValueType;
import app.nzyme.plugin.rest.configuration.EncryptedConfigurationEntryResponse;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Nullable;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Path("/api/system/integrations/smtp")
@RESTSecured(PermissionLevel.SUPERADMINISTRATOR)
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Integrations", description = "Configuration of the services Nzyme talks to, for example the SMTP server "
        + "it uses to send system and alert emails. Integrations are configured for the whole cluster and not per "
        + "tenant.")
public class SmtpIntegrationResource {

    private static final Logger LOG = LogManager.getLogger(SmtpIntegrationResource.class);

    private static final int TEST_SESSION_TIMEOUT_MILLIS = 15_000;
    private static final int TEST_DEADLINE_SECONDS = 60;
    private static final int MAX_TEST_ERROR_LENGTH = 1_000;

    private static final Semaphore TEST_PERMIT = new Semaphore(1);

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/configuration")
    @Operation(operationId = "findSmtpConfiguration", summary = "Get SMTP configuration",
            description = "Returns the SMTP settings Nzyme uses to send emails, including the current value, the "
                    + "default value and the validation constraints of every setting. The password is never returned. "
                    + "The response only tells you whether a password is stored. Requires super administrator "
                    + "permissions.")
    @ApiResponse(responseCode = "200", description = "Configuration found.",
            content = @Content(schema = @Schema(implementation = SmtpConfigurationResponse.class)))
    @ApiResponse(responseCode = "500", description = "The stored password could not be decrypted.", content = @Content)
    public Response getSmtpConfiguration() {
        String transportStrategy = nzyme.getDatabaseCoreRegistry()
                .getValueOrNull(SMTPConfigurationRegistryKeys.TRANSPORT_STRATEGY.key());

        String hostname = nzyme.getDatabaseCoreRegistry()
                .getValueOrNull(SMTPConfigurationRegistryKeys.HOST.key());

        Integer port = nzyme.getDatabaseCoreRegistry()
                .getValue(SMTPConfigurationRegistryKeys.PORT.key())
                .map(Integer::parseInt)
                .orElse(null);

        String username = nzyme.getDatabaseCoreRegistry()
                .getValueOrNull(SMTPConfigurationRegistryKeys.USERNAME.key());

        String fromAddress = nzyme.getDatabaseCoreRegistry()
                .getValueOrNull(SMTPConfigurationRegistryKeys.FROM_ADDRESS.key());

        String webInterfaceUrl = nzyme.getDatabaseCoreRegistry()
                .getValueOrNull(SMTPConfigurationRegistryKeys.WEB_INTERFACE_URL.key());

        boolean passwordIsSet;
        try {
            passwordIsSet = nzyme.getDatabaseCoreRegistry()
                    .getEncryptedValue(SMTPConfigurationRegistryKeys.PASSWORD.key())
                    .isPresent();
        } catch(RegistryCryptoException e) {
            LOG.error("Could not decrypt encrypted registry value.", e);
            return Response.serverError().build();
        }

        SmtpConfigurationResponse config = SmtpConfigurationResponse.create(
                ConfigurationEntryResponse.create(
                        SMTPConfigurationRegistryKeys.TRANSPORT_STRATEGY.key(),
                        "Transport Strategy",
                        transportStrategy,
                        ConfigurationEntryValueType.ENUM_STRINGS,
                        SMTPConfigurationRegistryKeys.TRANSPORT_STRATEGY.defaultValue().orElse(null),
                        SMTPConfigurationRegistryKeys.TRANSPORT_STRATEGY.requiresRestart(),
                        SMTPConfigurationRegistryKeys.TRANSPORT_STRATEGY.constraints().orElse(Collections.emptyList()),
                        "smtp-config"
                ),
                ConfigurationEntryResponse.create(
                        SMTPConfigurationRegistryKeys.HOST.key(),
                        "Hostname",
                        hostname,
                        ConfigurationEntryValueType.STRING,
                        SMTPConfigurationRegistryKeys.HOST.defaultValue().orElse(null),
                        SMTPConfigurationRegistryKeys.HOST.requiresRestart(),
                        SMTPConfigurationRegistryKeys.HOST.constraints().orElse(Collections.emptyList()),
                        "smtp-config"
                ),
                ConfigurationEntryResponse.create(
                        SMTPConfigurationRegistryKeys.PORT.key(),
                        "Port",
                        port,
                        ConfigurationEntryValueType.NUMBER,
                        SMTPConfigurationRegistryKeys.PORT.defaultValue().orElse(null),
                        SMTPConfigurationRegistryKeys.PORT.requiresRestart(),
                        SMTPConfigurationRegistryKeys.PORT.constraints().orElse(Collections.emptyList()),
                        "smtp-config"
                ),
                ConfigurationEntryResponse.create(
                        SMTPConfigurationRegistryKeys.USERNAME.key(),
                        "Username",
                        username,
                        ConfigurationEntryValueType.STRING,
                        SMTPConfigurationRegistryKeys.USERNAME.defaultValue().orElse(null),
                        SMTPConfigurationRegistryKeys.USERNAME.requiresRestart(),
                        SMTPConfigurationRegistryKeys.USERNAME.constraints().orElse(Collections.emptyList()),
                        "smtp-config"
                ),
                EncryptedConfigurationEntryResponse.create(
                        SMTPConfigurationRegistryKeys.PASSWORD.key(),
                        "Password",
                        passwordIsSet,
                        ConfigurationEntryValueType.STRING_ENCRYPTED,
                        SMTPConfigurationRegistryKeys.PASSWORD.requiresRestart(),
                        SMTPConfigurationRegistryKeys.PASSWORD.constraints().orElse(Collections.emptyList()),
                        "smtp-config"
                ),
                ConfigurationEntryResponse.create(
                        SMTPConfigurationRegistryKeys.FROM_ADDRESS.key(),
                        "From Address",
                        fromAddress,
                        ConfigurationEntryValueType.STRING,
                        SMTPConfigurationRegistryKeys.FROM_ADDRESS.defaultValue().orElse(null),
                        SMTPConfigurationRegistryKeys.FROM_ADDRESS.requiresRestart(),
                        SMTPConfigurationRegistryKeys.FROM_ADDRESS.constraints().orElse(Collections.emptyList()),
                        "smtp-config"
                ),
                ConfigurationEntryResponse.create(
                        SMTPConfigurationRegistryKeys.WEB_INTERFACE_URL.key(),
                        "URL of Nzyme Web Interface",
                        webInterfaceUrl,
                        ConfigurationEntryValueType.STRING,
                        SMTPConfigurationRegistryKeys.WEB_INTERFACE_URL.defaultValue().orElse(null),
                        SMTPConfigurationRegistryKeys.WEB_INTERFACE_URL.requiresRestart(),
                        SMTPConfigurationRegistryKeys.WEB_INTERFACE_URL.constraints().orElse(Collections.emptyList()),
                        "smtp-config"
                )
        );

        return Response.ok(config).build();
    }

    @PUT
    @Path("/configuration")
    @Operation(operationId = "updateSmtpConfiguration", summary = "Update SMTP configuration",
            description = "Each submitted value is validated against the constraints of its configuration key before "
                    + "it is stored. The password is stored encrypted. Requires super administrator permissions.")
    @ApiResponse(responseCode = "200", description = "Configuration updated.", content = @Content)
    @ApiResponse(responseCode = "422", description = "No changes were submitted, or a value failed validation.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The password could not be encrypted.", content = @Content)
    public Response updateSmtpConfiguration(@RequestBody(description = "Configuration keys and their new values.", required = true, content = @Content(mediaType = "application/json"))
                                            SmtpIntegrationConfigurationUpdateRequest ur) {
        if (ur.change().isEmpty()) {
            LOG.info("Empty configuration parameters.");
            return Response.status(422).build();
        }

        Optional<List<RegistryChangeValidator.Change>> changes = RegistryChangeValidator
                .allowing(SMTPConfigurationRegistryKeys.TRANSPORT_STRATEGY,
                        SMTPConfigurationRegistryKeys.HOST,
                        SMTPConfigurationRegistryKeys.PORT,
                        SMTPConfigurationRegistryKeys.USERNAME,
                        SMTPConfigurationRegistryKeys.FROM_ADDRESS,
                        SMTPConfigurationRegistryKeys.WEB_INTERFACE_URL)
                .allowingEncrypted(SMTPConfigurationRegistryKeys.PASSWORD)
                .validate(ur.change());

        if (changes.isEmpty()) {
            return Response.status(422).build();
        }

        for (RegistryChangeValidator.Change c : changes.get()) {
            if (c.encrypted()) {
                try {
                    nzyme.getDatabaseCoreRegistry().setEncryptedValue(c.key(), c.value());
                } catch (RegistryCryptoException e) {
                    return Response.serverError().build();
                }
            } else {
                nzyme.getDatabaseCoreRegistry().setValue(c.key(), c.value());
            }
        }

        return Response.ok().build();
    }

    @POST
    @Path("/test")
    @Operation(operationId = "sendSmtpTestEmail", summary = "Send a test email",
            description = "Sends a test email to the recipient over the stored SMTP configuration, the same way "
                    + "emails for system events and alerts are sent. The email is sent by the node that answers "
                    + "the request, and that node runs one test at a time. A test is ended when the SMTP server "
                    + "stays silent for 15 seconds or when the test takes longer than 60 seconds. A failed test is "
                    + "not an error of the request: the response tells if the email was sent and why not. Requires "
                    + "super administrator permissions.")
    @ApiResponse(responseCode = "200", description = "The test was run.",
            content = @Content(schema = @Schema(implementation = SmtpTestResponse.class)))
    @ApiResponse(responseCode = "422", description = "The recipient is missing, longer than 254 characters or not a valid email address.", content = @Content)
    @ApiResponse(responseCode = "429", description = "Another test is running on this node.", content = @Content)
    public Response sendTestEmail(@RequestBody(description = "Recipient of the test email.", required = true, content = @Content(mediaType = "application/json"))
                                  SmtpIntegrationTestRequest req) {
        if (req == null || !EmailAction.isValidReceiver(req.recipient())) {
            return Response.status(422).build();
        }

        if (!TEST_PERMIT.tryAcquire()) {
            return Response.status(Response.Status.TOO_MANY_REQUESTS).build();
        }

        FutureTask<SmtpTestResponse> test = new FutureTask<>(() -> runTest(req.recipient()));
        try {
            // The permit is released by the thread that sends: a test that ran into the deadline may still be ending.
            Thread.ofVirtual().name("smtp-test").start(() -> {
                try {
                    test.run();
                } finally {
                    TEST_PERMIT.release();
                }
            });
        } catch (Throwable t) {
            TEST_PERMIT.release();
            throw t;
        }

        try {
            return Response.ok(test.get(TEST_DEADLINE_SECONDS, TimeUnit.SECONDS)).build();
        } catch (TimeoutException e) {
            // Interrupting a virtual thread closes the socket it waits on. A platform thread would stay blocked.
            test.cancel(true);
            LOG.warn("SMTP test email was not sent: No result after [{}] seconds.", TEST_DEADLINE_SECONDS);
            return Response.ok(SmtpTestResponse.create(false, "The test was ended after " + TEST_DEADLINE_SECONDS
                    + " seconds. The SMTP server answers too slowly.")).build();
        } catch (InterruptedException e) {
            test.cancel(true);
            Thread.currentThread().interrupt();
            return Response.serverError().build();
        } catch (ExecutionException e) {
            LOG.error("Could not run SMTP test.", e);
            return Response.serverError().build();
        }
    }

    private SmtpTestResponse runTest(String recipient) {
        try {
            LOG.info("Sending SMTP test email to [{}].", recipient);

            new EmailAction(
                    nzyme,
                    EmailActionConfiguration.create("[Nzyme]", List.of(recipient)),
                    TEST_SESSION_TIMEOUT_MILLIS
            ).sendTestEmail();

            return SmtpTestResponse.create(true, null);
        } catch (EmailAction.IncompleteConfigurationException e) {
            return SmtpTestResponse.create(false, "The SMTP configuration is incomplete.");
        } catch (Exception e) {
            String error = describeTestError(e);
            if (error == null) {
                LOG.warn("SMTP test email was not sent.", e);
                return SmtpTestResponse.create(false, "The email could not be sent. The Nzyme log has the details.");
            }

            // Not the exception: its messages carry what the SMTP server sent, unfiltered.
            LOG.warn("SMTP test email was not sent: {}", error.replace('\n', ' '));
            return SmtpTestResponse.create(false, error);
        }
    }

    @Nullable
    private String describeTestError(Exception e) {
        Throwable t = e.getCause() == null ? e : e.getCause();

        List<String> messages = new ArrayList<>();
        boolean timedOut = false;
        for (int depth = 0; t != null && depth < 10; depth++, t = t.getCause()) {
            timedOut = timedOut || t instanceof SocketTimeoutException;

            if (t.getMessage() == null || t.getMessage().isBlank()) {
                continue;
            }

            String message = t.getMessage().codePoints()
                    .map(c -> c != '\n' && (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT) ? ' ' : c)
                    .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                    .toString().trim();

            // A message that is only a value, like the host name of an UnknownHostException.
            if (!message.contains(" ")) {
                message = t.getClass().getSimpleName() + ": " + message;
            }

            String candidate = message;
            if (messages.stream().noneMatch(m -> m.contains(candidate))) {
                messages.add(message);
            }
        }

        if (messages.isEmpty()) {
            return null;
        }

        if (timedOut) {
            messages.add("The SMTP server did not answer within " + (TEST_SESSION_TIMEOUT_MILLIS / 1000)
                    + " seconds. Check hostname, port and transport strategy.");
        }

        String description = redactPassword(String.join("\n", messages));
        return description.length() > MAX_TEST_ERROR_LENGTH
                ? description.substring(0, MAX_TEST_ERROR_LENGTH) : description;
    }

    // Some servers repeat what they could not process, which can be the encoded credentials.
    private String redactPassword(String text) {
        String password;
        try {
            password = nzyme.getDatabaseCoreRegistry()
                    .getEncryptedValueOrNull(SMTPConfigurationRegistryKeys.PASSWORD.key());
        } catch (RegistryCryptoException e) {
            return text;
        }

        if (Strings.isNullOrEmpty(password)) {
            return text;
        }

        String username = Strings.nullToEmpty(nzyme.getDatabaseCoreRegistry()
                .getValueOrNull(SMTPConfigurationRegistryKeys.USERNAME.key()));
        Base64.Encoder base64 = Base64.getEncoder();

        return text
                .replace(base64.encodeToString(("\0" + username + "\0" + password).getBytes(StandardCharsets.UTF_8)), "[password]")
                .replace(base64.encodeToString(password.getBytes(StandardCharsets.UTF_8)), "[password]")
                .replace(password, "[password]");
    }

}
