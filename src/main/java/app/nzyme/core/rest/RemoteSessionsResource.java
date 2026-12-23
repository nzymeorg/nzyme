package app.nzyme.core.rest;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.generic.L4AddressDataAddressNumberNumberAggregationResult;
import app.nzyme.core.database.generic.StringNumberNumberAggregationResult;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.ethernet.L4Type;
import app.nzyme.core.ethernet.l4.db.L4AddressData;
import app.nzyme.core.ethernet.remote.RemoteSessionQueries;
import app.nzyme.core.rest.responses.ethernet.L4AddressResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueStructureResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueType;
import app.nzyme.core.rest.responses.shared.NumericHistogramResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramValueResponse;
import app.nzyme.core.shared.db.GenericIntegerHistogramEntry;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.Filters;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.joda.time.DateTime;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public abstract class RemoteSessionsResource extends TapDataHandlingResource {

    protected record Order<T>(T column, OrderDirection direction) { }

    // Empty when the request names a column or direction that does not exist.
    protected static <T extends Enum<T>> Optional<Order<T>> order(Class<T> columns,
                                                                 T defaultColumn,
                                                                 @Nullable String column,
                                                                 @Nullable String direction) {
        if (column == null || direction == null) {
            return Optional.of(new Order<>(defaultColumn, OrderDirection.DESC));
        }

        try {
            return Optional.of(new Order<>(
                    Enum.valueOf(columns, column.toUpperCase()), OrderDirection.valueOf(direction.toUpperCase())
            ));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    protected Response activeSessionsHistogram(NzymeNode nzyme,
                                               RemoteSessionQueries sessions,
                                               SecurityContext sc,
                                               String timeRangeParameter,
                                               String filtersParameter,
                                               String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);
        Filters filters = parseFilters(filtersParameter, sc);

        Map<DateTime, Integer> buckets = Maps.newHashMap();
        for (GenericIntegerHistogramEntry bucket : sessions.activeSessionsHistogram(timeRange, bucketing, filters, taps)) {
            buckets.put(bucket.bucket(), bucket.value());
        }

        return Response.ok(NumericHistogramResponse.create(buckets, bucketing.bucketSizeMs())).build();
    }

    protected Response topAddresses(NzymeNode nzyme,
                                    RemoteSessionQueries sessions,
                                    RemoteSessionQueries.Side side,
                                    SecurityContext sc,
                                    UUID organizationId,
                                    UUID tenantId,
                                    String timeRangeParameter,
                                    String filtersParameter,
                                    String tapIds,
                                    @Nullable String orderColumnParam,
                                    @Nullable String orderDirectionParam,
                                    int limit,
                                    int offset) {
        return topAddresses(nzyme, sessions, L4Type.TCP, side, sc, organizationId, tenantId, timeRangeParameter,
                filtersParameter, tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    protected Response topAddresses(NzymeNode nzyme,
                                    RemoteSessionQueries sessions,
                                    L4Type l4Type,
                                    RemoteSessionQueries.Side side,
                                    SecurityContext sc,
                                    UUID organizationId,
                                    UUID tenantId,
                                    String timeRangeParameter,
                                    String filtersParameter,
                                    String tapIds,
                                    @Nullable String orderColumnParam,
                                    @Nullable String orderDirectionParam,
                                    int limit,
                                    int offset) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<Order<ThreeColumnWithKeyHistogramOrderColumn>> order = order(
                ThreeColumnWithKeyHistogramOrderColumn.class, ThreeColumnWithKeyHistogramOrderColumn.VALUE1,
                orderColumnParam, orderDirectionParam
        );
        if (order.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long count = sessions.countAddresses(side, timeRange, filters, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (L4AddressDataAddressNumberNumberAggregationResult x : sessions.topAddresses(side, timeRange, filters,
                RestHelpers.pageSize(limit), Math.max(offset, 0), order.get().column(), order.get().direction(), taps)) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(
                            RestHelpers.L4AddressDataToResponse(nzyme, organizationId, tenantId, l4Type, x.key()),
                            HistogramValueType.L4_ADDRESS_NO_PORT,
                            null),
                    HistogramValueStructureResponse.create(x.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(x.value2(), HistogramValueType.BYTES, null),
                    x.key().address()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(count, true, values)).build();
    }

    protected Response topValues(NzymeNode nzyme,
                                 RemoteSessionQueries sessions,
                                 String column,
                                 SecurityContext sc,
                                 UUID organizationId,
                                 UUID tenantId,
                                 String timeRangeParameter,
                                 String filtersParameter,
                                 String tapIds,
                                 @Nullable String orderColumnParam,
                                 @Nullable String orderDirectionParam,
                                 int limit,
                                 int offset) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<Order<ThreeColumnWithKeyHistogramOrderColumn>> order = order(
                ThreeColumnWithKeyHistogramOrderColumn.class, ThreeColumnWithKeyHistogramOrderColumn.VALUE1,
                orderColumnParam, orderDirectionParam
        );
        if (order.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long count = sessions.countValues(column, timeRange, filters, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (StringNumberNumberAggregationResult x : sessions.topValues(column, timeRange, filters,
                RestHelpers.pageSize(limit), Math.max(offset, 0), order.get().column(), order.get().direction(), taps)) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(x.key(), HistogramValueType.GENERIC, null),
                    HistogramValueStructureResponse.create(x.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(x.value2(), HistogramValueType.BYTES, null),
                    x.key()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(count, true, values)).build();
    }

    @Nullable
    protected static L4AddressResponse address(NzymeNode nzyme,
                                               UUID organizationId,
                                               UUID tenantId,
                                               @Nullable L4AddressData address) {
        return address(nzyme, organizationId, tenantId, L4Type.TCP, address);
    }

    @Nullable
    protected static L4AddressResponse address(NzymeNode nzyme,
                                               UUID organizationId,
                                               UUID tenantId,
                                               L4Type l4Type,
                                               @Nullable L4AddressData address) {
        return address == null
                ? null : RestHelpers.L4AddressDataToResponse(nzyme, organizationId, tenantId, l4Type, address);
    }

}
