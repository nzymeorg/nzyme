import React from "react";

export default function BanditDetectionActiveIndicator({active, excluded, definitionExists, detectionEnabled,
                                                        banditEnabled}) {

  if (active) {
    return <i className="fa-solid fa-circle text-success blink"
              title="Detection is active. It was seen in the previous 5 minutes."></i>
  }

  if (definitionExists === false) {
    return <i className="fa-solid fa-circle text-muted"
              title="Detection is not active. The definition of the bandit is no longer available."></i>
  }

  if (detectionEnabled === false) {
    return <i className="fa-solid fa-circle text-muted"
              title="Detection is not active. The detection of this bandit is switched off in the settings."></i>
  }

  if (banditEnabled === false) {
    return <i className="fa-solid fa-circle text-muted"
              title="Detection is not active. The bandit is disabled."></i>
  }

  if (excluded) {
    return <i className="fa-solid fa-circle text-muted"
              title="Detection is not active. An exclusion leaves it out."></i>
  }

  return <i className="fa-solid fa-circle text-muted"
            title="Detection is not active. It was not seen in the previous 5 minutes."></i>

}
