import React, {useContext, useEffect, useState} from "react";
import {Link} from "react-router-dom";
import Dot11Service from "../../../../services/Dot11Service";
import ApiRoutes from "../../../../util/ApiRoutes";
import {TapContext} from "../../../../App";

const dot11Service = new Dot11Service();

export default function RecognizedAs({bssid, timeRange}) {

  const selectedTaps = useContext(TapContext).taps;
  const tapsKey = Array.isArray(selectedTaps) ? selectedTaps.join(",") : selectedTaps;

  const [devices, setDevices] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const request = new AbortController();

    setDevices(null);
    setFailed(false);
    dot11Service.findRecognizedDevicesOfBssid(bssid, timeRange, selectedTaps, setDevices, () => setFailed(true),
        request.signal);

    return () => request.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bssid, timeRange, tapsKey]);

  if (failed) {
    return <span className="text-muted">Not available</span>
  }

  if (!devices) {
    return <span className="text-muted">Loading ...</span>
  }

  if (devices.devices.length === 0) {
    return <span className="text-muted">None</span>
  }

  const definitions = devices.devices.map((device) => device.definition);
  return [...definitions.filter((d) => d.bandit), ...definitions.filter((d) => !d.bandit)].map((definition, i) => {
    return (
        <React.Fragment key={definition.id}>
          {i > 0 ? ", " : null}
          <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.DETAILS(definition.id)}
                className={definition.bandit ? "text-danger" : null}>
            <bdi>{definition.name}</bdi>
          </Link>
        </React.Fragment>
    )
  });

}
