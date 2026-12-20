import React from "react";
import numeral from "numeral";
import {countryCodeToName} from "../../monitoring/CountryCodes";

// The node returns no more.
const LIMIT = 10;

export default function SSIDCountryCodes({countryCodes}) {

  if (!countryCodes || countryCodes.length === 0) {
    return <span className="text-muted">Not recorded</span>
  }

  if (countryCodes.length === 1) {
    return countryCodeToName(countryCodes[0].country_code);
  }

  return (
      <React.Fragment>
        {countryCodes.map((c, i) => {
          return (
              <React.Fragment key={c.country_code}>
                {i > 0 ? ", " : null}
                {countryCodeToName(c.country_code)}{" "}
                <span className="text-muted">
                  ({numeral(c.frames).format("0,0")} {c.frames === 1 ? "frame" : "frames"})
                </span>
              </React.Fragment>
          )
        })}
        {countryCodes.length >= LIMIT ? ". Only the " + LIMIT + " values with the most frames are shown." : null}
      </React.Fragment>
  )

}
