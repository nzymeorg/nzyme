export const BANDIT_SOURCES = {
  CONNECT: "Nzyme Connect",
  CUSTOM: "Custom"
}

export const banditSourceToName = (source, title = undefined) => {
  return BANDIT_SOURCES[source] || title || source;
}
