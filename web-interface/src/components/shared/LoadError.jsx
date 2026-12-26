import React from "react";

export default function LoadError({error, name, className}) {

  const tookTooLong = error.response && error.response.status === 422;

  return (
      <div className={"alert alert-warning mb-0" + (className ? " " + className : "")}>
        {tookTooLong
            ? "The " + name + " took too long to load. Select a shorter time range or fewer taps."
            : "The " + name + " could not be loaded."}
      </div>
  )

}
