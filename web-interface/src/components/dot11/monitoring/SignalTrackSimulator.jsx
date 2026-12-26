import React, {useEffect, useState} from "react";
import numeral from "numeral";
import {toast} from "react-toastify";
import Dot11Service from "../../../services/Dot11Service";
import LoadingSpinner from "../../misc/LoadingSpinner";
import Paginator from "../../misc/Paginator";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import ColumnSorting from "../../shared/ColumnSorting";
import PivotLink from "../../shared/PivotLink";
import Dot11MacAddress from "../../shared/context/macs/Dot11MacAddress";
import Filters from "../../shared/filtering/Filters";
import FilterValueIcon from "../../shared/filtering/FilterValueIcon";
import TapLink from "../../shared/taps/TapLink";
import useSegmentationClientTable from "../../ethernet/segmentation/useSegmentationClientTable";
import Channel from "../util/Channel";
import ApiRoutes from "../../../util/ApiRoutes";
import {dot11FrequencyToChannel} from "../../../util/Tools";
import SignalTrackStatus from "./SignalTrackStatus";
import SignalTrackSimulationWaterfall from "./SignalTrackSimulationWaterfall";
import {
  SIGNAL_TRACK_SIMULATION_FILTER_FIELDS,
  SIGNAL_TRACK_SIMULATION_SORT_COLUMNS
} from "./SignalTrackSimulationFilterFields";

const dot11Service = new Dot11Service();

