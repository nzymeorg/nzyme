import React from "react";
import {Link} from "react-router-dom";
import {recognizedAssetsLink} from "./DeviceDefinitionHelpers";

export default function AssetsFilterLink({field, value, title}) {

  return (
    <Link to={recognizedAssetsLink(field, value)} title={title}>
      <i className="fa-brands fa-searchengin filter-value hide-narrow"></i>
    </Link>
  )

}
