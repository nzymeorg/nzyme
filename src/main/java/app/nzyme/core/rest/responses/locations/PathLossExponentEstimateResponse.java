package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "The path loss exponent of a floor as estimated from the access points that are placed on it.")
@AutoValue
public abstract class PathLossExponentEstimateResponse {

    @Schema(description = "The estimated path loss exponent. Null if the recordings of the placed access points are "
            + "too few or too far off each other to tell.", nullable = true)
    @JsonProperty("estimate")
    @Nullable
    public abstract Double estimate();

    @Schema(description = "By how much the estimate may be off, as one standard error. Null without an estimate.",
            nullable = true)
    @JsonProperty("uncertainty")
    @Nullable
    public abstract Double uncertainty();

    @Schema(description = "Number of places of access points on the floor that the estimate is from.")
    @JsonProperty("access_points")
    public abstract int accessPoints();

    @Schema(description = "Number of taps that the estimate is from.")
    @JsonProperty("taps")
    public abstract int taps();

    @Schema(description = "Why there is no estimate: NO_ACCESS_POINTS if no access point with BSSIDs is placed on the "
            + "floor, TOO_FEW_RECORDINGS if fewer pairs of access points and taps than required recorded each other, "
            + "NOT_CLEAR if the recordings do not agree well enough, NOT_AVAILABLE if reading the recordings failed. "
            + "Null with an estimate.", nullable = true,
            allowableValues = {"NO_ACCESS_POINTS", "TOO_FEW_RECORDINGS", "NOT_CLEAR", "NOT_AVAILABLE"})
    @JsonProperty("reason")
    @Nullable
    public abstract String reason();

    @Schema(description = "Number of pairs of access points and taps with a recording that are far enough apart to count.")
    @JsonProperty("pairs")
    public abstract int pairs();

    @Schema(description = "Number of pairs that an estimate needs.")
    @JsonProperty("pairs_required")
    public abstract int pairsRequired();

    public static PathLossExponentEstimateResponse create(@Nullable Double estimate, @Nullable Double uncertainty,
                                                          int accessPoints, int taps, @Nullable String reason,
                                                          int pairs, int pairsRequired) {
        return new AutoValue_PathLossExponentEstimateResponse(estimate, uncertainty, accessPoints, taps, reason, pairs,
                pairsRequired);
    }

}
