import React from "react";
import numeral from "numeral";

export default function SignalTrackStatus({tracks, simultaneous, split, limited, limit}) {

  const limitNotice = limited ? " (limit of " + numeral(limit).format("0,0") + " signal tracks reached)" : "";

  if (!tracks) {
    return <span className={limited ? "text-danger" : "text-muted"}>No signal track{limitNotice}</span>
  }

  if (simultaneous > 0) {
    return (
        <span className="text-danger">
          {tracks} signal tracks{simultaneous < tracks ? ", " + simultaneous : ""} at the same time{limitNotice}
        </span>
    )
  }

  return (
      <span className={limited ? "text-danger" : "text-success"}>
        {tracks === 1 ? "1 signal track" : tracks + " signal tracks, "
            + (split ? "frames of one transmitter" : "not at the same time")}{limitNotice}
      </span>
  )

}
