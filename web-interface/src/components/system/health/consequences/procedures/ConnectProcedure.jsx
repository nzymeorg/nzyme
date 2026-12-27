import {Link} from "react-router-dom";
import React from "react";
import SolutionCounter from "./layout/SolutionCounter";
import Conditional from "./layout/Conditional";
import ApiRoutes from "../../../../../util/ApiRoutes";

function ConnectProcedure() {
  return (
      <ol className="consequence-solution-procedure">
        <li>
          <SolutionCounter counter="1" /> Open the <Link to={ApiRoutes.SYSTEM.CONNECT}>Connect</Link> page and check
          the <a href="https://go.nzyme.org/connect-status" target="_blank" rel="noreferrer">connection status</a>.
        </li>
        <li>
          <SolutionCounter counter="2" /> Make sure every Nzyme node can reach the Connect API over HTTPS. Check
          firewalls, proxies and DNS resolution on the nodes.
        </li>
        <li>
          <SolutionCounter counter="3" /> Check the node logs for errors of the Connect status reporter and
          for &quot;Could not refresh Connect data&quot; errors.
        </li>
        <li>
          <SolutionCounter counter="4" /> <Conditional text="If" /> a node cannot store Connect data, make sure
          its <code>data_directory</code> is writable by the user Nzyme runs as and has free disk space.
        </li>
        <li>
          <SolutionCounter counter="5" /> <Conditional text="If" /> you no longer want to use Connect, disable it
          on the Connect page. The indicator is not applicable while Connect is disabled.
        </li>
      </ol>
  )
}

export default ConnectProcedure;
