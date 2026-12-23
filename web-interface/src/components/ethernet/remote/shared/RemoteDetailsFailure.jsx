import React from "react";

export default function RemoteDetailsFailure({error}) {

  const tooMuch = error.response && error.response.status === 422;

  return (
      <div className="alert alert-warning mb-0 mt-3">
        {tooMuch
            ? "The details took too long to load. Select fewer taps or a shorter time range."
            : "The details could not be loaded."}
      </div>
  )

}
