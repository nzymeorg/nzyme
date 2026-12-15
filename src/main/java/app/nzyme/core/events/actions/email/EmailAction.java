package app.nzyme.core.events.actions.email;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.events.actions.Action;
import app.nzyme.core.events.actions.ActionExecutionResult;
import app.nzyme.core.events.types.DetectionEvent;
import app.nzyme.core.events.types.SystemEvent;
import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.integrations.smtp.SMTPConfigurationRegistryKeys;
import app.nzyme.core.util.Tools;
import app.nzyme.plugin.RegistryCryptoException;
import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import freemarker.template.TemplateExceptionHandler;
import jakarta.annotation.Nullable;
import jakarta.mail.Message;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.simplejavamail.api.email.EmailPopulatingBuilder;
import org.simplejavamail.api.email.Recipient;
import org.simplejavamail.api.mailer.Mailer;
import org.simplejavamail.api.mailer.config.TransportStrategy;
import org.simplejavamail.email.EmailBuilder;
import org.simplejavamail.mailer.MailerBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;

public class EmailAction implements Action {

    private static final Logger LOG = LogManager.getLogger(EmailAction.class);

    public static final int MAX_RECEIVERS = 100;
    public static final int MAX_RECEIVER_ADDRESS_LENGTH = 254;

    private static final String TEST_EMAIL_TITLE = "Test Email";
    private static final String TEST_EMAIL_DETAILS = "This email was sent to test the SMTP configuration of Nzyme. "
            + "Emails for system events and alerts are sent with the same configuration.";

    private final EmailActionConfiguration configuration;
    private final String fromAddress;
    @Nullable
    private final URI webInterfaceUrl;

    private final Mailer mailer;
    private final freemarker.template.Configuration templateConfig;

    public EmailAction(NzymeNode nzyme, EmailActionConfiguration configuration) {
        this(nzyme, configuration, null);
    }

    public EmailAction(NzymeNode nzyme, EmailActionConfiguration configuration, @Nullable Integer sessionTimeoutMillis) {
        this.configuration = configuration;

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

        String password;
        try {
            password = nzyme.getDatabaseCoreRegistry()
                    .getEncryptedValueOrNull(SMTPConfigurationRegistryKeys.PASSWORD.key());
        } catch (RegistryCryptoException e) {
            throw new RuntimeException(e);
        }

        this.fromAddress = nzyme.getDatabaseCoreRegistry()
                .getValueOrNull(SMTPConfigurationRegistryKeys.FROM_ADDRESS.key());

        if (Strings.isNullOrEmpty(transportStrategy) ||
                Strings.isNullOrEmpty(hostname) ||
                port == null ||
                Strings.isNullOrEmpty(username) ||
                Strings.isNullOrEmpty(password) ||
                Strings.isNullOrEmpty(this.fromAddress)) {
            throw new IncompleteConfigurationException();
        }

        this.webInterfaceUrl = parseWebInterfaceUrl(nzyme.getDatabaseCoreRegistry()
                .getValueOrNull(SMTPConfigurationRegistryKeys.WEB_INTERFACE_URL.key()));

        TransportStrategy parsedTransportStrategy;
        switch (transportStrategy) {
            case "SMTP":
                parsedTransportStrategy = TransportStrategy.SMTP;
                break;
            case "SMTP TLS":
                parsedTransportStrategy = TransportStrategy.SMTP_TLS;
                break;
            case "SMTPS":
                parsedTransportStrategy = TransportStrategy.SMTPS;
                break;
            default:
                throw new RuntimeException("Unknown/Invalid transport strategy.");
        }

        var mailerBuilder = MailerBuilder
                .withSMTPServer(hostname, port, username, password)
                .withTransportStrategy(parsedTransportStrategy)
                .clearEmailValidator();

        if (sessionTimeoutMillis != null) {
            mailerBuilder.withSessionTimeout(sessionTimeoutMillis);
        }

        this.mailer = mailerBuilder.buildMailer();

        // Set up template engine.
        this.templateConfig = new freemarker.template.Configuration(freemarker.template.Configuration.VERSION_2_3_30);
        this.templateConfig.setClassForTemplateLoading(this.getClass(), "/");
        this.templateConfig.setDefaultEncoding("UTF-8");
        this.templateConfig.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        this.templateConfig.setLogTemplateExceptions(false);
        this.templateConfig.setWrapUncheckedExceptions(true);
        this.templateConfig.setFallbackOnNullLoopVariable(false);
    }

