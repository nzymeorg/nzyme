import React from "react";
import SolutionCounter from "./layout/SolutionCounter";
import Conditional from "./layout/Conditional";

function TapOffloadProcedure(props) {
  return (
      <ol className="consequence-solution-procedure">
        <li>
          <SolutionCounter counter="1" /> Identify affected taps using
          the <a href="https://go.nzyme.org/taps-offload-indicator" target="_blank" rel="noopener">Offloading</a> column
          of the capture configuration on the tap details pages, or by looking for &quot;Offloading is turned
          on&quot; warnings in the local Nzyme tap log. The warning names the command to fix it.
        </li>
        <li><SolutionCounter counter="2" /> <Conditional text="For each" /> listed interface of an affected tap:</li>
        <li className="consequence-solution-sublist">
          <ol>
            <li>
              <SolutionCounter counter="2.1" /> Turn off every listed feature on the tap host, for example
              with <code>ethtool -K enp6s0 gro off gso off tso off</code>. An interface listed with its own name is
              one that the capture interface is built on, like a port of a bond.
            </li>
            <li>
              <SolutionCounter counter="2.2" /> <a href="https://go.nzyme.org/taps-offloading-permanent" target="_blank" rel="noopener">Make
              the setting permanent</a>. It is lost when the tap host restarts.
            </li>
          </ol>
        </li>
        <li>
          <SolutionCounter counter={"3"} /> Indicator will extinguish within two minutes after problem resolution
        </li>
      </ol>
  )
}

export default TapOffloadProcedure;
