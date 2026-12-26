import React, {useEffect, useState} from "react";
import moment from "moment";
import Dot11Service from "../../../services/Dot11Service";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import TrilaterationBuilding from "../../shared/floorplan/TrilaterationBuilding";
import {Absolute, Presets} from "../../shared/timerange/TimeRange";
import {useApplyTimeRange, useUrlTimeRange} from "../../shared/timerange/TimeRangeUrl";
import {formatFixedTimestamp} from "./BanditSendersTable";

const dot11Service = new Dot11Service();

const WINDOW_MINUTES = 15;

const defaultTimeRange = (lastSeen) => {
  if (moment().diff(moment(lastSeen), "minutes") < WINDOW_MINUTES) {
    return Presets.RELATIVE_MINUTES_15;
  }

  return Absolute(moment(lastSeen).subtract(WINDOW_MINUTES, "minutes").toDate(),
      moment(lastSeen).add(1, "minutes").toDate());
}

const ALL_SENDERS = "all";

const CLOCK_TOLERANCE_MS = 3000;

// The ID of a sender is its clock and moves with it, so a selection is found by the nearest one of the same kind.
const senderOf = (senders, id) => {
  const [clock, value] = id.split(":");
  const distance = (sender) => Math.abs(Number(sender.id.split(":")[1]) - Number(value));

  return senders
      .filter((sender) => sender.clock === clock && distance(sender) <= CLOCK_TOLERANCE_MS)
      .sort((a, b) => distance(a) - distance(b))[0];
}

const senderTitle = (sender) => {
  const clock = sender.started_at
      ? "device started " + moment(sender.started_at).format()
      : "fixed timestamp " + formatFixedTimestamp(sender.fixed_timestamp);

  return sender.name ? sender.name + ", " + clock : clock.charAt(0).toUpperCase() + clock.slice(1);
}

export default function BanditDetectionLocation({uuid, organizationId, tenantId, lastSeen, senders = []}) {

  const [timeRange, setTimeRange] = useUrlTimeRange(defaultTimeRange(lastSeen), "trilateration");
  const applyTimeRange = useApplyTimeRange(setTimeRange, "trilateration");

  const [result, setResult] = useState(null);
  const [error, setError] = useState(null);
  const [revision, setRevision] = useState(0);
  const [selection, setSelection] = useState(null);

  const several = senders.length > 1;
  const selected = selection === null || selection === ALL_SENDERS ? null : senderOf(senders, selection);
  const sender = !several || selection === ALL_SENDERS ? null
      : (selected || (selection === null ? senders[0] : null));
  const senderGone = several && selection !== null && selection !== ALL_SENDERS && !selected;
  const senderId = sender ? sender.id : null;

  const onSenderSelected = (value) => {
    setSelection(value);

    const chosen = value === ALL_SENDERS ? null : senderOf(senders, value);
    if (chosen) {
      applyTimeRange(defaultTimeRange(chosen.last_seen));
    }
  }

  useEffect(() => {
    let current = true;

    setResult(null);
    if (senderGone) {
      setError("The selected sender is no longer listed. Select another sender.");
      return;
    }

    dot11Service.findBanditDetectionLocation(uuid, organizationId, tenantId, senderId, timeRange,
        (response) => current && setResult(response), (message) => current && setError(message));

    return () => {
      current = false;
    }
  }, [uuid, organizationId, tenantId, senderId, senderGone, timeRange, revision]);

  const refresh = () => setRevision((previous) => previous + 1);

  return (
      <div className="card">
        <div className="card-body">
          <CardTitleWithControls title="Physical Location / Trilateration"
                                 helpLink="https://go.nzyme.org/wifi-trilateration"
                                 urlKey="trilateration"
                                 timeRange={timeRange}
                                 setTimeRange={setTimeRange} />

          {several ?
              <React.Fragment>
                <div className="d-flex align-items-center mb-2">
                  <label htmlFor="bandit-location-sender" className="me-2 small text-muted mb-0">Sender</label>
                  <select id="bandit-location-sender"
                          className="form-select form-select-sm w-auto"
                          value={senderGone ? "" : (sender === null ? ALL_SENDERS : sender.id)}
                          onChange={(e) => onSenderSelected(e.target.value)}>
                    {senderGone ? <option value="">No longer listed</option> : null}
                    {senders.map((s) => <option key={s.id} value={s.id}>{senderTitle(s)}</option>)}
                    <option value={ALL_SENDERS}>All senders, from the signal of the BSSID</option>
                  </select>
                </div>
              </React.Fragment> : null}

          <TrilaterationBuilding data={result}
                                 source={uuid + (senderId === null ? "" : senderId)}
                                 error={error}
                                 onRetry={refresh}
                                 onRefresh={refresh}
                                 timeRange={timeRange}
                                 setTimeRange={applyTimeRange} />
        </div>
      </div>
  )

}