    @Override
    public ActionExecutionResult execute(SystemEvent event) {
        LOG.info("Executing [{}] for event type [{}].", this.getClass().getCanonicalName(), event.type());

        try {
            send(
                    configuration.subjectPrefix() + " " + buildSubject(event.type()),
                    buildPlainTextBody(event),
                    buildHTMLTextBody(event)
            );
        } catch(Exception e) {
            LOG.error("Could not send Email.", e);
            return ActionExecutionResult.FAILURE;
        }

        return ActionExecutionResult.SUCCESS;
    }

    @Override
    public ActionExecutionResult execute(DetectionEvent event) {
        LOG.info("Executing [{}] for event type [{}].", this.getClass().getCanonicalName(), event.detectionType());

        try {
            if (configuration.receivers().isEmpty()) {
                return ActionExecutionResult.SUCCESS;
            }

            send(
                    configuration.subjectPrefix() + " " + buildSubject(event.detectionType()),
                    buildPlainTextBody(event),
                    buildHTMLTextBody(event)
            );
        } catch(Exception e) {
            LOG.error("Could not send Email.", e);
            return ActionExecutionResult.FAILURE;
        }

        return ActionExecutionResult.SUCCESS;
    }

    public void sendTestEmail() throws Exception {
        Link link = webInterfaceLink();

        send(
                configuration.subjectPrefix() + " " + TEST_EMAIL_TITLE,
                TEST_EMAIL_TITLE + "\n\n" + TEST_EMAIL_DETAILS + (link == null ? "" : "\n\n" + link.plainText()),
                renderHTML("Test", TEST_EMAIL_TITLE, TEST_EMAIL_DETAILS, Map.of(), link)
        );
    }

    public static boolean isValidReceiver(@Nullable String address) {
        return address != null && address.length() <= MAX_RECEIVER_ADDRESS_LENGTH && Tools.isValidEmailAddress(address);
    }

    private void send(String subject, String plainText, @Nullable String htmlText) throws IOException {
        List<Recipient> recipients = Lists.newArrayList();
        for (String receiverAddress : configuration.receivers()) {
            // Actions stored before receivers were validated can hold anything.
            if (isValidReceiver(receiverAddress)) {
                recipients.add(new Recipient(receiverAddress, receiverAddress, Message.RecipientType.TO, null));
            }
        }

        if (recipients.size() < configuration.receivers().size()) {
            LOG.warn("Skipping [{}] invalid receiver addresses of email action.",
                    configuration.receivers().size() - recipients.size());
        }

        if (recipients.isEmpty()) {
            throw new IllegalStateException("Email action has no valid receiver address.");
        }

        EmailPopulatingBuilder email = EmailBuilder.startingBlank()
                .withRecipients(recipients)
                .from(this.fromAddress)
                .withSubject(subject)
                .withPlainText(plainText);

        if (htmlText != null) {
            email.withHTMLText(htmlText)
                    .withEmbeddedImage("logo", loadResourceFile("email/logo.png"), "image/png");
        }

        mailer.sendMail(email.buildEmail());
    }

    private String buildSubject(DetectionType detectionType) {
        return "Detection Event: " + detectionType.getTitle();
    }

    private String buildSubject(SystemEventType eventType) {
        return "System Event: " + eventType.getHumanReadableName();
    }

    private String buildPlainTextBody(SystemEvent event) {
        SystemEventType eventType = event.type();
        Link link = webInterfaceLink();

        String b = "System Event: " + eventType.getHumanReadableName() + " [" + eventType.name() + "]\n\n"
                + untrusted(event.details()) + "\n\n"
                + "Event Timestamp: " + formatTimestamp(event.timestamp())
                + (link == null ? "" : "\n" + link.plainText());

        return b;
    }

    private String buildPlainTextBody(DetectionEvent event) {
        DetectionType detectionType = event.detectionType();
        Link link = alertLink(event);

        String b = "Detection Event: " + detectionType.getTitle() + " [" + detectionType.name() + "]\n\n"
                + untrusted(event.details()) + "\n\n"
                + (Strings.isNullOrEmpty(event.locationName()) ? "" : "Location: " + untrusted(event.locationName()) + "\n")
                + "Event Timestamp: " + formatTimestamp(event.timestamp())
                + (link == null ? "" : "\n" + link.plainText());

        return b;
    }

