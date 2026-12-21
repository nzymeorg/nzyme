package app.nzyme.core.rest.responses.dot11.fingerprints;

import app.nzyme.core.dot11.fingerprints.FingerprintParameter;
import app.nzyme.core.dot11.fingerprints.FingerprintParameterDecoder;
import app.nzyme.core.dot11.fingerprints.FingerprintParameters;
import app.nzyme.core.dot11.fingerprints.FingerprintResolution;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class FingerprintComparisons {

    public static FingerprintComparisonResponse unknown(String left, String right, boolean leftKnown, boolean rightKnown) {
        return FingerprintComparisonResponse.create(left, right, leftKnown, rightKnown, List.of(), List.of(), null);
    }

    public static FingerprintComparisonResponse between(FingerprintParameters leftParameters,
                                                        FingerprintParameters rightParameters) {
        List<FingerprintParameterComparisonResponse> parameters = Lists.newArrayList();
        for (FingerprintParameter parameter : FingerprintParameter.values()) {
            byte[] leftValue = leftParameters.value(parameter);
            byte[] rightValue = rightParameters.value(parameter);
            boolean differs = !Arrays.equals(leftValue, rightValue);

            List<FingerprintFieldComparisonResponse> differingFields = Lists.newArrayList();
            List<String> leftOutAt = Lists.newArrayList();
            if (differs) {
                Map<String, String> leftFields = fingerprintFields(parameter, leftValue);
                Map<String, String> rightFields = fingerprintFields(parameter, rightValue);

                Map<FingerprintResolution, Map<String, String>> leftFieldsAt = Maps.newEnumMap(FingerprintResolution.class);
                Map<FingerprintResolution, Map<String, String>> rightFieldsAt = Maps.newEnumMap(FingerprintResolution.class);
                for (FingerprintResolution resolution : FingerprintResolution.values()) {
                    byte[] leftAt = leftParameters.value(parameter, resolution);
                    byte[] rightAt = rightParameters.value(parameter, resolution);
                    if (Arrays.equals(leftAt, rightAt)) {
                        leftOutAt.add(resolution.name());
                    }

                    if (leftAt != null && rightAt != null) {
                        leftFieldsAt.put(resolution, fingerprintFields(parameter, leftAt));
                        rightFieldsAt.put(resolution, fingerprintFields(parameter, rightAt));
                    }
                }

                Set<String> names = Sets.newLinkedHashSet(leftFields.keySet());
                names.addAll(rightFields.keySet());
                for (String name : names) {
                    if (!Objects.equals(leftFields.get(name), rightFields.get(name))) {
                        List<String> fieldLeftOutAt = Arrays.stream(FingerprintResolution.values())
                                .filter(resolution -> !leftFieldsAt.containsKey(resolution) || Objects.equals(
                                        leftFieldsAt.get(resolution).get(name), rightFieldsAt.get(resolution).get(name)))
                                .map(Enum::name)
                                .toList();

                        differingFields.add(FingerprintFieldComparisonResponse.create(
                                name, leftFields.get(name), rightFields.get(name), fieldLeftOutAt
                        ));
                    }
                }
            }

            parameters.add(FingerprintParameterComparisonResponse.create(
                    parameter.id(),
                    parameter.title(),
                    differs,
                    leftParameters.hexValue(parameter),
                    rightParameters.hexValue(parameter),
                    FingerprintParameterDecoder.summary(parameter, leftValue),
                    FingerprintParameterDecoder.summary(parameter, rightValue),
                    differingFields,
                    leftOutAt
            ));
        }

        List<FingerprintResolutionComparisonResponse> resolutions = Lists.newArrayList();
        for (FingerprintResolution resolution : FingerprintResolution.values()) {
            resolutions.add(FingerprintResolutionComparisonResponse.create(
                    resolution.name(),
                    resolution.title(),
                    leftParameters.fingerprint(resolution),
                    rightParameters.fingerprint(resolution),
                    leftParameters.matches(rightParameters, resolution),
                    resolution.excluded().stream().map(FingerprintComparisons::reference).toList(),
                    FingerprintExcludedFieldsResponse.of(resolution)
            ));
        }

        return FingerprintComparisonResponse.create(
                leftParameters.fingerprint(FingerprintResolution.HIGH),
                rightParameters.fingerprint(FingerprintResolution.HIGH),
                true,
                true,
                parameters,
                resolutions,
                leftParameters.shareable() + "\n" + rightParameters.shareable()
        );
    }

    private static FingerprintParameterReferenceResponse reference(FingerprintParameter parameter) {
        return FingerprintParameterReferenceResponse.create(parameter.id(), parameter.title());
    }

    private static Map<String, String> fingerprintFields(FingerprintParameter parameter, byte[] value) {
        Map<String, String> fields = Maps.newLinkedHashMap();
        for (FingerprintParameterDecoder.Field field : FingerprintParameterDecoder.fields(parameter, value)) {
            fields.putIfAbsent(field.name(), field.value());
        }

        return fields;
    }

}
