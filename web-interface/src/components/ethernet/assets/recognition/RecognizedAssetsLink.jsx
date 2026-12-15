import React from "react";
import {Link} from "react-router-dom";
import {formatCount} from "../details/AssetProfileHelpers";
import {recognizedAssetsLink} from "./DeviceDefinitionHelpers";

export default function RecognizedAssetsLink({count, field, value}) {

  if (!count) {
    return formatCount(0);
  }

  return <Link to={recognizedAssetsLink(field, value)}>{formatCount(count)}</Link>

}
