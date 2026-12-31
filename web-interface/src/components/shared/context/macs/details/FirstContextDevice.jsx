import React from "react";
import numeral from "numeral";
import {truncate} from "../../../../../util/Tools";

export default function FirstContextDevice({names, alert = false}) {

  if (!names || names.length === 0) {
    return <span className="text-muted">None</span>
  }

  if (names.length === 1) {
    return <span className={alert ? "text-danger" : null} title={names[0]}>{truncate(names[0], 28)}</span>
  }

  return (
      <span className={alert ? "text-danger" : null} title={names.join(", ")}>
        {truncate(names[0], 20)} ({numeral(names.length).format("0,0")} total)
      </span>
  )

}
