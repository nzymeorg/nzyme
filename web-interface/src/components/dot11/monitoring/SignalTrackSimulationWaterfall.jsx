import React, {useEffect, useState} from "react";
import Dot11Service from "../../../services/Dot11Service";
import LoadingSpinner from "../../misc/LoadingSpinner";
import SignalTrackWaterfallChart from "../bssids/ssids/SignalTrackWaterfallChart";

const dot11Service = new Dot11Service();

const HEIGHT = 350;

function SignalTrackSimulationWaterfall(props) {

  const uuid = props.uuid;
  const source = props.source;
  const configuration = props.configuration;

  const [waterfall, setWaterfall] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();

    setWaterfall(null);
    setFailed(false);

    dot11Service.simulateSignalTrackWaterfall(
        uuid, source.bssid, source.frequency, source.tap_uuid, configuration,
        (response) => setWaterfall(response.data), () => setFailed(true), controller.signal
    );

    return () => controller.abort();
  }, [uuid, source.bssid, source.frequency, source.tap_uuid, configuration]);

  if (failed) {
    return <div className="alert alert-warning mb-0">Could not load signal waterfall.</div>
  }

  if (!waterfall) {
    return <div style={{height: HEIGHT}}><LoadingSpinner /></div>
  }

  return (
      <React.Fragment>
        <SignalTrackWaterfallChart waterfall={waterfall} height={HEIGHT} />
        <p className="text-muted mt-2 mb-0">Signal tracks of the simulated configuration.</p>
      </React.Fragment>
  )

}

export default SignalTrackSimulationWaterfall;
