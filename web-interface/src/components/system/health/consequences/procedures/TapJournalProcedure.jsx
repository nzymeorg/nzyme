import React from "react";
import SolutionCounter from "./layout/SolutionCounter";
import Conditional from "./layout/Conditional";

function TapJournalProcedure(props) {
  return (
      <ol className="consequence-solution-procedure">
        <li>
          <SolutionCounter counter="1" /> Identify affected taps using the journal warning on the tap details pages
          or the Journal panel of <code>nzyme-util tap top</code>.
        </li>
        <li><SolutionCounter counter="2" /> <Conditional text="For each" /> affected tap, perform:</li>
        <li className="consequence-solution-sublist">
          <ol>
            <li>
              <SolutionCounter counter="2.1" /> <Conditional text="If" /> <code>journal.disk.usable</code> is 0,
              make sure
              the <a href="https://go.nzyme.org/taps-journal-config" target="_blank" rel="noopener">journal directory</a> exists,
              is writable by the tap user and has more than 256 MiB of free space.
            </li>
            <li>
              <SolutionCounter counter="2.2" /> <Conditional text="If" /> <code>journal.pending.reports</code> is
              not going down, resolve the connection problem or node error named by the &quot;Table reports&quot;
              or &quot;Not catching up&quot; warnings in the local Nzyme tap log.
            </li>
            <li>
              <SolutionCounter counter="2.3" /> <Conditional text="If" /> the journal is over 80% full or discarded
              reports for being full, resolve 2.2 first.
              Increase <a href="https://go.nzyme.org/taps-journal-size" target="_blank" rel="noopener"><code>max_size_bytes</code></a> in
              the tap configuration if such outages are expected.
            </li>
            <li>
              <SolutionCounter counter="2.4" /> <Conditional text="If" /> <code>journal.discarded.rejected.last_hour</code> is
              above 0, make sure tap and nodes run the same version. The &quot;Leader refused&quot; lines in the
              tap log and the node log name
              the <a href="https://go.nzyme.org/taps-journal-discards" target="_blank" rel="noopener">discarded reports</a>.
            </li>
          </ol>
        </li>
        <li>
          <SolutionCounter counter={"3"} /> Indicator will extinguish within two minutes after problem resolution, or
          one hour after the last discarded report
        </li>
      </ol>
  )
}

export default TapJournalProcedure;
