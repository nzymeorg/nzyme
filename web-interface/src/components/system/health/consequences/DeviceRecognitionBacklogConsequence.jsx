import React from "react";
import Consequence from "../Consequence";
import DeviceRecognitionBacklogProcedure from "./procedures/DeviceRecognitionBacklogProcedure";

function DeviceRecognitionBacklogConsequence(props) {

  if (!props.show) {
    return null
  }

  return (
      <Consequence
          indicator="Device Recognition Backlog"
          color="orange"
          problem="Device recognition evaluates an asset again when new evidence of it was recorded, and all assets
                  when new device definitions arrive. Assets have been waiting for their evaluation for longer than
                  expected, so the node is not keeping up, or the device recognition thread is not running."
          acceptableRange={[
            "An asset is evaluated within 30 minutes of becoming due"
          ]}
          consequences={[
            "Results of device recognition and vampire alerts lag behind. The orange state means a delay of more " +
            "than 30 minutes, the red state a delay of more than three hours.",
            "No asset is skipped. Assets stay due until they are evaluated."
          ]}
          procedure={<DeviceRecognitionBacklogProcedure />}
      />
  )

}

export default DeviceRecognitionBacklogConsequence;
