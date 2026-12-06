package app.nzyme.core.database.generic;

import java.util.Collections;
import java.util.List;

public record AggregationPage<T>(List<T> results, long total) {

    public static <T> AggregationPage<T> empty() {
        return new AggregationPage<>(Collections.emptyList(), 0);
    }

}
