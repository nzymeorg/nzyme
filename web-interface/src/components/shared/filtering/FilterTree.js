/*
 * Filters are a tree. A group is {op: "and"|"or", not: true?, items: [...]} and holds conditions
 * ({field, operator, value, ...}) and further groups. The root is always a plain "and" group, and its items are the
 * rows of the filter list. No filters at all are an empty object, so that Object.keys() still tells if any are set.
 *
 * Before groups existed, filters were a map of field name to conditions: the conditions of a field were alternatives
 * and every field had to match. Links and stored filters still come in that shape, and toTree() reads both.
 */

const AND = "and";
const OR = "or";

// The node refuses more.
export const MAX_DEPTH = 10;
export const MAX_CONDITIONS = 500;
export const MAX_REGEX_CONDITIONS = 32;

// Lists get their filters in the address of a request, and web servers take about 8,000 characters of address.
export const MAX_REQUEST_LENGTH = 5000;

export const isGroup = (node) => !!node && Array.isArray(node.items);

const group = (op, items, not) => (not ? {op: op, not: true, items: items} : {op: op, items: items});

const flipped = (op) => (op === AND ? OR : AND);

const normalizedNode = (node) => {
  if (!isGroup(node)) {
    return node;
  }

  const op = String(node.op).toLowerCase() === OR ? OR : AND;
  const items = [];
  node.items.forEach((item) => {
    const normalized = normalizedNode(item);
    if (!normalized) {
      return;
    }

    if (isGroup(normalized) && !normalized.not && normalized.op === op) {
      items.push(...normalized.items);
    } else {
      items.push(normalized);
    }
  });

  if (items.length === 0) {
    return null;
  }

  if (items.length === 1 && !node.not) {
    return items[0];
  }

  if (items.length === 1 && isGroup(items[0])) {
    return normalizedNode(group(items[0].op, items[0].items, !items[0].not));
  }

  return group(op, items, !!node.not);
}

const normalized = (root) => {
  const node = normalizedNode(root);
  if (!node) {
    return group(AND, []);
  }

  return isGroup(node) && node.op === AND && !node.not ? node : group(AND, [node]);
}

export const toTree = (filters) => {
  if (!filters) {
    return group(AND, []);
  }

  if (isGroup(filters)) {
    return normalized(filters);
  }

  const rows = Object.keys(filters)
      .filter((field) => Array.isArray(filters[field]) && filters[field].length > 0)
      .map((field) => group(OR, filters[field]));

  return normalized(group(AND, rows));
}

export const fromTree = (root) => (root.items.length > 0 ? root : {});

const leavesOf = (node) => (isGroup(node) ? node.items.flatMap(leavesOf) : [node]);

export const conditionsOf = (filters) => leavesOf(toTree(filters));

export const sameCondition = (a, b) => a.field === b.field && a.operator === b.operator
    && String(a.value) === String(b.value);

// The operators with the sign "==", by their names: "not_equals" and "length_equals" end the same way and are none.
const isEquals = (operator) => typeof operator === "string" && (operator === "equals" || operator === "equals_numeric"
    || (operator.endsWith("_equals") && !operator.endsWith("not_equals") && operator !== "length_equals"));

const isAlternatives = (row) => isGroup(row) && row.op === OR && !row.not;

const membersOf = (row) => (isAlternatives(row) ? row.items : [row]);

// Null for a row that holds a group.
const plainMembersOf = (row) => {
  const members = membersOf(row);
  return members.some(isGroup) ? null : members;
}

export const rowConditions = (filters, field) => {
  return toTree(filters).items
      .flatMap((row) => plainMembersOf(row) || [])
      .filter((condition) => !field || condition.field === field);
}

// The conditions of the rows that filter nothing but the field.
export const rowConditionsOnlyOn = (filters, field) => {
  return toTree(filters).items
      .map((row) => plainMembersOf(row) || [])
      .filter((members) => members.length > 0 && members.every((condition) => condition.field === field))
      .flat();
}

