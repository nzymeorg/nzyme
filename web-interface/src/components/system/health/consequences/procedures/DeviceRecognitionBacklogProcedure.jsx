import React from "react";
import SolutionCounter from "./layout/SolutionCounter";
import Conditional from "./layout/Conditional";
import Indicator from "./layout/Indicator";

function DeviceRecognitionBacklogProcedure() {
  return (
      <ol className="consequence-solution-procedure">
        <li>
          <SolutionCounter counter="1" /> A backlog after new device definitions arrived from Nzyme Connect, or
          after a definition or category was switched on or off, is expected: every asset is evaluated again.
          Wait for the indicator to extinguish on its own before taking further steps.
        </li>
        <li>
          <SolutionCounter counter="2" /> Check the Nzyme node logs for errors of the device recognition thread.
          An error on every run leaves all assets due.
        </li>
        <li>
          <SolutionCounter counter="3" /> <Conditional text="If" /> the node is under load,
          fix <Indicator text="Node Heap" /> <Conditional text="And" /> <Indicator text="DB Performance" /> <Conditional text="And" /> <Indicator text="DB Vacuum" /> first.
        </li>
        <li>
          <SolutionCounter counter="4" /> The indicator will extinguish within 60 seconds after no asset is
          overdue.
        </li>
      </ol>
  )
}

export default DeviceRecognitionBacklogProcedure;
