import React, {useContext, useEffect, useState} from "react";
import {TapContext} from "../../../App";
import {disableTapSelector, enableTapSelector} from "../../misc/TapSelector";
import {Presets} from "../../shared/timerange/TimeRange";
import {useUrlTimeRange} from "../../shared/timerange/TimeRangeSelector";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import SectionMenuBar from "../../shared/SectionMenuBar";
import PageActions from "../../shared/PageActions";
import Filters from "../../shared/filtering/Filters";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import usePageTitle from "../../../util/UsePageTitle";
import ApiRoutes from "../../../util/ApiRoutes";
import TwoColumnHistogram from "../../widgets/histograms/TwoColumnHistogram";
import Dot11Service from "../../../services/Dot11Service";
import DiscoAnomaliesChart from "../disco/anomalies/DiscoAnomaliesChart";
import {BANDITS_MENU_ITEMS} from "./BanditsMenuItems";
import {BANDIT_DETECTION_FILTER_FIELDS} from "./BanditDetectionFilterFields";
import BanditDetections from "./BanditDetections";
import LoadError from "../../shared/LoadError";
import {BANDITS_HELP_LINK, BANDITS_HELP_LINKS} from "./BanditLinks";

const dot11Service = new Dot11Service();


export default function BanditsPage() {

  usePageTitle("Detected WiFi Bandits");

  const [organizationId, tenantId] = useSelectedTenant();
  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);
  const [filters, setFilters] = useUrlFilters(BANDIT_DETECTION_FILTER_FIELDS);

  const [histogram, setHistogram] = useState(null);
  const [histogramError, setHistogramError] = useState(null);
  const [bandits, setBandits] = useState(null);
  const [moreBandits, setMoreBandits] = useState(false);
  const [banditsError, setBanditsError] = useState(null);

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
    setHistogramError(null);
    dot11Service.getBanditDetectionsHistogram(organizationId, tenantId, timeRange, filters, selectedTaps, (response) => {
      if (active) {
        const totals = {};
        Object.keys(response).forEach((bucket) => {
          totals[bucket] = {total: response[bucket].detections};
        });

        setHistogram(totals);
      }
    }, (error) => active && setHistogramError(error));

    return () => {
      active = false;
    }
  }, [organizationId, tenantId, timeRange, filters, selectedTaps, revision]);

  const banditHistogram = () => {
    if (!bandits) {
      return null;
    }

    const values = bandits.map((b) => {
      return {
        column_one: {type: "GENERIC", value: b.bandit_name},
        column_two: {type: "INTEGER", value: b.detections}
      }
    });

    return {total: values.length, show_bar_chart: true, values: values};
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-9">
            <SectionMenuBar items={BANDITS_MENU_ITEMS} activeRoute={ApiRoutes.DOT11.BANDITS.INDEX} />
          </div>

          <div className="col-md-3 text-end">
            <PageActions help={BANDITS_HELP_LINK} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detected Bandits Filters"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       helpLink={BANDITS_HELP_LINK} />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={BANDIT_DETECTION_FILTER_FIELDS}
                         onMonitorsReady={() => {}} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="New Detections"
                                       timeRange={timeRange}
                                       helpLink={BANDITS_HELP_LINKS.DETECTIONS}
                                       refreshAction={() => setRevision(new Date())} />

                {histogramError ?
                    <LoadError error={histogramError} name="chart" />
                    : <DiscoAnomaliesChart histogram={histogram}
                                           timeRange={timeRange}
                                           setTimeRange={setTimeRange}
                                           name="New Detections"
                                           emptyText="No new detections." />}
              </div>
            </div>
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detections by Bandit"
                                       timeRange={timeRange}
                                       helpLink={BANDITS_HELP_LINKS.DETECTIONS}
                                       refreshAction={() => setRevision(new Date())} />

                {banditsError ? <LoadError error={banditsError} name="chart" />
                    : bandits && bandits.length === 0 ?
                    <div className="alert alert-info mb-0">No bandits detected.</div>
                    : <React.Fragment>
                      <TwoColumnHistogram data={banditHistogram()}
                                          columnTitles={["Bandit", "Detections"]}
                                          columnFilterElements={[
                                            {field: "bandit_name", fields: BANDIT_DETECTION_FILTER_FIELDS, setFilters: setFilters},
                                            null
                                          ]}
                                          columnOneMaxLength={40}
                                          customChartMarginLeft={260} />

                      {bandits && moreBandits ?
                          <p className="text-muted mb-0 mt-2">
                            The chart shows the {bandits.length} bandits with the most detections.
                          </p> : null}
                    </React.Fragment>}
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detected Bandits"
                                       timeRange={timeRange}
                                       helpLink={BANDITS_HELP_LINKS.DETECTIONS}
                                       refreshAction={() => setRevision(new Date())} />

                <BanditDetections timeRange={timeRange}
                                  filters={filters}
                                  setFilters={setFilters}
                                  revision={revision}
                                  onLoaded={(response) => {
                                    setBanditsError(null);
                                    setBandits(response.bandits);
                                    setMoreBandits(response.more_bandits);
                                  }}
                                  onFailed={(error) => setBanditsError(error)}
                                  onChanged={() => setRevision(new Date())} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
