import React from "react";
import numeral from "numeral";
import useSizeEm from "./useSizeEm";
import {padCount} from "./WidgetCatalog";

const ROW_HEIGHT_EM = 1.9;
const MORE_HEIGHT_EM = 1.3;

export default function DevicesWidget({data}) {

  const [ref, size] = useSizeEm();

  // Without definitions nothing is recognized. A row of zeroes would read as a network without vampires.
  if (data.definitions_available === false) {
    return <div className="dashboard-widget-note">No device definitions</div>
  }

  if (data.active_assets === 0) {
    return <div className="dashboard-widget-note">No active assets</div>
  }

  const fitting = Math.floor(size.height/ROW_HEIGHT_EM);
  const shown = data.total_devices > fitting
    ? Math.max(0, Math.floor((size.height - MORE_HEIGHT_EM)/ROW_HEIGHT_EM)) : fitting;
  const devices = data.devices.slice(0, shown);
  const hidden = data.total_devices - devices.length;

  return (
    <div className="dashboard-devices">
      <div className="dashboard-devices-readouts">
        <div>
          <span className={"v" + (data.vampire_assets > 0 ? " dashboard-text-alert" : "")}>
            {padCount(data.vampire_assets)}{data.vampires_limited ? "+" : ""}
          </span>
          <span className="l">Vampires</span>
        </div>
        <div>
          <span className="v">{padCount(data.recognized_assets)}</span>
          <span className="l">Recognized</span>
        </div>
        <div>
          <span className="v">{padCount(data.active_assets)}</span>
          <span className="l">Active assets</span>
        </div>
      </div>

      {data.total_devices > 0 ?
        <div className="dashboard-devices-list">
          <div className="dashboard-devices-head">
            <span>Assets</span>
            <span>{data.by_category ? "Category" : "Device"}</span>
            <span className="dashboard-devices-column-detail">{data.by_category ? null : "Detail"}</span>
          </div>

          <div className="dashboard-devices-rows" ref={ref}>
            {devices.map((device, i) => {
              const vampire = device.vampire_assets > 0;

              return (
                <div className={"dashboard-devices-row" + (vampire ? " dashboard-text-alert" : "")} key={i}>
                  <span>{numeral(device.assets).format("0,0")}</span>
                  <span className="dashboard-devices-name">
                    {vampire ? <i className="dashboard-mark"></i> : null}{device.name}
                  </span>
                  <span className="dashboard-devices-column-detail dashboard-devices-detail">
                    {vampire && device.vampire_asset_names
                      ? device.vampire_asset_names.join(", ") : device.category}
                  </span>
                </div>
              )
            })}

            {hidden > 0 ?
              <div className="dashboard-widget-more">+{numeral(hidden).format("0,0")} more</div> : null}
          </div>
        </div> : null}
    </div>
  )

}
