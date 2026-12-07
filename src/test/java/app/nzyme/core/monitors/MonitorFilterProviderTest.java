package app.nzyme.core.monitors;

import app.nzyme.core.util.filters.Filter;
import app.nzyme.core.util.filters.FilterGroup;
import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.FilterScope;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.Filters;
import org.testng.annotations.Test;

import java.util.List;

import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertThrows;

public class MonitorFilterProviderTest {

    private static final Filter PORT = Filter.create("destination_port", FilterOperator.EQUALS_NUMERIC, 22L, 22L);
    private static final Filter DURATION = Filter.create("duration", FilterOperator.GREATER_THAN, 5L, 5L);

    private static void validate(MonitorType type, FilterGroup root) {
        FilterSql.generate(Filters.create(root, FilterScope.none()), MonitorEvaluation.filterProvider(type));
    }

    @Test
    public void testEveryMonitorTypeHasTheFiltersOfItsList() {
        for (MonitorType type : MonitorType.values()) {
            assertNotNull(MonitorEvaluation.filterProvider(type));
        }
    }

    @Test
    public void testFiltersTheListOfTheTypeRefusesAreRefused() {
        validate(MonitorType.ETHERNET_L4_SESSION, FilterGroup.and(List.of(PORT, DURATION)));

        assertThrows(IllegalArgumentException.class,
                () -> validate(MonitorType.ETHERNET_L4_SESSION, FilterGroup.or(List.of(PORT, DURATION))));
        assertThrows(IllegalArgumentException.class,
                () -> validate(MonitorType.BLUETOOTH_DEVICE, FilterGroup.and(List.of(PORT))));
    }

}