function SignalTrackSimulator(props) {

  const uuid = props.uuid;
  const ssid = props.ssid;
  const configuration = props.configuration;
  const revision = props.revision;

  const [isLoading, setIsLoading] = useState(false);
  const [results, setResults] = useState(null);
  const [expanded, setExpanded] = useState(null);

  const table = useSegmentationClientTable(
      results ? results.sources : [], SIGNAL_TRACK_SIMULATION_FILTER_FIELDS, SIGNAL_TRACK_SIMULATION_SORT_COLUMNS,
      "simulated", "DESC"
  );

  useEffect(() => {
    if (revision === 0) {
      return;
    }

    const controller = new AbortController();

    setResults(null);
    setExpanded(null);
    setIsLoading(true);

    dot11Service.simulateSignalTracks(uuid, configuration, (response) => {
      setResults(response.data);
      setIsLoading(false);
    }, () => {
      setIsLoading(false);
      toast.error("Could not run simulation.");
    }, controller.signal);

    return () => controller.abort();
  }, [revision]);

  if (!results) {
    if (isLoading) {
      return (
          <div className="row mt-3">
            <div className="col-md-12">
              <div className="card">
                <div className="card-body">
                  <LoadingSpinner />
                </div>
              </div>
            </div>
          </div>
      )
    }

    return null;
  }

  const sorting = (column) => <ColumnSorting thisColumn={column}
                                             orderColumn={table.orderColumn}
                                             setOrderColumn={table.setOrderColumn}
                                             orderDirection={table.orderDirection}
                                             setOrderDirection={table.setOrderDirection} />

  const filterIcon = (field, value) => <FilterValueIcon setFilters={table.setFilters}
                                                        filters={table.filters}
                                                        fields={SIGNAL_TRACK_SIMULATION_FILTER_FIELDS}
                                                        field={field}
                                                        value={value} />

  const alerts = (key) => numeral(results.sources.filter((source) => source[key]).length).format("0,0");

  const toggle = (e, key) => {
    e.preventDefault();
    setExpanded(expanded === key ? null : key);
  }

  return (
      <div className="row mt-3">
        <div className="col-md-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Simulation Results"
                                     smallText={"Last " + results.hours + " hours"}
                                     helpLink="https://go.nzyme.org/wifi-network-monitoring-signal-tracks-simulation" />

              <p>
                Frame threshold {configuration.frame_threshold}%, gap threshold {configuration.gap_threshold} dBm,
                minimum duration {configuration.minimum_duration} minutes.
              </p>

              {results.sources.length === 0 ? <div className="alert alert-info mb-0">No signal recorded.</div> :
                  <React.Fragment>
                    <dl>
                      <dt>Alerts with Current Configuration</dt>
                      <dd>{alerts("current_alert")}</dd>
                      <dt>Alerts with Simulated Configuration</dt>
                      <dd>{alerts("simulated_alert")}</dd>
                    </dl>

                    <div className="mb-4">
                      <Filters filters={table.filters}
                               setFilters={table.setFilters}
                               fields={SIGNAL_TRACK_SIMULATION_FILTER_FIELDS}
                               embedded={true}
                               onMonitorsReady={() => {}} />
                    </div>

                    {results.total > results.sources.length ?
                        <p className="text-muted">
                          Limited to {numeral(results.sources.length).format("0,0")} of{' '}
                          {numeral(results.total).format("0,0")} combinations of BSSID, channel and tap.
                        </p> : null}

                    {table.total === 0 ?
                        <div className="alert alert-info mb-0">No results match the current filters.</div> :
                        <table className={"table table-sm table-hover table-striped"
                            + (table.total > table.perPage ? "" : " mb-0")}>
                          <thead>
                          <tr>
                            <th>&nbsp;</th>
                            <th className="text-nowrap">BSSID {sorting("bssid")}</th>
                            <th className="text-nowrap">Channel {sorting("frequency")}</th>
                            <th className="text-nowrap">Tap {sorting("tap")}</th>
                            <th className="text-nowrap">Frames {sorting("frames")}</th>
                            <th>Current Configuration {sorting("current")}</th>
                            <th>Simulated Configuration {sorting("simulated")}</th>
                          </tr>
                          </thead>
                          <tbody>
                          {table.rows.map((source) => {
                            const key = source.bssid + source.frequency + source.tap_uuid;

                            return (
                                <React.Fragment key={key}>
                                  <tr>
                                    <td>
                                      <a href="#" onClick={(e) => toggle(e, key)}
                                         title={expanded === key ? "Hide the signal waterfall" : "Show the signal waterfall"}>
                                        <i className={"fa-solid " + (expanded === key ? "fa-chevron-up" : "fa-chevron-down")}></i>
                                      </a>
                                    </td>
                                    <td className="text-nowrap">
                                      <Dot11MacAddress address={source.bssid}
                                                       href={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(source.bssid)}
                                                       filterElement={filterIcon("bssid", source.bssid)}
                                                       suffixElement={
                                                         <PivotLink to={ApiRoutes.DOT11.NETWORKS.SSIDS.DETAILS(
                                                                        encodeURIComponent(source.bssid),
                                                                        encodeURIComponent(ssid), source.frequency)}
                                                                    title="Signal tracks of this BSSID on this channel"
                                                                    className="ms-1 small"
                                                                    icon={true} />
                                                       } />
                                    </td>
                                    <td className="text-nowrap">
                                      <Channel channel={dot11FrequencyToChannel(source.frequency)}
                                               frequency={source.frequency} />{' '}
                                      {filterIcon("channel", dot11FrequencyToChannel(source.frequency))}
                                    </td>
                                    <td className="text-nowrap">
                                      <TapLink uuid={source.tap_uuid} name={source.tap_name} icon={true} />{' '}
                                      {filterIcon("tap", source.tap_name)}
                                    </td>
                                    <td>{numeral(source.frames).format("0,0")}</td>
                                    <td>
                                      <SignalTrackStatus tracks={source.current_tracks}
                                                         simultaneous={source.current_simultaneous_tracks}
                                                         split={source.current_split_signal}
                                                         limited={source.current_limited}
                                                         limit={results.track_limit} />
                                    </td>
                                    <td>
                                      <SignalTrackStatus tracks={source.simulated_tracks}
                                                         simultaneous={source.simulated_simultaneous_tracks}
                                                         split={source.simulated_split_signal}
                                                         limited={source.simulated_limited}
                                                         limit={results.track_limit} />
                                    </td>
                                  </tr>
                                  {expanded === key ?
                                      <tr>
                                        <td colSpan={7}>
                                          <SignalTrackSimulationWaterfall uuid={uuid}
                                                                          source={source}
                                                                          configuration={configuration} />
                                        </td>
                                      </tr> : null}
                                </React.Fragment>
                            )
                          })}
                          </tbody>
                        </table>}

                    {table.total > table.perPage ?
                        <Paginator itemCount={table.total}
                                   perPage={table.perPage}
                                   setPage={table.setPage}
                                   page={table.page} /> : null}
                  </React.Fragment>
              }
            </div>
          </div>
        </div>
      </div>
  )

}

export default SignalTrackSimulator;
