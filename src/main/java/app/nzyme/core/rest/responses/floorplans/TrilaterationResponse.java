package app.nzyme.core.rest.responses.floorplans;

import app.nzyme.core.rest.responses.locations.BssidAccessPointResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@AutoValue
public abstract class TrilaterationResponse {

    @JsonProperty("location_id")
    public abstract UUID locationId();

    @JsonProperty("location_name")
    public abstract String locationName();

    @Schema(description = "The floor the source is most likely on. Null if the location has no floor that a tap "
            + "recorded the source on.", nullable = true)
    @Nullable
    @JsonProperty("floor_id")
    public abstract UUID floorId();

    @Schema(description = "One position for the whole time range: the middle of the positions on the floor most of "
            + "them are on. Null if no time bucket has recordings of at least three taps at different spots.",
            nullable = true)
    @Nullable
    @JsonProperty("position")
    public abstract TrilaterationPositionResponse position();

    @Schema(description = "The position per time bucket, for buckets with recordings of at least three taps at "
            + "different spots.")
    @JsonProperty("positions")
    public abstract Map<DateTime, TrilaterationPositionResponse> positions();

    @Schema(description = "Where the source was likely in the time range, per floor that was considered. Also "
            + "calculated from the recordings of fewer than three taps.")
    @JsonProperty("likelihood")
    public abstract List<TrilaterationFloorLikelihoodResponse> likelihood();

    @Schema(description = "The placed taps of the location that recorded the source, strongest first. Only taps the "
            + "calling user can access.")
    @JsonProperty("taps")
    public abstract List<TrilaterationTapResponse> taps();

    @Schema(description = "Number of taps at different spots a time bucket needs for a position.")
    @JsonProperty("taps_required")
    public abstract int tapsRequired();

    @Schema(description = "Number of time buckets with a recording of a placed tap.")
    @JsonProperty("buckets")
    public abstract int buckets();

    @Schema(description = "Estimated signal strength of the source at a distance of one meter, in dBm. Null "
            + "without a position.", nullable = true)
    @Nullable
    @JsonProperty("reference_signal_strength")
    public abstract Double referenceSignalStrength();

    @Schema(description = "Share of the positions per time bucket that are outside of what is drawn of their "
            + "floor, in percent.")
    @JsonProperty("outside_of_plan_percentage")
    public abstract double outsideOfPlanPercentage();

    @Schema(description = "True if more than 66 percent of the positions are outside of what is drawn.")
    @JsonProperty("is_outside_of_plan")
    public abstract boolean isOutsideOfPlan();

    @Schema(description = "The direction the source is in, seen from the center of the area between the taps that "
            + "recorded it, in degrees clockwise from north as set for the building. Unlike the position, it also "
            + "holds for a source outside of that area. Null without a position, if the taps are in one line, or "
            + "if the positions the source may be at lie in directions too far apart.", nullable = true)
    @Nullable
    @JsonProperty("direction")
    public abstract Double direction();

    @Schema(description = "The same direction in degrees clockwise from the upper edge of the floor plans.",
            nullable = true)
    @Nullable
    @JsonProperty("direction_on_plan")
    public abstract Double directionOnPlan();

    @Schema(description = "How far the directions of the positions the source may be at are apart, in degrees.",
            nullable = true)
    @Nullable
    @JsonProperty("direction_deviation")
    public abstract Double directionDeviation();

    @Schema(description = "How far from the center of the area between the taps the source is in that direction if "
            + "it is as strong as senders of its kind usually are, in meters. The readings do not tell the strength "
            + "of a sender, so this is an assumption, and it is what a position outside of that area is replaced "
            + "by.", nullable = true)
    @Nullable
    @JsonProperty("direction_distance")
    public abstract Double directionDistance();

    @Schema(description = "The same distance for a sender that is weaker than usual.", nullable = true)
    @Nullable
    @JsonProperty("direction_distance_minimum")
    public abstract Double directionDistanceMinimum();

    @Schema(description = "The same distance for a sender that is stronger than usual.", nullable = true)
    @Nullable
    @JsonProperty("direction_distance_maximum")
    public abstract Double directionDistanceMaximum();

    @Schema(description = "True if the position is outside of the smallest circle around the taps that recorded the "
            + "source. Positions are not reliable there. A source outside of the circle is mostly calculated to be "
            + "inside of it, so false does not mean that the source is inside.")
    @JsonProperty("is_position_outside_of_taps")
    public abstract boolean isPositionOutsideOfTaps();

