import React, {useContext, useEffect, useState} from "react";
import Dot11Service from "../../../../services/Dot11Service";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import AdvertisementAnomaliesTable from "./AdvertisementAnomaliesTable";

const dot11Service = new Dot11Service();

export default function AdvertisementAnomalies({timeRange, filters = {}, setFilters, bssids = null, revision, onLoaded,
                                                onChanged, perPage = 25}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [anomalies, setAnomalies] = useState(null);

  const [orderColumn, setOrderColumn] = useState("last_seen");
  const [orderDirection, setOrderDirection] = useState("DESC");
  const [page, setPage] = useState(1);

  // Callers pass new objects on every render.
  const filtersKey = JSON.stringify(filters);
  const tapsKey = Array.isArray(selectedTaps) ? selectedTaps.join(",") : selectedTaps;
  const bssidsKey = bssids ? bssids.join(",") : null;

  useEffect(() => {
    setPage(1);
  }, [organizationId, tenantId, timeRange, filtersKey, tapsKey, bssidsKey, orderColumn, orderDirection]);

  useEffect(() => {
    let active = true;

    setAnomalies(null);
    dot11Service.findAdvertisementAnomalies(organizationId, tenantId, timeRange, filters, selectedTaps, bssids,
        orderColumn, orderDirection, perPage, (page - 1) * perPage, (response) => {
          if (active) {
            setAnomalies(response);

            if (onLoaded) {
              onLoaded(response);
            }
          }
        });

    return () => {
      active = false;
    }
  }, [organizationId, tenantId, timeRange, filtersKey, tapsKey, bssidsKey, orderColumn, orderDirection, page, perPage,
      revision]);

  return <AdvertisementAnomaliesTable anomalies={anomalies}
                                      page={page}
                                      setPage={setPage}
                                      perPage={perPage}
                                      orderColumn={orderColumn}
                                      orderDirection={orderDirection}
                                      setOrderColumn={setOrderColumn}
                                      setOrderDirection={setOrderDirection}
                                      setFilters={setFilters}
                                      bulk={onChanged ? {
                                        organizationId: organizationId,
                                        tenantId: tenantId,
                                        timeRange: timeRange,
                                        filters: filters,
                                        taps: selectedTaps,
                                        onChanged: () => {
                                          setPage(1);
                                          onChanged();
                                        }
                                      } : null} />

}
