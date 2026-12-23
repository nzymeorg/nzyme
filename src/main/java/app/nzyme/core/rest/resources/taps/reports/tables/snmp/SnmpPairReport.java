package app.nzyme.core.rest.resources.taps.reports.tables.snmp;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

@AutoValue
public abstract class SnmpPairReport {

    @Nullable
    public abstract String managerAddress();
    @Nullable
    public abstract String managerMac();
    @Nullable
    public abstract String agentAddress();
    @Nullable
    public abstract String agentMac();
    @Nullable
    public abstract String version();
    @Nullable
    public abstract String communityType();
    @Nullable
    public abstract String community();
    @Nullable
    public abstract String userName();
    @Nullable
    public abstract String securityLevel();
    @Nullable
    public abstract String engineId();
    @Nullable
    public abstract String systemName();
    @Nullable
    public abstract String systemDescription();
    public abstract long readRequests();
    public abstract long writeRequests();
    public abstract long responses();
    public abstract long errorResponses();
    public abstract long notifications();
    public abstract long messages();
    public abstract long bytes();
    @Nullable
    public abstract DateTime firstSeen();
    @Nullable
    public abstract DateTime lastSeen();

    @JsonCreator
    public static SnmpPairReport create(@JsonProperty("manager_address") String managerAddress,
                                        @JsonProperty("manager_mac") String managerMac,
                                        @JsonProperty("agent_address") String agentAddress,
                                        @JsonProperty("agent_mac") String agentMac,
                                        @JsonProperty("version") String version,
                                        @JsonProperty("community_type") String communityType,
                                        @JsonProperty("community") String community,
                                        @JsonProperty("user_name") String userName,
                                        @JsonProperty("security_level") String securityLevel,
                                        @JsonProperty("engine_id") String engineId,
                                        @JsonProperty("system_name") String systemName,
                                        @JsonProperty("system_description") String systemDescription,
                                        @JsonProperty("read_requests") long readRequests,
                                        @JsonProperty("write_requests") long writeRequests,
                                        @JsonProperty("responses") long responses,
                                        @JsonProperty("error_responses") long errorResponses,
                                        @JsonProperty("notifications") long notifications,
                                        @JsonProperty("messages") long messages,
                                        @JsonProperty("bytes") long bytes,
                                        @JsonProperty("first_seen") DateTime firstSeen,
                                        @JsonProperty("last_seen") DateTime lastSeen) {
        return new AutoValue_SnmpPairReport(managerAddress, managerMac, agentAddress, agentMac, version,
                communityType, community, userName, securityLevel, engineId, systemName, systemDescription,
                readRequests, writeRequests, responses, errorResponses, notifications, messages, bytes, firstSeen,
                lastSeen);
    }

}
