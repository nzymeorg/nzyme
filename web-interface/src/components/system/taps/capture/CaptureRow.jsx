import {Link} from "react-router-dom";
import React from 'react'
import numeral from 'numeral'
import ApiRoutes from "../../../../util/ApiRoutes";
import {sanitizeHtml} from "../../../../util/Tools";

function CaptureRow (props) {
  const c = props.capture
  const tap = props.tap;

  const captureType = (capture_type) => {
    switch (capture_type) {
      case "WiFi": return "WiFi Acquisition";
      case "WiFiEngagement": return "WiFi Engagement";
      default: return capture_type;
    }
  }

  const offloading = () => {
    if (c.capture_type !== "Ethernet") {
      return <span className="text-muted">n/a</span>;
    }

    if (!c.offloads) {
      return <span className="text-muted">Unknown</span>;
    }

    if (c.offloads.length === 0) {
      return "Off";
    }

    const interfaces = [...new Set(c.offloads.map((o) => o.interface_name))];

    return interfaces.map((name) => {
      const features = c.offloads.filter((o) => o.interface_name === name).map((o) => o.feature).join(", ");

      return (
          <div key={name} className="text-danger">
            {name === c.interface_name ? features : name + ": " + features}
          </div>
      );
    });
  }

  return (
    <tr>
      <td>{c.interface_name}</td>
      <td>{captureType(c.capture_type)}</td>
      <td>
        <Link to={ApiRoutes.SYSTEM.TAPS.METRICDETAILS(tap.uuid, "gauge", "captures." + sanitizeHtml(c.interface_name.toLowerCase()) + ".received")}>
         {numeral(c.received).format('0,0')}
       </Link>
      </td>
      <td>
        <Link to={ApiRoutes.SYSTEM.TAPS.METRICDETAILS(tap.uuid, "gauge", "captures." + sanitizeHtml(c.interface_name.toLowerCase()) + ".dropped_if")}>
          {numeral(c.dropped_interface).format('0,0')}
        </Link>
      </td>
      <td>
        <Link to={ApiRoutes.SYSTEM.TAPS.METRICDETAILS(tap.uuid, "gauge", "captures." + sanitizeHtml(c.interface_name.toLowerCase()) + ".dropped_buffer")}>
          {numeral(c.dropped_buffer).format('0,0')}
        </Link>
      </td>
      <td>{offloading()}</td>
    </tr>
  )
}

export default CaptureRow
