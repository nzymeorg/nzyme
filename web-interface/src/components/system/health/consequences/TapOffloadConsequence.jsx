import React from "react";
import Consequence from "../Consequence";
import TapOffloadProcedure from "./procedures/TapOffloadProcedure";

function TapOffloadConsequence(props) {

  if (!props.show) {
    return null
  }

  return (
      <Consequence
          indicator="Tap Offload"
          color="red"
          problem="One or more taps capture on an Ethernet interface that has offloading turned on."
          acceptableRange={[
            "n/a"
          ]}
          consequences={[
            "Capture buffer holds about forty times fewer packets",
            "Tap will miss data under load",
            "Tap records merged or cut off packets"
          ]}
          procedure={<TapOffloadProcedure />}
      />
  )

}

export default TapOffloadConsequence;
