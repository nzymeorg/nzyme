import React, {useContext, useEffect, useState} from "react";
import Dot11Service from "../../../services/Dot11Service";
import {TapContext} from "../../../App";
import LoadingSpinner from "../../misc/LoadingSpinner";
import BSSIDsTable from "./BSSIDsTable";
import BSSIDAndSSIDChart from "./BSSIDAndSSIDChart";
import {disableTapSelector, enableTapSelector} from "../../misc/TapSelector";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import {Presets} from "../../shared/timerange/TimeRange";
import Filters from "../../shared/filtering/Filters";
import {BSSID_FILTER_FIELDS} from "./BssidFilterFields";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import usePageTitle from "../../../util/UsePageTitle";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import {useUrlTimeRange} from "../../shared/timerange/TimeRangeSelector";
import RenderConditionally from "../../misc/RenderConditionally";
import onSaveFiltersAsMonitor from "../../shared/filtering/monitors/SaveMonitorCallback";
import useUrlParams, {valueIn} from "../../shared/useUrlParams";
import BSSIDFingerprintDistribution from "../fingerprints/BSSIDFingerprintDistribution";
import {FINGERPRINT_RESOLUTIONS} from "../fingerprints/FingerprintResolutions";
import SectionMenuBar from "../../shared/SectionMenuBar";
import ApiRoutes from "../../../util/ApiRoutes";
import {BSSIDS_MENU_ITEMS} from "./BSSIDsMenuItems";

const dot11Service = new Dot11Service();

const URL_OPTIONS = {
  fingerprints: null,
  fingerprints_resolution: "HIGH"
};

function BSSIDsPage() {

  usePageTitle("WiFi BSSIDs");

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [bssids, setBSSIDs] = useState(null);

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24)
  const [revision, setRevision] = useState(new Date());

  const [filters, setFilters] = useUrlFilters(BSSID_FILTER_FIELDS);
  const [monitorsReady, setMonitorsReady] = useState(false);

  const [orderColumn, setOrderColumn] = useState("signal_strength_average");
  const [orderDirection, setOrderDirection] = useState("DESC");

  const [urlOptions, setUrlOptions] = useUrlParams(URL_OPTIONS);
  const fingerprintAnalysis = urlOptions.fingerprints === "1";
  const fingerprintResolution = valueIn(FINGERPRINT_RESOLUTIONS.map((r) => [r.id]), urlOptions.fingerprints_resolution, "HIGH");

  const PER_PAGE = 75;
  const [page, setPage] = useState(1);

  // Not part of the loading effect: that one also runs when the page changes and would send every page back to the first.
  useEffect(() => {
    setPage(1);
  }, [selectedTaps, filters, timeRange, orderColumn, orderDirection]);

  useEffect(() => {
    let current = true;

    setBSSIDs(null);

    if (monitorsReady) {
      dot11Service.findAllBSSIDs(timeRange, filters, orderColumn, orderDirection, PER_PAGE, (page - 1) * PER_PAGE, selectedTaps, (response) => {
        if (current) {
          setBSSIDs(response);
        }
      });
    }

    return () => { current = false; }
  }, [selectedTaps, filters, page, timeRange, revision, orderColumn, orderDirection, monitorsReady]);

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  const table = () => {
    if (!bssids || !monitorsReady) {
      return <LoadingSpinner />
    }

    if (bssids.total === 0) {
      return <div className="alert alert-info mb-0">No BSSIDs matching the filters found.</div>
    }

    return <BSSIDsTable bssids={bssids}
                        timeRange={timeRange}
                        setFilters={setFilters}
                        page={page}
                        orderColumn={orderColumn}
                        orderDirection={orderDirection}
                        setOrderColumn={setOrderColumn}
                        setOrderDirection={setOrderDirection}
                        setPage={setPage}
                        perPage={PER_PAGE}
                        fingerprintAnalysis={fingerprintAnalysis}
                        onToggleFingerprintAnalysis={() => setUrlOptions({fingerprints: fingerprintAnalysis ? null : "1"})} />
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <SectionMenuBar items={BSSIDS_MENU_ITEMS} activeRoute={ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Filters"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange} />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={BSSID_FILTER_FIELDS}
                         monitorType="DOT11_BSSID"
                         onMonitorsReady={() => setMonitorsReady(true)}
                         onSaveAsMonitor={onSaveFiltersAsMonitor("DOT11_BSSID", organizationId, tenantId)} />
              </div>
            </div>
          </div>
        </div>

        <RenderConditionally render={monitorsReady}>
          <div className="row mt-3">
            <div className="col-6">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Active BSSIDs" slim={true}
                                         refreshAction={() => setRevision(new Date())}
                                         timeRange={timeRange}/>

                  <BSSIDAndSSIDChart parameter="bssid_count"
                                     timeRange={timeRange}
                                     filters={filters}
                                     setTimeRange={setTimeRange}
                                     monitorsReady={monitorsReady}
                                     revision={revision} />
                </div>
              </div>
            </div>
            <div className="col-6">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Active SSIDs" slim={true}
                                         refreshAction={() => setRevision(new Date())}
                                         timeRange={timeRange} />

                  <BSSIDAndSSIDChart parameter="ssid_count"
                                     timeRange={timeRange}
                                     filters={filters}
                                     setTimeRange={setTimeRange}
                                     monitorsReady={monitorsReady}
                                     revision={revision}/>
                </div>
              </div>
            </div>
          </div>

          {fingerprintAnalysis ?
              <div className="row mt-3">
                <div className="col-12">
                  <BSSIDFingerprintDistribution timeRange={timeRange}
                                                filters={filters}
                                                setFilters={setFilters}
                                                resolution={fingerprintResolution}
                                                setResolution={(resolution) => setUrlOptions({fingerprints_resolution: resolution})}
                                                revision={revision}
                                                onRefresh={() => setRevision(new Date())}
                                                onClose={() => setUrlOptions({fingerprints: null})} />
                </div>
              </div> : null}

          <div className="row mt-3">
            <div className="col-12">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="BSSIDs"
                                         refreshAction={() => setRevision(new Date())}
                                         fixedAppliedTimeRange={timeRange} />

                  <p className="text-muted">
                    List of all BSSIDs advertised by recorded beacon or probe response frames. Click on a BSSID
                    to open a list of all advertised SSIDs and their respective channels.
                  </p>

                  {table()}
                </div>
              </div>
            </div>
          </div>
        </RenderConditionally>
      </React.Fragment>
  )

}

export default BSSIDsPage;