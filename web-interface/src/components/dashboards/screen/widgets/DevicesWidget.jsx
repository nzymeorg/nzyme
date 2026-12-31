import React from "react";
import RecognizedDevicesWidget from "./RecognizedDevicesWidget";

const LABELS = {alerting: "Vampires", active: "Active assets", count: "Assets", nothingActive: "No active assets"};

export default function DevicesWidget({data}) {

  return <RecognizedDevicesWidget data={data}
                                  labels={LABELS}
                                  counts={{
                                    alerting: data.vampire_assets,
                                    alertingLimited: data.vampires_limited,
                                    recognized: data.recognized_assets,
                                    active: data.active_assets
                                  }}
                                  rowOf={(device) => ({
                                    count: device.assets,
                                    alerting: device.vampire_assets > 0,
                                    named: device.vampire_asset_names
                                  })} />

}
