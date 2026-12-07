import {operatorByName} from "./FilterDefinitions";
import {filtersApplied} from "../../../util/Tools";
import {
  conditionsOf,
  fromTree,
  mappedConditions,
  sameCondition,
  strippedFilters,
  withCondition
} from "./FilterTree";

// A link can carry anything. What is no condition with a text or a number as value is left out.
const isCondition = (condition) => !!condition && typeof condition === "object"
    && typeof condition.field === "string" && typeof condition.operator === "string"
    && ["string", "number", "boolean"].includes(typeof condition.value);

// Null if the parameter holds no filter on a known field.
export const queryParametersToFilters = (queryParam, fields) => {
  let parsed;
  try {
    if (queryParam) {
      parsed = JSON.parse(queryParam);
    } else {
      return null;
    }
  } catch (error) {
    console.error("Failed to parse filter URL parameter JSON.");
    console.error(error);
    return null;
  }

  if (!parsed || typeof parsed !== "object") {
    return null;
  }

  try {
    const filters = mappedConditions(parsed, (condition) => {
      if (!isCondition(condition) || !Object.hasOwn(fields, condition.field)) {
        return null;
      }

      const definition = fields[condition.field];
      const operator = operatorByName(condition.operator);
      const value = typeof condition.value === "boolean" ? String(condition.value) : condition.value;

      return {
        name: definition.title,
        field: condition.field,
        operator: condition.operator,
        sign: operator ? operator.sign : "",
        value: value,
        transformed_value: definition.value_transform ? definition.value_transform(value) : null
      };
    });

    return filtersApplied(filters) ? filters : null;
  } catch (error) {
    // A link can carry anything, also groups nested deeper than the browser can walk.
    console.error(error);
    return null;
  }
}

export const filtersToQueryParameters = (f) => {
  if (!f) {
    return null;
  }

  return strippedFilters(f);
}

export const sameFilter = sameCondition;

// Null if there is no filter to add or it is already where it would be added.
export const withFilter = (filters, filter, fields) => {
  if (!filter) return null;

  const added = queryParametersToFilters(JSON.stringify({[filter.field]: [filter]}), fields);
  if (!added) return null;

  const next = withCondition(filters, conditionsOf(added)[0]);
  const unchanged = JSON.stringify(strippedFilters(next)) === JSON.stringify(strippedFilters(filters));

  return unchanged ? null : fromTree(next);
}
