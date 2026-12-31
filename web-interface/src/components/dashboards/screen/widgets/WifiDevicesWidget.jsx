import React from "react";
import RecognizedDevicesWidget from "./RecognizedDevicesWidget";

const LABELS = {alerting: "Bandits", active: "BSSIDs", count: "BSSIDs", nothingActive: "No BSSIDs"};

export default function WifiDevicesWidget({data}) {

  return <RecognizedDevicesWidget data={data}
                                  labels={LABELS}
                                  counts={{
                                    alerting: data.bandit_bssids,
                                    alertingLimited: false,
                                    recognized: data.recognized_bssids,
                                    active: data.active_bssids
                                  }}
                                  rowOf={(device) => ({
                                    count: device.bssids,
                                    alerting: device.bandit_bssids > 0,
                                    named: device.bandit_bssid_addresses
                                  })} />

}
