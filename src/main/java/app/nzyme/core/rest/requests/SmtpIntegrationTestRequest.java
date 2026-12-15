package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "Body for sending a test email over the configured SMTP server.")
@AutoValue
public abstract class SmtpIntegrationTestRequest {

    @Nullable
    public abstract String recipient();

    @JsonCreator
    public static SmtpIntegrationTestRequest create(@Schema(description = "Email address that receives the test email. At most 254 characters.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                    @JsonProperty("recipient") String recipient) {
        return builder()
                .recipient(recipient)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_SmtpIntegrationTestRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder recipient(String recipient);

        public abstract SmtpIntegrationTestRequest build();
    }
}
