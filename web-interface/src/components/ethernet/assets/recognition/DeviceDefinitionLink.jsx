import React from "react";
import {Link} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";

export default function DeviceDefinitionLink({id, name, linked = true}) {

  const label = name ? name : <span className="machine-data">{id}</span>;

  if (!linked || !id) {
    return label;
  }

  return <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITION_DETAILS(id)}>{label}</Link>

}
