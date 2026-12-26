import React from "react";
import numeral from "numeral";

export default function BanditDetectionLimits({limits}) {

  if (!limits || limits.length === 0) {
    return null;
  }

  const bandits = [];
  limits.forEach((limit) => {
    const key = limit.bandit_source + ":" + limit.bandit_id;
    let bandit = bandits.find((b) => b.key === key);
    if (!bandit) {
      bandit = {key: key, name: limit.bandit_name, taps: []};
      bandits.push(bandit);
    }

    bandit.taps.push(limit.tap_name);
  });

  return (
      <div className="alert alert-warning">
        <p className="mb-2">
          A tap holds up to {numeral(limits[0].limit).format("0,0")} detections of one bandit. The limit is reached
          for the bandits below.
        </p>

        <ul className="mb-0">
          {bandits.map((bandit) => {
            return (
                <li key={bandit.key} className="text-break">
                  <bdi>{bandit.name}</bdi> at {bandit.taps.map((tap, i) => {
                    return (
                        <span key={i}>
                          {i === 0 ? null : ", "}{tap ? <bdi>{tap}</bdi> : "a deleted tap"}
                        </span>
                    )
                  })}
                </li>
            )
          })}
        </ul>
      </div>
  )

}
