package app.nzyme.core.rest.responses.ethernet.snmp;

import app.nzyme.core.rest.responses.ethernet.L4AddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

@AutoValue
public abstract class SNMPPairDetailsResponse {

    @JsonProperty("pair_key")
    public abstract String pairKey();

    @JsonProperty("manager")
    public abstract L4AddressResponse manager();

    @JsonProperty("agent")
    public abstract L4AddressResponse agent();

    @Schema(description = "Communication, or Engine ID Probe for messages of version 3 that ask an agent for its "
            + "engine ID without a user name. Managers send these before their first request, and scanners send them "
            + "to learn what a device is.")
    @JsonProperty("type")
    public abstract String type();

    @Schema(description = "SNMP version: 1, 2c or 3.")
    @JsonProperty("version")
    public abstract String version();

    @Nullable
    @Schema(description = "Default or Custom. Not set for version 3.")
    @JsonProperty("community_type")
    public abstract String communityType();

    @Nullable
    @Schema(description = "The community if it is a well-known default, and Custom for every other community. "
            + "Communities that somebody chose are not stored. Not set for version 3.")
    @JsonProperty("community")
    public abstract String community();

    @Nullable
    @JsonProperty("user_name")
    public abstract String userName();

    @Nullable
    @Schema(description = "noAuthNoPriv, authNoPriv or authPriv. Only set for version 3.")
    @JsonProperty("security_level")
    public abstract String securityLevel();

    @Nullable
    @JsonProperty("engine_id")
    public abstract String engineId();

    @Nullable
    @Schema(description = "The name the agent gave for itself in an answer that could be read.")
    @JsonProperty("system_name")
    public abstract String systemName();

    @Nullable
    @Schema(description = "The description the agent gave for itself in an answer that could be read.")
    @JsonProperty("system_description")
    public abstract String systemDescription();

    @JsonProperty("read_requests")
    public abstract long readRequests();

    @JsonProperty("write_requests")
    public abstract long writeRequests();

    @JsonProperty("responses")
    public abstract long responses();

    @JsonProperty("error_responses")
    public abstract long errorResponses();

    @JsonProperty("notifications")
    public abstract long notifications();

    @Schema(description = "All messages of the pair, including encrypted ones that are in no other count.")
    @JsonProperty("messages")
    public abstract long messages();

    @JsonProperty("bytes_count")
    public abstract long bytesCount();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    public static SNMPPairDetailsResponse create(String pairKey, L4AddressResponse manager, L4AddressResponse agent, String type, String version, String communityType, String community, String userName, String securityLevel, String engineId, String systemName, String systemDescription, long readRequests, long writeRequests, long responses, long errorResponses, long notifications, long messages, long bytesCount, DateTime firstSeen, DateTime lastSeen) {
        return new AutoValue_SNMPPairDetailsResponse(pairKey, manager, agent, type, version, communityType, community, userName, securityLevel, engineId, systemName, systemDescription, readRequests, writeRequests, responses, errorResponses, notifications, messages, bytesCount, firstSeen, lastSeen);
    }

}
