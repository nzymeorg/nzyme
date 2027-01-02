import React from "react";
import Consequence from "../Consequence";
import MonitorTimeoutProcedure from "./procedures/MonitorTimeoutProcedure";

function MonitorTimeoutConsequence(props) {

  if (!props.show) {
    return null
  }

  return (
      <Consequence
          indicator="Monitor Timeout"
          color="orange"
          problem="At least one run of a monitor was stopped at the time limit of two minutes. A stopped run counts
                  nothing."
          acceptableRange={[
            "No enabled monitor whose last run was stopped",
            "No run of an enabled monitor stopped in the last 60 minutes"
          ]}
          consequences={[
            "The monitor raises no alert for the time of the stopped run",
            "Other monitors run late, because a node runs monitors one after the other"
          ]}
          procedure={<MonitorTimeoutProcedure />}
      />
  )

}

export default MonitorTimeoutConsequence;