export const hasRowCondition = (filters, wanted) => {
  return rowConditions(filters, wanted.field).some((condition) => sameCondition(condition, wanted));
}

const clone = (root) => JSON.parse(JSON.stringify(root));

export const nodeAt = (root, path) => path.reduce((node, index) => (node ? node.items[index] : undefined), root);

const parentAt = (root, path) => nodeAt(root, path.slice(0, -1));

export const TARGET = {
  NEW_ROW: "new",
  ROW: "row",
  GROUP: "group"
};

export const sameTarget = (a, b) => !!a && !!b && a.kind === b.kind && a.index === b.index
    && JSON.stringify(a.path) === JSON.stringify(b.path);

/*
 * Where a condition goes when no place is named: into a row of its own, unless it says what a field equals and a row
 * already lists what that field may equal. Then it becomes one more alternative of that row.
 */
export const defaultTarget = (filters, condition) => {
  const index = !isEquals(condition.operator) ? -1 : toTree(filters).items.findIndex((row) => {
    const members = plainMembersOf(row);
    return !!members && members.every((m) => m.field === condition.field && isEquals(m.operator));
  });

  return index < 0 ? {kind: TARGET.NEW_ROW} : {kind: TARGET.ROW, index: index};
}

const holds = (items, condition) => items.some((item) => !isGroup(item) && sameCondition(item, condition));

export const withCondition = (filters, condition, target = null) => {
  const root = clone(toTree(filters));
  const place = target || defaultTarget(root, condition);

  if (place.kind === TARGET.GROUP && isGroup(nodeAt(root, place.path))) {
    const members = nodeAt(root, place.path).items;
    if (!holds(members, condition)) {
      members.push(condition);
    }
  } else if (place.kind === TARGET.ROW && root.items[place.index]) {
    const members = membersOf(root.items[place.index]);
    if (!holds(members, condition)) {
      root.items[place.index] = group(OR, members.concat([condition]));
    }
  } else if (!holds(root.items, condition)) {
    root.items.push(condition);
  }

  return normalized(root);
}

export const withoutNode = (filters, path) => {
  const root = clone(toTree(filters));
  parentAt(root, path).items.splice(path[path.length - 1], 1);

  return normalized(root);
}

/*
 * Rows are joined with AND and the alternatives of a row with OR. An OR between two rows makes them one row, and an
 * AND between two alternatives makes two rows of their row, so that each undoes the other. Inside a group that has
 * a frame, the connector is the one of the whole group.
 */
export const withConnector = (filters, groupPath, index, op) => {
  const root = clone(toTree(filters));
  const target = nodeAt(root, groupPath);

  if (target.op === op) {
    return root;
  }

  if (groupPath.length === 0) {
    root.items.splice(index, 2, group(OR, [root.items[index], root.items[index + 1]]));
  } else if (groupPath.length === 1 && isAlternatives(target)) {
    root.items.splice(groupPath[0], 1,
        group(OR, target.items.slice(0, index + 1)), group(OR, target.items.slice(index + 1)));
  } else {
    target.op = op;
  }

  return normalized(root);
}

export const withGroupNegated = (filters, path) => {
  const root = clone(toTree(filters));
  const target = nodeAt(root, path);
  parentAt(root, path).items[path[path.length - 1]] = group(target.op, target.items, !target.not);

  return normalized(root);
}

export const withGroupDissolved = (filters, path) => {
  const root = clone(toTree(filters));
  const target = nodeAt(root, path);
  parentAt(root, path).items.splice(path[path.length - 1], 1, ...target.items);

  return normalized(root);
}

const sameParent = (paths) => {
  if (paths.length === 0) {
    return null;
  }

  const parent = paths[0].slice(0, -1);
  const shared = paths.every((path) => path.length === parent.length + 1
      && parent.every((index, i) => path[i] === index));

  return shared ? parent : null;
}

