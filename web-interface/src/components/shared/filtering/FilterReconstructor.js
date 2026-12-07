import {OPERATORS, operatorsOfType} from "./FilterDefinitions";
import {mappedConditions} from "./FilterTree";

/*
 * The node writes conditions down with the general operator it evaluates, like EQUALS for a pick from a list. The
 * operator the field offers for the same sign is what the filter form works with.
 */
const operatorOf = (stored, definition) => {
  const operator = OPERATORS[String(stored.operator).toUpperCase()];
  const offered = definition ? operatorsOfType(definition.type) : [];
  if (!operator || offered.length === 0 || offered.includes(operator)) {
    return operator;
  }

  return offered.find((o) => o.sign === operator.sign) || operator;
}

export default function reconstructFromNodeData(data, filterFields) {
  return mappedConditions(data, (stored) => {
    const definition = Object.hasOwn(filterFields, stored.field) ? filterFields[stored.field] : null;
    const operator = operatorOf(stored, definition);

    return {
      name: definition ? definition.title : stored.field,
      field: stored.field,
      operator: operator ? operator.name : String(stored.operator).toLowerCase(),
      sign: operator ? operator.sign : String(stored.operator),
      // Boolean filters are stored as booleans and are strings everywhere else.
      value: typeof stored.untransformed_value === "boolean"
          ? String(stored.untransformed_value) : stored.untransformed_value,
      transformed_value: stored.value
    };
  });
}
