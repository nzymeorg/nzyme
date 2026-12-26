export const CONNECT_LEVELS = {free: "Free", defend: "Defend", mission: "Mission"};

export const connectLevelToName = (level) => {
  return CONNECT_LEVELS[level] || level;
}
