import {
  conditionOf,
  FIELD_TYPE,
  isValidFilterValue,
  operatorByName,
  operatorsOfType,
  OPERATORS,
  optionsOf
} from "./FilterDefinitions";
import {isGroup, MAX_DEPTH, structureProblem, toTree} from "./FilterTree";

/*
 * Filters written as text: conditions of the form "field operator value", joined with AND and OR, negated with NOT
 * and grouped with parentheses. NOT binds tightest, then AND, then OR. An operator is written the way the filter form
 * shows it, in any case. A value with spaces, quotes or parentheses is put into double quotes. A line break reads
 * like a space.
 *
 * The text is another way to edit the tree of FilterTree.js. It is never stored or sent to the node.
 */

const KEYWORD = /^(and|or|not)$/i;
const CONNECTOR = /^(and|or)$/i;
const BREAK = /[\s()]/;
const FIELD_NAME = /^[A-Za-z_][A-Za-z0-9_]*/;

export const spellingOf = (operator) => operator.sign.toLowerCase();

const matcherOf = (spelling) => {
  let source = spelling.split(" ").map((word) => word.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join("\\s+");
  if (/[a-z0-9]$/.test(spelling)) {
    source += "(?![A-Za-z0-9_-])";
  }

  return new RegExp(source, "iy");
}

const MATCHERS = {};
const matches = (operator, text, position) => {
  const spelling = spellingOf(operator);
  if (!MATCHERS[spelling]) {
    MATCHERS[spelling] = matcherOf(spelling);
  }

  MATCHERS[spelling].lastIndex = position;
  const match = MATCHERS[spelling].exec(text);

  return match ? match[0].length : 0;
}

const quoted = (value) => {
  const text = String(value);
  if (/^[^\s()"]+$/.test(text) && !KEYWORD.test(text)) {
    return text;
  }

  return "\"" + text.replace(/\\/g, "\\\\").replace(/"/g, "\\\"")
      .replace(/\n/g, "\\n").replace(/\r/g, "\\r").replace(/\t/g, "\\t") + "\"";
}

const ESCAPED = {n: "\n", r: "\r", t: "\t"};

// A quoted value ends with its line, so a value that has a line break is written with an escape.
const unescaped = (character) => (Object.hasOwn(ESCAPED, character) ? ESCAPED[character] : character);

// Far more than groups can be nested, and few enough to be read without running out of stack.
const MAX_PARENTHESES = MAX_DEPTH * 5;

const LINE_WIDTH = 80;
const INDENT = "  ";
const LINE_END = /[\r\n]/;

export default function filterExpressions(fields, dynamicOptions) {

  const allOperators = Object.values(OPERATORS);

  const isField = (name) => Object.hasOwn(fields, name);

  const operatorsOf = (field) => (field ? operatorsOfType(fields[field].type) : allOperators);

  // The one place that decides what a written value means. Options are written by name or by value.
  const checkedValue = (field, operator, written) => {
    const title = fields[field].title;
    const options = optionsOf(operator, dynamicOptions);

    if (written === "") {
      return {problem: "A value is expected after " + title + " " + spellingOf(operator) + "."};
    }

    if (operator.field_type === FIELD_TYPE.SELECT && options !== null) {
      const lower = written.toLowerCase();
      const option = options.find((o) => String(o.value).toLowerCase() === lower)
          || options.find((o) => String(o.name).toLowerCase() === lower);

      return option ? {value: String(option.value)} : {problem: "\"" + written + "\" is not a known value of " + title + "."};
    }

    if (!isValidFilterValue(fields[field].type, operator, written)) {
      return {problem: operator.dynamic_options && options === null
            ? "The values of " + title + " are still loading."
            : "\"" + written + "\" is not a valid value for " + title + " " + spellingOf(operator) + "."};
    }

    return {value: written};
  }

  /*
   * Reads from left to right and never gives up: every problem becomes an error with a range, and the state at the
   * end says what the text is waiting for. Suggestions come from scanning the text in front of the caret.
   */
  const scan = (text) => {
    const length = text.length;
    const tokens = [];
    const errors = [];
    const items = [];
    const open = [];

    let position = 0;
    let state = "term";
    let field = null;
    let fieldToken = null;
    let operator = null;
    let operatorToken = null;
    let operatorFits = false;
    let operatorFrom = 0;
    let unreadOperator = null;
    let bareValueEnd = -1;

    const token = (from, to, kind) => {
      const t = {from: from, to: to, kind: kind};
      tokens.push(t);
      return t;
    }
    const error = (from, to, message, tail) => {
      const e = {from: from, to: to, message: message, tail: !!tail};
      errors.push(e);
      return e;
    }
    const runEnd = (from) => {
      let end = from;
      while (end < length && !BREAK.test(text[end])) {
        end++;
      }
      return end;
    }
    const title = () => (field ? fields[field].title : "the field");
    const longestMatch = (operators) => {
      let best = null;
      operators.forEach((candidate) => {
        const matched = matches(candidate, text, position);
        if (matched > 0 && (!best || matched > best.length)) {
          best = {operator: candidate, length: matched};
        }
      });
      return best;
    }
    const noCondition = () => {
      items.push({kind: "condition", condition: null});
      state = "connector";
    }
    const valueExpected = () => {
      error(operatorToken.from, operatorToken.to, "A value is expected after " + title() + " " + spellingOf(operator) + ".");
      noCondition();
    }
    const fieldAt = (word, from, to) => {
      field = isField(word.toLowerCase()) ? word.toLowerCase() : null;
      fieldToken = token(from, to, "field");
      state = "operator";
      operatorFrom = to;
      unreadOperator = null;
    }

    while (true) {
      while (position < length && /\s/.test(text[position])) {
        position++;
      }
      if (position >= length) {
        break;
      }

      const character = text[position];

      if (state === "term") {
        if (character === "(") {
          open.push(token(position, position + 1, "parenthesis"));
          if (open.length > MAX_PARENTHESES) {
            error(position, position + 1, "Groups cannot be nested deeper than " + MAX_DEPTH + " levels.");
          }
          items.push({kind: "("});
          position++;
          continue;
        }

        if (character === ")") {
          token(position, position + 1, "parenthesis");
          error(position, position + 1, "A filter is expected before the closing parenthesis.");
          open.pop();
          state = "connector";
          position++;
          continue;
        }

        const name = FIELD_NAME.exec(text.slice(position));
        if (!name) {
          const end = runEnd(position);
          token(position, end, "text");
          error(position, end, "A field name is expected here.");
          position = end;
          continue;
        }

        const word = name[0];
        const end = position + word.length;
        if (/^not$/i.test(word)) {
          token(position, end, "not");
          items.push({kind: "not"});
        } else if (CONNECTOR.test(word)) {
          token(position, end, word.toLowerCase());
          error(position, end, "A filter is expected before " + word.toUpperCase() + ".");
        } else {
          fieldAt(word, position, end);
          if (!field) {
            error(position, end, "\"" + word + "\" is not a field of this list.");
          }
        }
        position = end;
        continue;
      }

      if (state === "operator") {
        const fitting = longestMatch(operatorsOf(field));
        const other = fitting ? null : longestMatch(allOperators);

        if (fitting || other) {
          const found = fitting || other;
          const end = position + found.length;
          operator = found.operator;
          operatorToken = token(position, end, "operator");
          operatorFits = !!fitting && !!field;
          if (other && field) {
            error(position, end, title() + " does not take \"" + spellingOf(operator) + "\".");
          }

          if (operator.no_value) {
            items.push({kind: "condition", condition: operatorFits ? conditionOf(fields, field, operator, "") : null});
            state = "connector";
          } else {
            state = "value";
          }
          position = end;
          continue;
        }

        const end = runEnd(position);
        if (end === position || CONNECTOR.test(text.slice(position, end))) {
          if (!unreadOperator && field) {
            error(fieldToken.from, fieldToken.to, "An operator is expected after " + title() + ".");
          }
          noCondition();
          continue;
        }

        if (unreadOperator) {
          unreadOperator.token.to = end;
          if (unreadOperator.error) {
            unreadOperator.error.to = end;
          }
        } else {
          unreadOperator = {
            token: token(position, end, "operator"),
            error: field ? error(position, end, "An operator is expected after " + title() + ".") : null
          };
        }
        position = end;
        continue;
      }

      if (state === "value") {
        if (character === "(" || character === ")") {
          valueExpected();
          continue;
        }

        let written;
        let end;
        let closed = true;
        if (character === "\"") {
          written = "";
          closed = false;
          end = position + 1;
          while (end < length && !LINE_END.test(text[end])) {
            if (text[end] === "\\" && end + 1 < length && !LINE_END.test(text[end + 1])) {
              written += unescaped(text[end + 1]);
              end += 2;
            } else if (text[end] === "\"") {
              closed = true;
              end++;
              break;
            } else {
              written += text[end++];
            }
          }
        } else {
          end = runEnd(position);
          written = text.slice(position, end);
          if (CONNECTOR.test(written)) {
            valueExpected();
            continue;
          }
          bareValueEnd = end;
        }

        token(position, end, "value");
        let condition = null;
        if (!closed) {
          error(position, end, "The closing quote is missing.");
        } else if (operatorFits) {
          const checked = checkedValue(field, operator, written);
          if (checked.problem) {
            error(position, end, checked.problem);
          } else {
            condition = conditionOf(fields, field, operator, checked.value);
          }
        }
        items.push({kind: "condition", condition: condition});
        state = "connector";
        position = end;
        continue;
      }

      if (character === ")") {
        token(position, position + 1, "parenthesis");
        if (open.length > 0) {
          open.pop();
          items.push({kind: ")"});
        } else {
          error(position, position + 1, "This parenthesis closes nothing.");
        }
        position++;
        continue;
      }

      if (character === "(") {
        open.push(token(position, position + 1, "parenthesis"));
        error(position, position + 1, position === bareValueEnd
            ? "A value with parentheses has to be in double quotes."
            : "AND or OR is expected before the parenthesis.");
        items.push({kind: "("});
        state = "term";
        position++;
        continue;
      }

      const end = runEnd(position);
      const word = text.slice(position, end);
      if (CONNECTOR.test(word)) {
        token(position, end, word.toLowerCase());
        items.push({kind: word.toLowerCase()});
        state = "term";
        position = end;
        continue;
      }

      const name = FIELD_NAME.exec(word);
      if (name && isField(name[0].toLowerCase())) {
        fieldAt(name[0], position, position + name[0].length);
        error(fieldToken.from, fieldToken.to, "AND or OR is expected before " + title() + ".");
        position = fieldToken.to;
        continue;
      }

      token(position, end, "text");
      error(position, end, "AND or OR is expected before \"" + word + "\".");
      position = end;
    }

    const last = tokens[tokens.length - 1];
    if (state === "term" && last && !errors.some((e) => e.from === last.from)) {
      error(last.from, last.to, "A filter is expected after " + text.slice(last.from, last.to).toUpperCase() + ".", true);
    }
    if (state === "operator" && field && !unreadOperator) {
      error(fieldToken.from, fieldToken.to, "An operator is expected after " + title() + ".", true);
    }
    if (state === "value") {
      error(operatorToken.from, operatorToken.to,
          "A value is expected after " + title() + " " + spellingOf(operator) + ".", true);
    }
    open.forEach((parenthesis) => error(parenthesis.from, parenthesis.to, "The closing parenthesis is missing."));
    errors.sort((a, b) => a.from - b.from);

    return {
      tokens: tokens, errors: errors, items: items, state: state, field: field, operator: operator,
      operatorFrom: operatorFrom
    };
  }

  // Only for a scan without errors.
  const build = (items) => {
    let position = 0;

    const sequence = (kind, next) => {
      const nodes = [next()];
      while (items[position] && items[position].kind === kind) {
        position++;
        nodes.push(next());
      }
      return nodes.length === 1 ? nodes[0] : {op: kind, items: nodes};
    }
    const unary = () => {
      const item = items[position++];
      if (item.kind === "not") {
        const negated = unary();
        return isGroup(negated)
            ? {op: negated.op, not: !negated.not, items: negated.items}
            : {op: "and", not: true, items: [negated]};
      }

      if (item.kind === "(") {
        const inner = alternatives();
        position++;
        return inner;
      }

      return item.condition;
    }
    const all = () => sequence("and", unary);
    const alternatives = () => sequence("or", all);

    return toTree(items.length === 0 ? null : {op: "and", items: [alternatives()]});
  }

  const read = (text) => {
    const scanned = scan(text);
    if (scanned.errors.length > 0) {
      return {tree: null, errors: scanned.errors, tokens: scanned.tokens};
    }

    const tree = build(scanned.items);
    const problem = structureProblem(tree, fields);
    if (problem) {
      return {tree: null, errors: [{from: 0, to: text.length, message: problem, tail: false}], tokens: scanned.tokens};
    }

    return {tree: tree, errors: [], tokens: scanned.tokens};
  }

  const writtenValue = (condition, operator) => {
    const options = operator.dynamic_options ? optionsOf(operator, dynamicOptions) : null;
    const option = options ? options.find((o) => String(o.value) === String(condition.value)) : null;

    return quoted(option ? option.name : condition.value);
  }

  const inLine = (node, top) => {
    if (!isGroup(node)) {
      const operator = operatorByName(node.operator);
      if (!operator) {
        return node.field + " " + node.operator + " " + quoted(node.value);
      }

      return node.field + " " + spellingOf(operator) + (operator.no_value ? "" : " " + writtenValue(node, operator));
    }

    const inner = node.items.map((item) => inLine(item, false)).join(" " + node.op.toUpperCase() + " ");
    if (node.not) {
      return node.items.length === 1 && !isGroup(node.items[0]) ? "NOT " + inner : "NOT (" + inner + ")";
    }

    return top ? inner : "(" + inner + ")";
  }

  const memberLines = (group, indent) => {
    return group.items
        .map((item, i) => written(item, indent, i === 0 ? "" : group.op.toUpperCase() + " "))
        .join("\n");
  }

  // A group that does not fit into the line is written with a line for each of its members.
  const written = (node, indent, lead) => {
    const line = indent + lead + inLine(node, false);
    const negatedCondition = isGroup(node) && node.not && node.items.length === 1 && !isGroup(node.items[0]);
    if (!isGroup(node) || negatedCondition || line.length <= LINE_WIDTH) {
      return line;
    }

    return indent + lead + (node.not ? "NOT (" : "(") + "\n" + memberLines(node, indent + INDENT) + "\n" + indent + ")";
  }

  // Every row of the filters is a line, like in the list of the active filters.
  const write = (filters) => {
    const root = toTree(filters);
    if (root.items.length === 1 && isGroup(root.items[0]) && !root.items[0].not) {
      const line = inLine(root.items[0], true);
      return line.length <= LINE_WIDTH ? line : memberLines(root.items[0], "");
    }

    return memberLines(root, "");
  }

  const suggestionsAt = (text, caret) => {
    let wordStart = caret;
    let wordEnd = caret;
    while (wordStart > 0 && !BREAK.test(text[wordStart - 1])) {
      wordStart--;
    }
    while (wordEnd < text.length && !BREAK.test(text[wordEnd])) {
      wordEnd++;
    }

    const before = scan(text.slice(0, wordStart));
    let from = wordStart;
    let to = wordEnd;
    let partial = text.slice(wordStart, caret).toLowerCase();
    let options = [];

    if (before.state === "operator") {
      from = before.operatorFrom;
      to = caret;
      while (from < caret && /\s/.test(text[from])) {
        from++;
      }
      partial = text.slice(from, caret).toLowerCase().replace(/\s+/g, " ");

      const seen = {};
      options = operatorsOf(before.field)
          .map(spellingOf)
          .filter((spelling) => {
            const fresh = !seen[spelling] && spelling.indexOf(partial) === 0;
            seen[spelling] = true;
            return fresh;
          })
          .map((spelling) => ({label: spelling, detail: null}));
    } else if (before.state === "term") {
      const names = Object.keys(fields).filter((name) => {
        return name.indexOf(partial) >= 0 || fields[name].title.toLowerCase().indexOf(partial) >= 0;
      });
      names.sort((a, b) => (a.indexOf(partial) === 0 ? 0 : 1) - (b.indexOf(partial) === 0 ? 0 : 1));
      options = names.map((name) => ({label: name, detail: fields[name].title}));
    } else if (before.state === "value") {
      const known = before.field && before.operator ? optionsOf(before.operator, dynamicOptions) : null;
      partial = partial.replace(/^"/, "");
      options = (known || [])
          .map((option) => (before.operator.dynamic_options ? String(option.name) : String(option.value)))
          .filter((value) => value.toLowerCase().indexOf(partial) === 0)
          .map((value) => ({label: quoted(value), detail: null}));
    } else {
      options = [{label: "AND", detail: "Both match"}, {label: "OR", detail: "One of them matches"}]
          .filter((option) => option.label.toLowerCase().indexOf(partial) === 0);
    }

    if (options.length === 1 && options[0].label.toLowerCase() === partial.trim()) {
      options = [];
    }

    return {from: from, to: to, partial: partial, options: options};
  }

  return {scan: scan, read: read, write: write, suggestionsAt: suggestionsAt};
}
