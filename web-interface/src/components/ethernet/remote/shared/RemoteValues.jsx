import React from "react";

export const NOT_AVAILABLE = <span className="text-muted">n/a</span>;

export const textOrNotAvailable = (value) => value !== null && value !== undefined && value !== "" ? value : NOT_AVAILABLE;
