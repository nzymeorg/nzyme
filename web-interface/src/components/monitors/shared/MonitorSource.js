export const MONITOR_SOURCES = {
  CUSTOM: "Custom",
  CONNECT: "Nzyme Connect"
}

export const monitorSourceToName = (source) => {
  return MONITOR_SOURCES[source] || source;
}
