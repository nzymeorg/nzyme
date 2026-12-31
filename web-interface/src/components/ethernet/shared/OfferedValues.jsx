import React from "react";
import InlineValue from "../../shared/InlineValue";

export default function OfferedValues({values, chosen, nameOf, limit}) {

  if (!values || values.length === 0) {
    return <span className="text-muted">None</span>
  }

  const name = (value) => nameOf ? nameOf(value) : value;

  return (
      <React.Fragment>
        {values.map((value, i) => (
            <React.Fragment key={i}>
              {i > 0 ? ", " : null}
              {value === chosen ? <InlineValue>{name(value)}</InlineValue> : name(value)}
            </React.Fragment>
        ))}
        {" "}
        <span className="text-muted">
          ({values.length}{limit && values.length >= limit ? ", the most that is recorded" : null})
        </span>
      </React.Fragment>
  )

}