// Null, or the connector the selected nodes would be joined with: the other one than that of where they are now.
export const groupingOf = (filters, paths) => {
  const root = toTree(filters);
  const parentPath = sameParent(paths);
  if (parentPath === null || paths.length < 2) {
    return null;
  }

  const parent = nodeAt(root, parentPath);
  if (parentPath.length > 0 && paths.length === parent.items.length) {
    return null;
  }

  return flipped(parent.op);
}

const wrapped = (filters, paths, make) => {
  const root = clone(toTree(filters));
  const parent = nodeAt(root, sameParent(paths));
  const indexes = paths.map((path) => path[path.length - 1]).sort((a, b) => a - b);
  const picked = indexes.map((index) => parent.items[index]);

  parent.items = parent.items.filter((item, index) => !indexes.includes(index));
  parent.items.splice(indexes[0], 0, make(parent, picked));

  return normalized(root);
}

export const withGrouped = (filters, paths) => {
  return wrapped(filters, paths, (parent, picked) => group(flipped(parent.op), picked));
}

export const canNegate = (filters, paths) => paths.length > 0 && sameParent(paths) !== null;

// What is selected stays joined the way it is and is negated as a whole.
export const withNegated = (filters, paths) => {
  const root = toTree(filters);
  const parentPath = sameParent(paths);
  const parent = nodeAt(root, parentPath);

  if (parentPath.length > 0 && paths.length === parent.items.length) {
    return withGroupNegated(root, parentPath);
  }

  return wrapped(root, paths, (p, picked) => group(p.op, picked, true));
}

export const withoutRowConditions = (filters, conditions) => {
  const root = clone(toTree(filters));
  const unwanted = (item) => !isGroup(item) && conditions.some((c) => sameCondition(item, c));

  root.items = root.items
      .map((row) => (isAlternatives(row) ? group(OR, row.items.filter((item) => !unwanted(item))) : row))
      .filter((row) => !unwanted(row));

  return normalized(root);
}

// Conditions of one field become alternatives in one row, the way a map of fields is read.
export const withRows = (filters, conditions) => {
  const root = clone(toTree(filters));
  const byField = {};
  conditions.filter((c) => !hasRowCondition(root, c)).forEach((c) => {
    byField[c.field] = (byField[c.field] || []).concat([c]);
  });
  Object.keys(byField).forEach((field) => root.items.push(group(OR, byField[field])));

  return normalized(root);
}

// The rows that only filter fields of the map give way to the map, which is read as a map of fields.
export const withFieldsReplaced = (filters, byField) => {
  const replaced = Object.keys(byField || {});
  const root = clone(toTree(filters));
  root.items = root.items
      .filter((row) => !leavesOf(row).every((condition) => replaced.includes(condition.field)))
      .concat(toTree(byField).items);

  return normalized(root);
}

const depthOf = (node) => (isGroup(node) ? 1 + Math.max(0, ...node.items.map(depthOf)) : 0);

const titleOf = (fields, condition) => {
  return fields && fields[condition.field] ? fields[condition.field].title : condition.field;
}

/*
 * Null, or why the node would refuse the filters. Some fields are computed over all records of a row, like a
 * duration, and are filtered after grouping. Such a field cannot share a group with a field that is filtered before
 * grouping, except where both only have to match together.
 */
export const structureProblem = (filters, fields) => {
  const root = toTree(filters);

  if (conditionsOf(root).length > MAX_CONDITIONS) {
    return "No more than " + MAX_CONDITIONS + " filters can be combined.";
  }

  if (depthOf(root) > MAX_DEPTH) {
    return "Groups cannot be nested deeper than " + MAX_DEPTH + " levels.";
  }

  const regexConditions = conditionsOf(root).filter((c) => c.operator === "regex_match" || c.operator === "not_regex_match");
  if (regexConditions.length > MAX_REGEX_CONDITIONS) {
    return "No more than " + MAX_REGEX_CONDITIONS + " regular expressions can be combined.";
  }

  if (encodeURIComponent(JSON.stringify(requestFilters(root))).length > MAX_REQUEST_LENGTH) {
    return "The filters are too long for a request.";
  }

  const isAggregated = (condition) => !!fields && Object.hasOwn(fields, condition.field)
      && !!fields[condition.field].aggregated;

  const mixed = (node) => {
    if (!isGroup(node)) {
      return null;
    }

    if (node.op === AND && !node.not) {
      return node.items.map(mixed).find((problem) => !!problem) || null;
    }

    const conditions = leavesOf(node);
    const aggregated = conditions.find(isAggregated);
    const plain = conditions.find((condition) => !isAggregated(condition));

    return aggregated && plain
        ? titleOf(fields, aggregated) + " cannot share a group with " + titleOf(fields, plain) + "."
        : null;
  }

  return mixed(root);
}

