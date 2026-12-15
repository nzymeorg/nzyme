package app.nzyme.core.rest.responses.system.configuration;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class SmtpTestResponse {

    @Schema(description = "True if the SMTP server accepted the test email. This does not confirm delivery to the "
            + "mailbox of the recipient.")
    @JsonProperty("sent")
    public abstract boolean sent();

    @Schema(description = "Why the test email was not sent, including the answer of the SMTP server if there was one. "
            + "At most 1,000 characters. Null if the email was sent.", nullable = true)
    @JsonProperty("error")
    @Nullable
    public abstract String error();

    public static SmtpTestResponse create(boolean sent, @Nullable String error) {
        return builder()
                .sent(sent)
                .error(error)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_SmtpTestResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder sent(boolean sent);

        public abstract Builder error(String error);

        public abstract SmtpTestResponse build();
    }

}