    @Nullable
    private String buildHTMLTextBody(SystemEvent event) {
        try {
            Map<String, String> facts = Maps.newLinkedHashMap();
            facts.put("Time", formatTimestamp(event.timestamp()));

            return renderHTML("System Event", event.type().getHumanReadableName(), untrusted(event.details()),
                    facts, webInterfaceLink());
        } catch(Exception e) {
            LOG.error("Could not build HTML text body.", e);
            return null;
        }
    }

    @Nullable
    private String buildHTMLTextBody(DetectionEvent event) {
        try {
            Map<String, String> facts = Maps.newLinkedHashMap();
            if (!Strings.isNullOrEmpty(event.locationName())) {
                facts.put("Location", untrusted(event.locationName()));
            }
            facts.put("Time", formatTimestamp(event.timestamp()));

            return renderHTML("Detection Event", event.detectionType().getTitle(), untrusted(event.details()),
                    facts, alertLink(event));
        } catch(Exception e) {
            LOG.error("Could not build HTML text body.", e);
            return null;
        }
    }

    private String renderHTML(String label, String title, String details, Map<String, String> facts, @Nullable Link link)
            throws IOException, TemplateException {
        Map<String, Object> parameters = Maps.newHashMap();
        parameters.put("label", label);
        parameters.put("title", title);
        parameters.put("details", details);
        parameters.put("facts", facts);
        parameters.put("button_label", link == null ? null : link.buttonLabel());
        parameters.put("button_url", link == null ? null : link.url());

        StringWriter out = new StringWriter();
        Template template = this.templateConfig.getTemplate("email/notification.ftlh");
        template.process(parameters, out);
        return out.toString();
    }

    private static String untrusted(@Nullable String text) {
        return Tools.defangLinks(Strings.nullToEmpty(text));
    }

    private record Link(String name, String buttonLabel, String url) {
        String plainText() {
            return name + ": " + url;
        }
    }

    @Nullable
    private Link webInterfaceLink() {
        return this.webInterfaceUrl == null
                ? null : new Link("Web Interface", "Open Web Interface", this.webInterfaceUrl.toString());
    }

    @Nullable
    private Link alertLink(DetectionEvent event) {
        if (this.webInterfaceUrl == null) {
            return null;
        }

        try {
            String path = Strings.nullToEmpty(this.webInterfaceUrl.getPath());
            while (path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }

            // Follows ApiRoutes.ALERTS.DETAILS of the web interface.
            return new Link("Alert", "Open Alert", new URI(this.webInterfaceUrl.getScheme(),
                    this.webInterfaceUrl.getAuthority(), path + "/alerts/show/" + event.alertId(), null, null).toString());
        } catch (URISyntaxException e) {
            return webInterfaceLink();
        }
    }

    @Nullable
    private static URI parseWebInterfaceUrl(@Nullable String url) {
        if (Strings.isNullOrEmpty(url)) {
            return null;
        }

        try {
            URI uri = new URI(url.trim());
            if (uri.getHost() != null
                    && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                return uri;
            }
        } catch (URISyntaxException ignored) { }

        LOG.warn("Web interface URL of the SMTP configuration is not an HTTP or HTTPS URL. Emails are sent without a link.");
        return null;
    }

    private static String formatTimestamp(DateTime timestamp) {
        return timestamp.withZone(DateTimeZone.UTC).toString("yyyy-MM-dd HH:mm:ss 'UTC'");
    }

    public static final class IncompleteConfigurationException extends RuntimeException {
        public IncompleteConfigurationException() {
            super("Incomplete SMTP configuration. Cannot create Email action.");
        }
    }

    private byte[] loadResourceFile(String filename) throws IOException {
        //noinspection UnstableApiUsage
        InputStream resource = getClass().getClassLoader().getResourceAsStream(filename);
        if (resource == null) {
            throw new RuntimeException("Couldn't load resource file: " + filename);
        }

        //noinspection UnstableApiUsage
        return resource.readAllBytes();
    }

}
