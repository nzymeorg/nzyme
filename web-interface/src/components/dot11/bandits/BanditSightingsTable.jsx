import React, {useState} from "react";
import moment from "moment";
import numeral from "numeral";
import TapLink from "../../shared/taps/TapLink";
import AccessPointFingerprint from "../fingerprints/AccessPointFingerprint";
import SignalStrength from "../../shared/SignalStrength";
import Paginator from "../../misc/Paginator";
import ColumnSorting from "../../shared/ColumnSorting";
import {sortRows} from "../../ethernet/assets/details/AssetProfileHelpers";

const COLUMNS = 6;
const PER_PAGE = 10;

const detailTitle = (key) => {
  return key.split("_").map((word) => word.charAt(0).toUpperCase() + word.slice(1)).join(" ");
}

export default function BanditSightingsTable({sightings, timeRange}) {

  const [open, setOpen] = useState([]);
  const [page, setPage] = useState(1);
  const [orderColumn, setOrderColumn] = useState("last_seen");
  const [orderDirection, setOrderDirection] = useState("DESC");

  const sorting = (column) => {
    return <ColumnSorting thisColumn={column}
                          orderColumn={orderColumn}
                          setOrderColumn={(c) => { setOrderColumn(c); setPage(1); }}
                          orderDirection={orderDirection}
                          setOrderDirection={(d) => { setOrderDirection(d); setPage(1); }} />
  }

  const sorted = sortRows(sightings, orderColumn, orderDirection, {
    tap: (sighting) => sighting.tap_name,
    rule: (sighting) => sighting.rule_id,
    signal_strength: (sighting) => sighting.signal_strength,
    first_seen: (sighting) => sighting.first_seen,
    last_seen: (sighting) => sighting.last_seen
  });
  const shown = Math.max(1, Math.min(page, Math.ceil(sorted.length / PER_PAGE)));

  const toggle = (tapUuid) => (e) => {
    e.preventDefault();
    setOpen(open.includes(tapUuid) ? open.filter((uuid) => uuid !== tapUuid) : [...open, tapUuid]);
  }

  const details = (sighting) => {
    const reported = sighting.details ? Object.keys(sighting.details).sort() : [];

    return (
        <div className="p-2">
          <h6>Matched Conditions</h6>
          <table className="table table-sm mb-3">
            <thead>
            <tr>
              <th>Observable</th>
              <th>Match</th>
              <th>Value of the Rule</th>
              <th>Observed Value</th>
            </tr>
            </thead>
            <tbody>
            {sighting.evidence.map((evidence, i) => {
              return (
                  <tr key={i}>
                    <td>{evidence.observable_title}</td>
                    <td>{evidence.match_title}</td>
                    <td className="text-break"><bdi>{evidence.value}</bdi></td>
                    <td className="text-break"><bdi>{evidence.observed}</bdi></td>
                  </tr>
              )
            })}
            </tbody>
          </table>

          <h6>Advertised SSIDs</h6>
          <p className="text-break">
            {sighting.ssids.length === 0 ? <span className="text-muted">None</span>
                : sighting.ssids.map((ssid, i) => <span key={i}>{i === 0 ? null : ", "}<bdi>{ssid}</bdi></span>)}
          </p>

          <h6>Fingerprints</h6>
          {sighting.fingerprints.length === 0 ? <p className="text-muted">None</p>
              : <ul className="list-unstyled">
                {sighting.fingerprints.map((fingerprint) => {
                  return (
                      <li key={fingerprint}>
                        <AccessPointFingerprint fingerprint={fingerprint} timeRange={timeRange} />
                      </li>
                  )
                })}
              </ul>}

          {reported.length > 0 ?
              <React.Fragment>
                <h6>Reported by the Tap</h6>
                <dl className="mb-0">
                  {reported.map((key) => {
                    return (
                        <React.Fragment key={key}>
                          <dt>{detailTitle(key)}</dt>
                          <dd className="text-break"><bdi>{sighting.details[key]}</bdi></dd>
                        </React.Fragment>
                    )
                  })}
                </dl>
              </React.Fragment> : null}
        </div>
    )
  }

  return (
      <React.Fragment>
      <p className="mb-2 mt-0"><strong>Total:</strong> {numeral(sorted.length).format("0,0")}</p>

      <table className="table table-sm table-hover table-striped mb-0">
        <thead>
        <tr>
          <th>Tap {sorting("tap")}</th>
          <th>Matched Rule {sorting("rule")}</th>
          <th>Signal Strength {sorting("signal_strength")}</th>
          <th style={{width: 210}}>First Seen {sorting("first_seen")}</th>
          <th style={{width: 210}}>Last Seen {sorting("last_seen")}</th>
          <th>Evidence</th>
        </tr>
        </thead>
        <tbody>
        {sorted.slice((shown - 1) * PER_PAGE, shown * PER_PAGE).map((sighting) => {
          const isOpen = open.includes(sighting.tap_uuid);

          return (
              <React.Fragment key={sighting.tap_uuid}>
                <tr>
                  <td className="text-break" style={{maxWidth: 260}}>
                    {sighting.tap_name ? <TapLink uuid={sighting.tap_uuid} name={sighting.tap_name} icon={true} />
                        : <span className="text-muted">Deleted Tap</span>}
                  </td>
                  <td className="text-break">{sighting.rule_id}</td>
                  <td>
                    {sighting.signal_strength === null || sighting.signal_strength === undefined
                        ? <span className="text-muted">Unknown</span>
                        : <SignalStrength strength={sighting.signal_strength} selectedTapCount={1} />}
                  </td>
                  <td>{moment(sighting.first_seen).format()}</td>
                  <td>{moment(sighting.last_seen).format()}</td>
                  <td>
                    <a href="#" onClick={toggle(sighting.tap_uuid)} aria-expanded={isOpen}>
                      {isOpen ? "Hide Evidence" : "Show Evidence"}
                    </a>
                  </td>
                </tr>
                {isOpen ?
                    <tr className="table-detail-row">
                      <td colSpan={COLUMNS}>{details(sighting)}</td>
                    </tr> : null}
              </React.Fragment>
          )
        })}
        </tbody>
      </table>

      {sorted.length > PER_PAGE ?
          <div className="mt-3">
            <Paginator itemCount={sorted.length} perPage={PER_PAGE} setPage={setPage} page={shown} />
          </div> : null}
      </React.Fragment>
  )

}
