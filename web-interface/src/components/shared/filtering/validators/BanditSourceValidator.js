import {BANDIT_SOURCES} from "../../../dot11/bandits/BanditSources";

export const ALLOWED_BANDIT_SOURCE_VALUES = Object.keys(BANDIT_SOURCES);

export const BANDIT_SOURCE_SELECT_OPTIONS = ALLOWED_BANDIT_SOURCE_VALUES.map((source) => {
  return {name: BANDIT_SOURCES[source], value: source};
});
