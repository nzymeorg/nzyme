import React, {useState} from "react";
import numeral from "numeral";
import Paginator from "../../misc/Paginator";
import ColumnSorting from "../../shared/ColumnSorting";
import {sortRows} from "../../ethernet/assets/details/AssetProfileHelpers";
import PivotLink from "../../shared/PivotLink";
import {Presets} from "../../shared/timerange/TimeRange";
import {banditDetectionsOfSsidLink} from "./BanditLinks";

const PER_PAGE = 10;

export default function BanditAdvertisedSsidsTable({sightings}) {

  const [page, setPage] = useState(1);
  const [orderColumn, setOrderColumn] = useState("taps");
  const [orderDirection, setOrderDirection] = useState("DESC");

  const sorting = (column) => {
    return <ColumnSorting thisColumn={column}
                          orderColumn={orderColumn}
                          setOrderColumn={(c) => { setOrderColumn(c); setPage(1); }}
                          orderDirection={orderDirection}
                          setOrderDirection={(d) => { setOrderDirection(d); setPage(1); }} />
  }

  const taps = new Map();
  sightings.forEach((sighting) => {
    sighting.ssids.forEach((ssid) => taps.set(ssid, (taps.get(ssid) || 0) + 1));
  });

  if (taps.size === 0) {
    return <div className="alert alert-info mb-0">No advertised SSIDs were recorded.</div>
  }

  const ssids = sortRows([...taps.entries()].sort((a, b) => a[0].localeCompare(b[0])), orderColumn, orderDirection, {
    ssid: (row) => row[0],
    taps: (row) => row[1]
  });
  const shown = Math.max(1, Math.min(page, Math.ceil(ssids.length / PER_PAGE)));

  return (
      <React.Fragment>
      <p className="mb-2 mt-0"><strong>Total:</strong> {numeral(ssids.length).format("0,0")}</p>

      <table className="table table-sm table-hover table-striped mb-0">
        <thead>
        <tr>
          <th>SSID {sorting("ssid")}</th>
          <th>Recorded by Taps {sorting("taps")}</th>
        </tr>
        </thead>
        <tbody>
        {ssids.slice((shown - 1) * PER_PAGE, shown * PER_PAGE).map(([ssid, count]) => {
          return (
              <tr key={ssid}>
                <td className="text-break">
                  <bdi>{ssid}</bdi>
                  <PivotLink to={banditDetectionsOfSsidLink(ssid, Presets.ALL_TIME)}
                             title="Detected bandits that advertised this SSID"
                             className="ms-2 small"
                             icon={true} />
                </td>
                <td>{numeral(count).format("0,0")}</td>
              </tr>
          )
        })}
        </tbody>
      </table>

      {ssids.length > PER_PAGE ?
          <div className="mt-3">
            <Paginator itemCount={ssids.length} perPage={PER_PAGE} setPage={setPage} page={shown} />
          </div> : null}
      </React.Fragment>
  )

}
