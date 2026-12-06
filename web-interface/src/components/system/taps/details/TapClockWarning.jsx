import {Link} from "react-router-dom";
import React, {useContext} from "react";
import ApiRoutes from "../../../../util/ApiRoutes";
import {UserContext} from "../../../../App";

function TapClockWarning(props) {

  const user = useContext(UserContext);

  if (!props.tap || !props.tap.active || !(props.tap.clock_drift_ms < -5000 || props.tap.clock_drift_ms > 5000)) {
    return null;
  }

  return (
      <div className="alert alert-danger">
        <i className="fa-solid fa-triangle-exclamation"></i> The local system clock of this tap appears to be not
        synchronized with world reference time.{' '}
        {user.is_superadmin
            ? <React.Fragment>Please follow instructions in the{' '}
                <Link to={ApiRoutes.SYSTEM.HEALTH.INDEX}>Health Console</Link> to fix this issue.</React.Fragment>
            : "Synchronize the clock of the machine the tap runs on."}
      </div>
  )

}

export default TapClockWarning;
