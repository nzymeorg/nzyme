import React from "react";
import numeral from "numeral";
import {truncate} from "../../../../util/Tools";

export default function RemoteAccessFieldValue({field, value, short}) {

  if (value === null || value === undefined || value === "") {
    return <span className="text-muted">n/a</span>
  }

  switch (field.type) {
    case "flag":
      return value ? "Yes" : "No";
    case "number":
      return numeral(value).format("0");
    case "authentication":
      return value === "NotObserved" ? "Not Observed" : value;
    default:
      return short ? <span title={value}>{truncate(value, 20, false)}</span> : value;
  }

}
