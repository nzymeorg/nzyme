package app.nzyme.core.rest.responses.ethernet.snmp;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class SNMPPairsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("pairs")
    public abstract List<SNMPPairDetailsResponse> pairs();

    public static SNMPPairsListResponse create(long total, List<SNMPPairDetailsResponse> pairs) {
        return new AutoValue_SNMPPairsListResponse(total, pairs);
    }

}
