import React, {useContext, useEffect, useState} from "react";
import {TapContext} from "../../../../App";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import {Presets} from "../../../shared/timerange/TimeRange";
import {useUrlTimeRange} from "../../../shared/timerange/TimeRangeSelector";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import SectionMenuBar from "../../../shared/SectionMenuBar";
import Filters from "../../../shared/filtering/Filters";
import useUrlFilters from "../../../shared/filtering/useUrlFilters";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import usePageTitle from "../../../../util/UsePageTitle";
import ApiRoutes from "../../../../util/ApiRoutes";
import TwoColumnHistogram from "../../../widgets/histograms/TwoColumnHistogram";
import Dot11Service from "../../../../services/Dot11Service";
import DiscoAnomaliesChart from "../../disco/anomalies/DiscoAnomaliesChart";
import {BSSIDS_MENU_ITEMS} from "../BSSIDsMenuItems";
import {ADVERTISEMENT_ANOMALY_FILTER_FIELDS} from "./AdvertisementAnomalyFilterFields";
import AdvertisementAnomalies from "./AdvertisementAnomalies";
import {advertisementAnomalyTypeToName} from "./AdvertisementAnomalyTypes";

const dot11Service = new Dot11Service();

export default function AdvertisementAnomaliesPage() {

  usePageTitle("WiFi Advertisement Anomalies");

  const [organizationId, tenantId] = useSelectedTenant();
  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);
  const [filters, setFilters] = useUrlFilters(ADVERTISEMENT_ANOMALY_FILTER_FIELDS);

  const [histogram, setHistogram] = useState(null);
  const [types, setTypes] = useState(null);

  const [revision, setRevision] = useState(new Date());

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  useEffect(() => {
    let active = true;

    setHistogram(null);
    dot11Service.getAdvertisementAnomaliesHistogram(timeRange, filters, selectedTaps, null, (response) => {
      if (active) {
        setHistogram(response);
      }
    });

    return () => {
      active = false;
    }
  }, [organizationId, tenantId, timeRange, filters, selectedTaps, revision]);

  const typeHistogram = () => {
    if (!types) {
      return null;
    }

    const values = types.map((t) => {
      return {
        column_one: {type: "GENERIC", value: advertisementAnomalyTypeToName(t.type, t.title), metadata: {type: t.type}},
        column_two: {type: "INTEGER", value: t.anomalies}
      }
    });

    return {total: values.length, show_bar_chart: true, values: values};
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <SectionMenuBar items={BSSIDS_MENU_ITEMS}
                            activeRoute={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Advertisement Anomalies Filters"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       helpLink="https://go.nzyme.org/wifi-advertisement-anomalies" />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={ADVERTISEMENT_ANOMALY_FILTER_FIELDS}
                         onMonitorsReady={() => {}} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="New Anomalies"
                                       timeRange={timeRange}
                                       helpLink="https://go.nzyme.org/wifi-advertisement-anomalies-detection"
                                       refreshAction={() => setRevision(new Date())} />

                <DiscoAnomaliesChart histogram={histogram} timeRange={timeRange} setTimeRange={setTimeRange} />
              </div>
            </div>
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Anomalies by Type"
                                       timeRange={timeRange}
                                       helpLink="https://go.nzyme.org/wifi-advertisement-anomalies"
                                       refreshAction={() => setRevision(new Date())} />

                {types && types.length === 0 ?
                    <div className="alert alert-info mb-0">No anomalies recorded.</div>
                    : <TwoColumnHistogram data={typeHistogram()}
                                          columnTitles={["Anomaly", "Count"]}
                                          columnFilterElements={[
                                            {field: "anomaly_type", metadataField: "type", fields: ADVERTISEMENT_ANOMALY_FILTER_FIELDS, setFilters: setFilters},
                                            null
                                          ]}
                                          customChartMarginLeft={260} />}
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Anomalies"
                                       timeRange={timeRange}
                                       helpLink="https://go.nzyme.org/wifi-advertisement-anomalies-detection"
                                       refreshAction={() => setRevision(new Date())} />

                <AdvertisementAnomalies timeRange={timeRange}
                                        filters={filters}
                                        setFilters={setFilters}
                                        revision={revision}
                                        onLoaded={(response) => setTypes(response.types)}
                                        onChanged={() => setRevision(new Date())} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
