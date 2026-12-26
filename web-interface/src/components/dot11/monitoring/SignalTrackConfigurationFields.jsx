import React from "react";
import {onNumberInputKeyDown} from "../../../util/Tools";

const LIMITS = {
  frame_threshold: {min: 1, max: 100},
  gap_threshold: {min: 0, max: 50},
  minimum_duration: {min: 1, max: 240}
};

const valid = (value, limits) => {
  const parsed = parseInt(value, 10);
  return /^\d+$/.test(String(value).trim()) && parsed >= limits.min && parsed <= limits.max;
}

export function signalTrackConfigurationValid(configuration) {
  return Object.keys(LIMITS).every((key) => valid(configuration[key], LIMITS[key]));
}

export function parseSignalTrackConfiguration(configuration) {
  return {
    frame_threshold: parseInt(configuration.frame_threshold, 10),
    gap_threshold: parseInt(configuration.gap_threshold, 10),
    minimum_duration: parseInt(configuration.minimum_duration, 10)
  }
}

function Field(props) {

  const id = "signal_track_" + props.name;
  const limits = LIMITS[props.name];
  const value = props.configuration[props.name];

  return (
      <div className="mb-3">
        <label htmlFor={id} className="form-label">{props.label}</label>
        <div className="input-group" style={{width: 200}}>
          <input type="number"
                 className={"form-control" + (valid(value, limits) ? "" : " is-invalid")}
                 id={id}
                 value={value}
                 min={limits.min}
                 max={limits.max}
                 onKeyDown={onNumberInputKeyDown}
                 onChange={(e) => props.onChange({...props.configuration, [props.name]: e.target.value})} />
          <span className="input-group-text">{props.unit}</span>
        </div>
        <div className="form-text">
          {props.children}{' '}
          Between {limits.min} and {limits.max}.{' '}
          <strong>Default:</strong> {props.defaults[props.name + "_default"]}
        </div>
      </div>
  )

}

export default function SignalTrackConfigurationFields(props) {

  const shared = {
    configuration: props.configuration,
    onChange: props.onChange,
    defaults: props.defaults
  };

  return (
      <React.Fragment>
        <Field {...shared} name="frame_threshold" label="Frame Threshold" unit="%">
          Minimum share of the frames of the signal with the most frames that another signal needs to be a track.
        </Field>

        <Field {...shared} name="gap_threshold" label="Gap Threshold" unit="dBm">
          Largest gap without signal inside of one track.
        </Field>

        <Field {...shared} name="minimum_duration" label="Minimum Duration" unit="minutes">
          Shortest time that counts for a track and for two tracks at the same time.
        </Field>
      </React.Fragment>
  )

}
