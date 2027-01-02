import React from "react";
import SolutionCounter from "./layout/SolutionCounter";
import Conditional from "./layout/Conditional";
import Indicator from "./layout/Indicator";

function MonitorTimeoutProcedure() {
  return (
      <ol className="consequence-solution-procedure">
        <li>
          <SolutionCounter counter="1" /> Find the monitor in the Nzyme node logs. Every stopped run is logged as a
          warning with the name and ID of the monitor and its tenant.
        </li>
        <li>
          <SolutionCounter counter="2" /> <Conditional text="If" /> many monitors are stopped,
          fix <Indicator text="DB Performance" /> first.
        </li>
        <li>
          <SolutionCounter counter="3" /> Reduce the lookback of the monitor or simplify its filters and the filters of
          its exclusions, regular expressions first.
        </li>
        <li>
          <SolutionCounter counter="4" /> <Conditional text="If" /> the monitor cannot be changed, disable it.
        </li>
        <li>
          <SolutionCounter counter="5" /> Indicator will extinguish after the next complete run of the monitor and 60
          minutes without a stopped run
        </li>
      </ol>
  )
}

export default MonitorTimeoutProcedure;
