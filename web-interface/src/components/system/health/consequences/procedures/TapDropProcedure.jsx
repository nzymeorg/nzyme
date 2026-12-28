import React from "react";
import SolutionCounter from "./layout/SolutionCounter";
import Conditional from "./layout/Conditional";

function TapDropProcedure(props) {
  return (
      <ol className="consequence-solution-procedure">
        <li>
          <SolutionCounter counter="1" /> Identify taps with captures dropping packets using the tap details pages.
        </li>
        <li><SolutionCounter counter="2" /> <Conditional text="For each" /> tap with captures dropping packets, perform:</li>
        <li className="consequence-solution-sublist">
          <ol>
            <li>
              <SolutionCounter counter="2.1" /> Evaluate if the machine the tap is running on
              might need more resources. If it is using excessive amounts of CPU or RAM, the issue is not the buffer size
              but insufficient computing power.
            </li>
            <li>
              <SolutionCounter counter="2.2" /> <Conditional text="If" /> capture reports dropped packets on the interface,
              your system might not be able to handle the load of incoming data. Try increasing resources or system
              interface buffers. (this is specific to your operating system)
            </li>
            <li>
              <SolutionCounter counter="2.3" /> <Conditional text="If" /> capture reports dropped packets in the buffer,
              the buffer might be too small. Turn
              off <a href="https://go.nzyme.org/taps-offloading" target="_blank" rel="noopener">offloading</a> on
              the interface and try increasing
              the <a href="https://go.nzyme.org/taps-capture-buffer" target="_blank" rel="noopener">capture buffer size</a> in
              the tap configuration file.
            </li>
            <li>
              <SolutionCounter counter="2.4" /> <Conditional text="If" /> the capture is
              a <a href="https://go.nzyme.org/ethernet-remote-mirrors-dropped-packets" target="_blank" rel="noreferrer">remote mirror</a>,
              raise <code>net.core.rmem_max</code> on the tap host to the capture buffer size.
            </li>
          </ol>
        </li>
        <li>
          <SolutionCounter counter={"3"} /> Indicator will extinguish within 60 seconds after problem resolution
        </li>
      </ol>
  )
}

export default TapDropProcedure;