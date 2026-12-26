package app.nzyme.core.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record BanditCondition(@JsonProperty("observable") BanditObservable observable,
                              @JsonProperty("match") BanditMatchType match,
                              @JsonProperty("values") List<String> values,
                              @JsonProperty("negate") boolean negate) { }