const stripped = (node) => {
  if (isGroup(node)) {
    return group(node.op, node.items.map(stripped), !!node.not);
  }

  return {field: node.field, operator: node.operator, value: node.value};
}

export const strippedFilters = (filters) => fromTree(stripped(toTree(filters)));

// What the node reads of filters. Names and signs are only for showing them.
const sentFilters = (filters) => {
  const sent = (node) => {
    if (isGroup(node)) {
      return group(node.op, node.items.map(sent), !!node.not);
    }

    const condition = {field: node.field, operator: node.operator, value: node.value};
    if (node.transformed_value !== null && node.transformed_value !== undefined) {
      condition.transformed_value = node.transformed_value;
    }
    return condition;
  }

  return fromTree(sent(toTree(filters)));
}

const fitsRequest = (text) => encodeURIComponent(text).length <= MAX_REQUEST_LENGTH;

/*
 * The filters of a monitor with many exclusions, or of a long monitor definition, do not fit into a request. The
 * node reads such filters itself when a request names the monitor or the definition they were loaded from. They are
 * kept for the browser session, so that a page that is loaded again still knows where its filters are from.
 */
const REFERENCES_KEY = "filter_references";
const MAX_REFERENCES = 20;
let references = null;

const isReference = (entry) => !!entry && typeof entry.filters === "string"
    && !!entry.reference && typeof entry.reference === "object";

const knownReferences = () => {
  if (references === null) {
    try {
      const stored = JSON.parse(window.sessionStorage.getItem(REFERENCES_KEY));
      references = Array.isArray(stored) ? stored.filter(isReference) : [];
    } catch (e) {
      references = [];
    }
  }

  return references;
}

// A link carries the filters without the values the node works with. They are the same filters.
const identityOf = (filters) => JSON.stringify(strippedFilters(filters));

const registerReference = (filters, reference) => {
  const text = identityOf(filters);
  const key = Object.keys(reference)[0];
  if (fitsRequest(JSON.stringify(sentFilters(filters))) || knownReferences().some((known) => known.filters === text
      && known.reference[key] === reference[key])) {
    return;
  }

  references = knownReferences().filter((known) => known.filters !== text)
      .concat([{filters: text, reference: reference}])
      .slice(-MAX_REFERENCES);

  try {
    window.sessionStorage.setItem(REFERENCES_KEY, JSON.stringify(references));
  } catch (e) {
    // Without the storage, the filters are known until the page is loaded again.
  }
}

export const registerMonitorFilters = (filters, monitorUuid) => registerReference(filters, {monitor: monitorUuid});

export const registerMonitorDefinitionFilters = (filters, definitionId) =>
    registerReference(filters, {monitor_definition: definitionId});

export const requestFilters = (filters) => {
  const sent = sentFilters(filters);
  const text = JSON.stringify(sent);
  if (fitsRequest(text)) {
    return sent;
  }

  const identity = identityOf(filters);
  const known = knownReferences().find((reference) => reference.filters === identity);

  return known ? known.reference : sent;
}

export const mappedConditions = (filters, map) => {
  const mapNode = (node) => {
    if (isGroup(node)) {
      return group(node.op, node.items.map(mapNode).filter((item) => item !== null), !!node.not);
    }

    return map(node);
  }

  return fromTree(normalized(mapNode(toTree(filters))));
}
