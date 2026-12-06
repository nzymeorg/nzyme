import React from "react";

export default function NDPHistogramError({error}) {

  const tooMuch = error.response && error.response.status === 422;

  return (
      <div className="alert alert-warning mb-0 mt-2">
        {tooMuch
            ? "The table took too long to build. Select a shorter time range or fewer taps."
            : "The table could not be loaded."}
      </div>
  )

}
