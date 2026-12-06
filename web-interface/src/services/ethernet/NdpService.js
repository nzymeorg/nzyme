import RESTClient from "../../util/RESTClient";

const tapsParameter = (taps) => Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null);

export default class NdpService {

  findAllMessages(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, taps, limit, offset, setMessages) {
    RESTClient.get("/ethernet/ndp/messages", {
          organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters,
          order_column: orderColumn, order_direction: orderDirection, taps: tapsParameter(taps), limit: limit, offset: offset
        },
        (response) => setMessages(response.data)
    )
  }

  getStatistics(timeRange, filters, taps, setStatistics) {
    RESTClient.get("/ethernet/ndp/messages/statistics",
        { time_range: timeRange, filters: filters, taps: tapsParameter(taps) },
        (response) => setStatistics(response.data)
    )
  }

  getMessageSources(organizationId, tenantId, messageType, timeRange, filters, orderColumn, orderDirection, taps, limit, offset, setSources, onError, signal) {
    RESTClient.get("/ethernet/ndp/messages/histograms/sources", {
          organization_id: organizationId, tenant_id: tenantId, message_type: messageType, time_range: timeRange,
          filters: filters, order_column: orderColumn, order_direction: orderDirection, taps: tapsParameter(taps),
          limit: limit, offset: offset
        },
        (response) => setSources(response.data),
        onError,
        signal
    )
  }

  getMessagePairs(organizationId, tenantId, messageType, timeRange, filters, orderColumn, orderDirection, taps, limit, offset, setPairs, onError, signal) {
    RESTClient.get("/ethernet/ndp/messages/histograms/pairs", {
          organization_id: organizationId, tenant_id: tenantId, message_type: messageType, time_range: timeRange,
          filters: filters, order_column: orderColumn, order_direction: orderDirection, taps: tapsParameter(taps),
          limit: limit, offset: offset
        },
        (response) => setPairs(response.data),
        onError,
        signal
    )
  }

  findAllRouterAdvertisements(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, taps, limit, offset, setRouterAdvertisements) {
    RESTClient.get("/ethernet/ndp/router-advertisements", {
          organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters,
          order_column: orderColumn, order_direction: orderDirection, taps: tapsParameter(taps), limit: limit, offset: offset
        },
        (response) => setRouterAdvertisements(response.data)
    )
  }

  getRouters(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, taps, limit, offset, setRouters, onError, signal) {
    RESTClient.get("/ethernet/ndp/router-advertisements/histograms/routers", {
          organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters,
          order_column: orderColumn, order_direction: orderDirection, taps: tapsParameter(taps), limit: limit, offset: offset
        },
        (response) => setRouters(response.data),
        onError,
        signal
    )
  }

  getAnnouncements(organizationId, tenantId, type, timeRange, filters, orderColumn, orderDirection, taps, limit, offset, setAnnouncements, onError, signal) {
    RESTClient.get("/ethernet/ndp/router-advertisements/histograms/announcements", {
          organization_id: organizationId, tenant_id: tenantId, type: type, time_range: timeRange, filters: filters,
          order_column: orderColumn, order_direction: orderDirection, taps: tapsParameter(taps), limit: limit, offset: offset
        },
        (response) => setAnnouncements(response.data),
        onError,
        signal
    )
  }

}
