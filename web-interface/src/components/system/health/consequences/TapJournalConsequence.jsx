import React from "react";
import Consequence from "../Consequence";
import TapJournalProcedure from "./procedures/TapJournalProcedure";

function TapJournalConsequence(props) {

  if (!props.show) {
    return null
  }

  return (
      <Consequence
          indicator="Tap Journal"
          color="orange"
          problem="The journal of one or more taps is filling up, not emptying, not usable, or has discarded reports."
          acceptableRange={[
            "Journal below 80% of its configured size",
            "Reports waiting but being delivered, as after a node restart",
            "Red: reports discarded in the last hour, or journal not usable"
          ]}
          consequences={[
            "Data recorded by the tap and detections based on it arrive late",
            "A full journal discards its oldest reports",
            "Without a usable journal, data recorded during an outage can be lost"
          ]}
          procedure={<TapJournalProcedure />}
      />
  )

}

export default TapJournalConsequence;
