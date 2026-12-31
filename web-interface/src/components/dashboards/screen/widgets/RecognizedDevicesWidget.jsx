import React from "react";
import numeral from "numeral";
import useSizeEm from "./useSizeEm";
import {padCount} from "./WidgetCatalog";

const ROW_HEIGHT_EM = 1.9;
const MORE_HEIGHT_EM = 1.3;

export default function RecognizedDevicesWidget({data, labels, counts, rowOf}) {

  const [ref, size] = useSizeEm();

  if (data.definitions_available === false) {
    return <div className="dashboard-widget-note">No device definitions</div>
  }

  if (counts.active === 0) {
    return <div className="dashboard-widget-note">{labels.nothingActive}</div>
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
          <span className={"v" + (counts.alerting > 0 ? " dashboard-text-alert" : "")}>
            {padCount(counts.alerting)}{counts.alertingLimited ? "+" : ""}
          </span>
          <span className="l">{labels.alerting}</span>
        </div>
        <div>
          <span className="v">{padCount(counts.recognized)}</span>
          <span className="l">Recognized</span>
        </div>
        <div>
          <span className="v">{padCount(counts.active)}</span>
          <span className="l">{labels.active}</span>
        </div>
      </div>

      {data.total_devices > 0 ?
        <div className="dashboard-devices-list">
          <div className="dashboard-devices-head">
            <span>{labels.count}</span>
            <span>{data.by_category ? "Category" : "Device"}</span>
            <span className="dashboard-devices-column-detail">{data.by_category ? null : "Detail"}</span>
          </div>

          <div className="dashboard-devices-rows" ref={ref}>
            {devices.map((device, i) => {
              const row = rowOf(device);

              return (
                <div className={"dashboard-devices-row" + (row.alerting ? " dashboard-text-alert" : "")} key={i}>
                  <span>{numeral(row.count).format("0,0")}</span>
                  <span className="dashboard-devices-name">
                    {row.alerting ? <i className="dashboard-mark"></i> : null}{device.name}
                  </span>
                  <span className="dashboard-devices-column-detail dashboard-devices-detail">
                    {row.alerting && row.named && row.named.length > 0 ? row.named.join(", ") : device.category}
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
