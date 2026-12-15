import React from "react";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import DeviceDefinitionsUnavailableText from "./DeviceDefinitionsUnavailableText";

export default function DeviceDefinitionsUnavailableCard() {

  return (
    <div className="row mt-3">
      <div className="col-12">
        <div className="card">
          <div className="card-body">
            <CardTitleWithControls title="Device Definitions" helpLink="https://go.nzyme.org/ethernet-device-recognition" />

            <p className="mb-0"><DeviceDefinitionsUnavailableText /></p>
          </div>
        </div>
      </div>
    </div>
  )

}
