import {Link} from "react-router-dom";
import React, {useContext} from "react";
import ApiRoutes from "../../../../util/ApiRoutes";
import {UserContext} from "../../../../App";

const STATE_BUFFERING = 1;
const FILLING_PERCENT = 80;

const journal = <a href="https://go.nzyme.org/taps-journal" target="_blank" rel="noopener">journal</a>;

// "in the last ..." needs a number: moment's humanize() says "a minute".
const span = (seconds) => {
  if (seconds < 120) {
    return Math.round(seconds) + " seconds";
  }

  if (seconds < 7200) {
    return Math.round(seconds / 60) + " minutes";
  }

  if (seconds < 172800) {
    return Math.round(seconds / 3600) + " hours";
  }

  return Math.round(seconds / 86400) + " days";
}

function TapJournalWarning(props) {

  const user = useContext(UserContext);

  if (!props.tap || !props.tap.active || !props.gauges) {
    return null;
  }

  const gauge = (name) => {
    const found = props.gauges[name];
    return found && found.metric_value != null ? Number(found.metric_value) : null;
  }

  const instructions = user.is_superadmin
      ? <React.Fragment>Please follow instructions in the{' '}
          <Link to={ApiRoutes.SYSTEM.HEALTH.INDEX}>Health Console</Link> to fix this issue.</React.Fragment>
      : "The log on the machine the tap runs on names the reason.";

  if (gauge("journal.disk.usable") === 0) {
    return (
        <div className="alert alert-danger">
          <i className="fa-solid fa-triangle-exclamation"></i> This tap cannot write its {journal} and keeps reports
          it cannot deliver in memory only. They are lost when the tap stops. {instructions}
        </div>
    )
  }

  if (gauge("journal.discarded.overflow.last_hour") > 0 || gauge("journal.discarded.rejected.last_hour") > 0) {
    return (
        <div className="alert alert-danger">
          <i className="fa-solid fa-triangle-exclamation"></i> In the last hour, this tap discarded reports from
          its {journal} that it could not deliver to a node. {instructions}
        </div>
    )
  }

  const behindSeconds = gauge("journal.pending.oldest_age_seconds");
  const maxBytes = gauge("journal.disk.max_bytes");
  const fill = maxBytes > 0 ? Math.min(100, Math.floor(gauge("journal.disk.bytes") / maxBytes * 100)) : 0;
  const filling = fill >= FILLING_PERCENT;

  if (behindSeconds > 60) {
    return (
        <div className="alert alert-warning">
          <i className="fa-solid fa-triangle-exclamation"></i>{' '}
          {gauge("journal.state") === STATE_BUFFERING
              ? <React.Fragment>This tap cannot deliver its reports to a node at the moment and keeps them in
                  its {journal}.</React.Fragment>
              : <React.Fragment>This tap is delivering reports from its {journal} that it could not deliver
                  earlier.</React.Fragment>}{' '}
          Data it recorded in the last {span(behindSeconds)} is not complete yet.
          {filling ? " Its journal is " + fill + "% full. A full journal discards its oldest reports." : null}
        </div>
    )
  }

  if (filling) {
    return (
        <div className="alert alert-warning">
          <i className="fa-solid fa-triangle-exclamation"></i> The {journal} of this tap is {fill}% full. A full
          journal discards its oldest reports.
        </div>
    )
  }

  return null;

}

export default TapJournalWarning;
