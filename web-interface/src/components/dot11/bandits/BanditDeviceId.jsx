import React from "react";
import FullCopy from "../../shared/FullCopy";

const SHORT_CHARACTERS = 12;

export default function BanditDeviceId({id, shortened = false}) {
  if (shortened && id.length > SHORT_CHARACTERS + 4) {
    return (
        <span className="machine-data">
          <FullCopy shortValue={id.substring(0, SHORT_CHARACTERS)} fullValue={id} />
        </span>
    )
  }

  return <span className="machine-data text-break"><bdi>{id}</bdi></span>
}
