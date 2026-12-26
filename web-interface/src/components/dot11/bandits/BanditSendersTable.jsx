import React, {useState} from "react";
import moment from "moment";
import numeral from "numeral";
import SignalStrength from "../../shared/SignalStrength";
import Paginator from "../../misc/Paginator";
import ColumnSorting from "../../shared/ColumnSorting";
import {sortRows} from "../../ethernet/assets/details/AssetProfileHelpers";

const PER_PAGE = 10;

export const formatFixedTimestamp = (timestamp) => timestamp.replace(/\B(?=(\d{3})+(?!\d))/g, ",");

export default function BanditSendersTable({senders, more}) {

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

  const sorted = sortRows(senders, orderColumn, orderDirection, {
    name: (sender) => sender.name,
    clock: (sender) => sender.started_at ? "Started " + sender.started_at : "Fixed at " + sender.fixed_timestamp,
    signal_strength: (sender) => sender.signal_strength,
    tap_count: (sender) => sender.tap_count,
    seen_with_others: (sender) => sender.seen_with_others ? 1 : 0,
    other_bssids: (sender) => sender.other_bssids,
    first_seen: (sender) => sender.first_seen,
    last_seen: (sender) => sender.last_seen
  });
  const shown = Math.max(1, Math.min(page, Math.ceil(sorted.length / PER_PAGE)));

  if (senders.length === 0) {
    return (
        <div className="alert alert-info mb-0">
          No senders were recorded. The frames of this BSSID carry no usable timestamps, or the taps did not receive
          it for long enough.
        </div>
    )
  }

  return (
      <React.Fragment>
      <table className="table table-sm table-hover table-striped mb-0">
        <thead>
        <tr>
          <th>Name {sorting("name")}</th>
          <th>Clock {sorting("clock")}</th>
          <th>Strongest Signal {sorting("signal_strength")}</th>
          <th>Recorded by Taps {sorting("tap_count")}</th>
          <th>Seen With Another Sender {sorting("seen_with_others")}</th>
          <th>Other BSSIDs {sorting("other_bssids")}</th>
          <th>First Seen {sorting("first_seen")}</th>
          <th>Last Seen {sorting("last_seen")}</th>
        </tr>
        </thead>
        <tbody>
        {sorted.slice((shown - 1) * PER_PAGE, shown * PER_PAGE).map((sender) => {
          return (
              <tr key={sender.id}>
                <td>{sender.name ? sender.name : <span className="text-muted">None</span>}</td>
                {sender.started_at
                    ? <td title={moment(sender.started_at).fromNow()}>Started {moment(sender.started_at).format()}</td>
                    : <td>Fixed at {formatFixedTimestamp(sender.fixed_timestamp)}</td>}
                <td>
                  {sender.signal_strength === null || sender.signal_strength === undefined
                      ? <span className="text-muted">Unknown</span>
                      : <SignalStrength strength={sender.signal_strength} selectedTapCount={1} />}
                </td>
                <td>{numeral(sender.tap_count).format("0,0")}</td>
                <td>{sender.seen_with_others ? "Yes" : "No"}</td>
                <td>
                  {sender.other_bssids === null || sender.other_bssids === undefined
                      ? <span className="text-muted">Unknown</span>
                      : sender.other_bssids > 0
                          ? numeral(sender.other_bssids).format("0,0") : <span className="text-muted">None</span>}
                </td>
                <td title={moment(sender.first_seen).fromNow()}>{moment(sender.first_seen).format()}</td>
                <td title={moment(sender.last_seen).fromNow()}>{moment(sender.last_seen).format()}</td>
              </tr>
          )
        })}
        </tbody>
      </table>

      {sorted.length > PER_PAGE ?
          <div className="mt-3">
            <Paginator itemCount={sorted.length} perPage={PER_PAGE} setPage={setPage} page={shown} />
          </div> : null}

      {more ?
          <p className="text-muted mb-0 mt-2">
            More senders were recorded than are listed. The table shows the {numeral(senders.length).format("0,0")}{" "}
            that were seen last.
          </p> : null}
      </React.Fragment>
  )

}
