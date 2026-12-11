export const loadFailure = error => error && error.response && error.response.status === 404
  ? "Location not found." : "The location could not be loaded.";
