import React, {useContext, useEffect, useState} from "react";
import Dot11Service from "../../../services/Dot11Service";
import {TapContext} from "../../../App";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import BanditDetectionsTable from "./BanditDetectionsTable";
import BanditDetectionLimits from "./BanditDetectionLimits";
import LoadError from "../../shared/LoadError";

const dot11Service = new Dot11Service();

export default function BanditDetections({timeRange, filters = {}, setFilters, revision, onLoaded, onFailed,
                                           onChanged, perPage = 25}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [detections, setDetections] = useState(null);
  const [error, setError] = useState(null);

  const [orderColumn, setOrderColumn] = useState("last_seen");
  const [orderDirection, setOrderDirection] = useState("DESC");
  const [page, setPage] = useState(1);

  // Callers pass new objects on every render.
  const filtersKey = JSON.stringify(filters);
  const tapsKey = Array.isArray(selectedTaps) ? selectedTaps.join(",") : selectedTaps;

  useEffect(() => {
    setPage(1);
  }, [organizationId, tenantId, timeRange, filtersKey, tapsKey, orderColumn, orderDirection]);

  useEffect(() => {
    let active = true;

    setDetections(null);
    setError(null);
    dot11Service.findBanditDetections(organizationId, tenantId, timeRange, filters, selectedTaps, orderColumn,
        orderDirection, perPage, (page - 1) * perPage, (response) => {
          if (active) {
            setDetections(response);

            if (onLoaded) {
              onLoaded(response);
            }
          }
        }, (error) => {
          if (active) {
            setError(error);

            if (onFailed) {
              onFailed(error);
            }
          }
        });

    return () => {
      active = false;
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [organizationId, tenantId, timeRange, filtersKey, tapsKey, orderColumn, orderDirection, page, perPage, revision]);

  if (error) {
    return <LoadError error={error} name="detections" />
  }

  return (
      <React.Fragment>
        <BanditDetectionLimits limits={detections ? detections.limits_reached : null} />

        <BanditDetectionsTable detections={detections}
                               page={page}
                               setPage={setPage}
                               perPage={perPage}
                               orderColumn={orderColumn}
                               orderDirection={orderDirection}
                               setOrderColumn={setOrderColumn}
                               setOrderDirection={setOrderDirection}
                               setFilters={setFilters}
                               selectedTaps={selectedTaps}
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
      </React.Fragment>
  )

}
