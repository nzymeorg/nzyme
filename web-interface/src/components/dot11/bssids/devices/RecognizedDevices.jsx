import React, {useContext, useEffect, useState} from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import Dot11Service from "../../../../services/Dot11Service";
import ApiRoutes from "../../../../util/ApiRoutes";
import {TapContext, UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import {createDeviceExclusionLink} from "./DeviceDefinitionLinks";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import LoadError from "../../../shared/LoadError";
import Paginator from "../../../misc/Paginator";
import ColumnSorting from "../../../shared/ColumnSorting";
import {sortRows} from "../../../ethernet/assets/details/AssetProfileHelpers";

const dot11Service = new Dot11Service();

const PER_PAGE = 10;

export default function RecognizedDevices({bssid, timeRange, revision}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;
  const tapsKey = Array.isArray(selectedTaps) ? selectedTaps.join(",") : selectedTaps;

  const canExclude = userHasPermission(useContext(UserContext), "dot11_monitoring_manage");
  const columns = canExclude ? 9 : 8;

  const [devices, setDevices] = useState(null);
  const [error, setError] = useState(null);
  const [open, setOpen] = useState([]);
  const [page, setPage] = useState(1);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");

  useEffect(() => {
    const request = new AbortController();

    setDevices(null);
    setError(null);
    setPage(1);
    dot11Service.findRecognizedDevicesOfBssid(bssid, timeRange, selectedTaps, setDevices, setError, request.signal);

    return () => request.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bssid, timeRange, tapsKey, revision]);

  if (error) {
    return <LoadError error={error} name="recognized devices" />
  }

  if (!devices) {
    return <GenericWidgetLoadingSpinner height={100} />
  }

  if (!devices.loaded) {
    return (
        <div className="alert alert-info mb-0">
          No WiFi device definitions are loaded. They are provided by Nzyme Connect.
        </div>
    )
  }

  if (devices.devices.length === 0) {
    return (
        <div className="alert alert-info mb-0">
          The selected taps recognized this BSSID as no known device in the time range.
        </div>
    )
  }

  const toggle = (id) => (e) => {
    e.preventDefault();
    setOpen(open.includes(id) ? open.filter((other) => other !== id) : [...open, id]);
  }

  const sorting = (column) => {
    return <ColumnSorting thisColumn={column}
                          orderColumn={orderColumn}
                          setOrderColumn={(c) => { setOrderColumn(c); setPage(1); }}
                          orderDirection={orderDirection}
                          setOrderDirection={(d) => { setOrderDirection(d); setPage(1); }} />
  }

  const sorted = sortRows(devices.devices, orderColumn, orderDirection, {
    name: (device) => device.definition.name,
    category: (device) => device.definition.category,
    bandit: (device) => device.definition.bandit ? 1 : 0,
    rule: (device) => device.rule_description ? device.rule_description : device.rule_id,
    tap_count: (device) => device.tap_count,
    first_seen: (device) => device.first_seen,
    last_seen: (device) => device.last_seen
  });
  const shown = Math.max(1, Math.min(page, Math.ceil(sorted.length / PER_PAGE)));

  return (
      <React.Fragment>
        <p className="mb-2 mt-0">
          <strong>Total:</strong> {numeral(sorted.length).format("0,0")}
        </p>

        {devices.limited ?
            <p className="text-muted">
              The list is limited to {numeral(devices.limit).format("0,0")} devices.
            </p> : null}

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Device {sorting("name")}</th>
            <th>Category {sorting("category")}</th>
            <th>Bandit {sorting("bandit")}</th>
            <th>Matched Rule {sorting("rule")}</th>
            <th>Taps {sorting("tap_count")}</th>
            <th style={{width: 210}}>First Recognized {sorting("first_seen")}</th>
            <th style={{width: 210}}>Last Recognized {sorting("last_seen")}</th>
            <th>Evidence</th>
            {canExclude ? <th>Exclusion</th> : null}
          </tr>
          </thead>
          <tbody>
          {sorted.slice((shown - 1) * PER_PAGE, shown * PER_PAGE).map((device) => {
            const id = device.definition.id;
            const isOpen = open.includes(id);

            return (
                <React.Fragment key={id}>
                  <tr>
                    <td className="text-break" style={{maxWidth: 320}}>
                      <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.DETAILS(id)}>
                        <bdi>{device.definition.name}</bdi>
                      </Link>
                    </td>
                    <td className="text-break" style={{maxWidth: 240}}>
                      {device.definition.category ? <bdi>{device.definition.category}</bdi>
                          : <span className="text-muted">None</span>}
                    </td>
                    <td>{device.definition.bandit ? "Yes" : "No"}</td>
                    <td className="text-break">
                      <bdi>{device.rule_description ? device.rule_description : device.rule_id}</bdi>
                    </td>
                    <td>{numeral(device.tap_count).format("0,0")}</td>
                    <td>{moment(device.first_seen).format()}</td>
                    <td>{moment(device.last_seen).format()}</td>
                    <td>
                      <a href="#" onClick={toggle(id)} aria-expanded={isOpen}>
                        {isOpen ? "Hide Evidence" : "Show Evidence"}
                      </a>
                    </td>
                    {canExclude ?
                        <td>
                          <Link to={createDeviceExclusionLink({bssid: bssid, definition_id: id})}>Exclude</Link>
                        </td> : null}
                  </tr>
                  {isOpen ?
                      <tr className="table-detail-row">
                        <td colSpan={columns} className="row-detail-cell">
                          <div className="row-detail">
                            <div className="row-detail-section">
                              <div className="row-detail-label">Matched Conditions</div>
                              <div>
                                <table className="row-detail-table">
                                  {device.evidence.map((evidence, i) => {
                                    return (
                                        <tbody key={i}>
                                        <tr>
                                          <td rowSpan={2}>{evidence.observable_title}</td>
                                          <th scope="row">{evidence.match_title}</th>
                                          <td className="text-break"><bdi>{evidence.value}</bdi></td>
                                        </tr>
                                        <tr>
                                          <th scope="row">Observed</th>
                                          <td className="text-break"><bdi>{evidence.observed}</bdi></td>
                                        </tr>
                                        </tbody>
                                    )
                                  })}
                                </table>
                              </div>
                            </div>
                          </div>
                        </td>
                      </tr> : null}
                </React.Fragment>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={sorted.length} perPage={PER_PAGE} setPage={setPage} page={shown} />
      </React.Fragment>
  )

}
