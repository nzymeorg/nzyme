import numeral from "numeral";

export const MAX_MONITOR_MINUTES = 10080;

export const minutes = (value) => numeral(value).format("0,0") + (value === 1 ? " Minute" : " Minutes");

// The node explains why it refused a change of a monitor in these answers.
const EXPLAINED = [403, 409, 422];

export const refusalMessage = (error, fallback) => {
  const response = error ? error.response : null;

  if (response && EXPLAINED.includes(response.status) && response.data && response.data.message) {
    return response.data.message;
  }

  return fallback;
}

// A node that is behind the others knows that Nzyme Connect provides the monitor but not what it provides.
export const connectDefaults = (monitor) => {
  const connect = monitor.connect;
  const known = (value) => value !== null && value !== undefined;

  return connect && connect.available && known(connect.default_trigger_condition)
    && known(connect.default_interval) && known(connect.default_lookback) ? connect : null;
}

export const notFound = (error) => !!error && !!error.response && error.response.status === 404;