    @Schema(description = "The largest number of taps that is used. If more taps recorded the source, the ones "
            + "with the strongest signal are used.")
    @JsonProperty("taps_limit")
    public abstract int tapsLimit();

    @Schema(description = "Number of taps that recorded the source and were left out because of the limit.")
    @JsonProperty("taps_omitted")
    public abstract int tapsOmitted();

    @Schema(description = "What the taps recorded of the source in every time bucket of the time range. Together "
            + "with the positions, this is what a timeline of the source is drawn from.")
    @JsonProperty("timeline")
    public abstract TrilaterationTimelineResponse timeline();

    @Schema(description = "True if an access point at the position would have to send much weaker than access points "
            + "usually do to be recorded with these signal strengths. The source is then likely further away in the "
            + "same direction, on a floor without taps or behind thick walls, and the position is not reliable. "
            + "Always false for clients, which differ too much in signal strength to tell.")
    @JsonProperty("is_sender_weaker_than_usual")
    public abstract boolean isSenderWeakerThanUsual();

    @Schema(description = "By how many dB the access points that are placed in the building with BSSIDs appeared "
            + "stronger or weaker to the taps than access points usually are, in the last hour of the time range. "
            + "What counts as a sender weaker than usual is moved by this much. Null for clients and Bluetooth "
            + "devices, and if no such access point was recorded.", nullable = true)
    @JsonProperty("sender_strength_offset")
    @Nullable
    public abstract Double senderStrengthOffset();

    @Schema(description = "Number of placed access points that the sender strength offset was told from.")
    @JsonProperty("calibration_access_points")
    public abstract int calibrationAccessPoints();

    @Schema(description = "The access point of a building that the located BSSID is assigned to. Null for clients "
            + "and for BSSIDs that are not assigned.", nullable = true)
    @Nullable
    @JsonProperty("access_point")
    public abstract BssidAccessPointResponse accessPoint();

    @Schema(description = "Distance in meters between the position and where the access point is drawn. Null if "
            + "there is no position, no access point, or if the two are not on the same floor.", nullable = true)
    @Nullable
    @JsonProperty("access_point_distance")
    public abstract Double accessPointDistance();

    @JsonProperty("generated_at")
    public abstract DateTime generatedAt();

    @JsonProperty("target_description")
    public abstract String targetDescription();

    public static Builder builder() {
        return new AutoValue_TrilaterationResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder locationId(UUID locationId);

        public abstract Builder locationName(String locationName);

        public abstract Builder floorId(UUID floorId);

        public abstract Builder position(TrilaterationPositionResponse position);

        public abstract Builder positions(Map<DateTime, TrilaterationPositionResponse> positions);

        public abstract Builder likelihood(List<TrilaterationFloorLikelihoodResponse> likelihood);

        public abstract Builder taps(List<TrilaterationTapResponse> taps);

        public abstract Builder tapsRequired(int tapsRequired);

        public abstract Builder buckets(int buckets);

        public abstract Builder referenceSignalStrength(Double referenceSignalStrength);

        public abstract Builder outsideOfPlanPercentage(double outsideOfPlanPercentage);

        public abstract Builder isOutsideOfPlan(boolean isOutsideOfPlan);

        public abstract Builder direction(Double direction);

        public abstract Builder directionOnPlan(Double directionOnPlan);

        public abstract Builder directionDeviation(Double directionDeviation);

        public abstract Builder directionDistance(Double directionDistance);

        public abstract Builder directionDistanceMinimum(Double directionDistanceMinimum);

        public abstract Builder directionDistanceMaximum(Double directionDistanceMaximum);

        public abstract Builder isPositionOutsideOfTaps(boolean isPositionOutsideOfTaps);

        public abstract Builder tapsLimit(int tapsLimit);

        public abstract Builder tapsOmitted(int tapsOmitted);

        public abstract Builder timeline(TrilaterationTimelineResponse timeline);

        public abstract Builder isSenderWeakerThanUsual(boolean isSenderWeakerThanUsual);

        public abstract Builder senderStrengthOffset(@Nullable Double senderStrengthOffset);

        public abstract Builder calibrationAccessPoints(int calibrationAccessPoints);

        public abstract Builder accessPoint(BssidAccessPointResponse accessPoint);

        public abstract Builder accessPointDistance(Double accessPointDistance);

        public abstract Builder generatedAt(DateTime generatedAt);

        public abstract Builder targetDescription(String targetDescription);

        public abstract TrilaterationResponse build();
    }

}
