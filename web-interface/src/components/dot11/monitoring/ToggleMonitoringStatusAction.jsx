import React, {useState} from "react";
import Dot11Service from "../../../services/Dot11Service";
import {toast} from "react-toastify";
import {PageAction} from "../../shared/PageActions";

const dot11Service = new Dot11Service();

function ToggleMonitoringStatusAction(props) {

  const bumpRevision = props.bumpRevision;
  const ssid = props.ssid;

  const [submitting, setSubmitting] = useState(false);

  const enable = () => {
    setSubmitting(true);
    dot11Service.enableMonitoredNetwork(ssid.uuid, function() {
      bumpRevision();
      toast.success("Monitoring enabled.");
      setSubmitting(false);
    }, function () {
      toast.error("Could not enable monitoring. Please check Nzyme log file.");
      setSubmitting(false);
    });
  }

  const disable = () => {
    setSubmitting(true);
    dot11Service.disableMonitoredNetwork(ssid.uuid, function() {
      bumpRevision();
      toast.success("Monitoring disabled.");
      setSubmitting(false);
    }, function () {
      toast.error("Could not disable monitoring. Please check Nzyme log file.");
      setSubmitting(false);
    });
  }

  return (
      <PageAction onClick={ssid.is_enabled ? disable : enable} disabled={submitting}>
        {ssid.is_enabled ? "Disable Monitoring" : "Enable Monitoring"}
      </PageAction>
  )

}

export default ToggleMonitoringStatusAction;