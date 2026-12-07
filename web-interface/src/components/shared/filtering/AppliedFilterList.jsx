import React from "react";
import useAssetTagOptions, {isAssetTagOperator} from "./useAssetTagOptions";
import {conditionsOf, isGroup, sameTarget, TARGET, toTree} from "./FilterTree";

export const pathKey = (path) => path.join(".");

// Without an editor, the list only shows the filters. Each control only shows up with its callback in the editor.
export default function AppliedFilterList(props) {

  const root = toTree(props.filters);
  const hideHeadline = props.hideHeadline;
  const appliedMonitor = props.appliedMonitor;
  const editor = props.editor || {};

  const hasTagFilter = conditionsOf(root).some((filter) => isAssetTagOperator(filter.operator));
  const tagOptions = useAssetTagOptions(hasTagFilter);

  const valueOf = (filter) => {
    if (!isAssetTagOperator(filter.operator)) {
      return filter.value;
    }

    if (!tagOptions) {
      return "...";
    }

    const tag = tagOptions.find((option) => option.value === filter.value);
    return tag ? tag.name : "Deleted tag";
  }

  if (root.items.length === 0) {
    return (
      <div className="applied-filters-empty mt-3">
        <span className="applied-filters-empty-text">No filters defined.</span>
      </div>
    );
  }

  const connectorClass = (op, betweenRows) => {
    return "applied-filter-connector applied-filter-connector--" + op
        + (betweenRows ? "" : " applied-filter-connector--inline");
  }

  const connector = (op, groupPath, index, betweenRows) => {
    if (!editor.onConnector) {
      return betweenRows
          ? <div className={connectorClass(op, true)}>{op.toUpperCase()}</div>
          : <span className={connectorClass(op, false)}>{op.toUpperCase()}</span>;
    }

    return (
      <select className={connectorClass(op, betweenRows) + " applied-filter-connector--select"}
              value={op}
              title="Change connector"
              onChange={(e) => editor.onConnector(groupPath, index, e.target.value)}>
        <option value="and">AND</option>
        <option value="or">OR</option>
      </select>
    );
  }

  const place = (target, op) => {
    if (!editor.onTarget) {
      return null;
    }

    if (!sameTarget(editor.target, target)) {
      return (
        <button type="button" className="applied-filter-add"
                title={"Add the next filter here, joined with " + op.toUpperCase()}
                onClick={() => editor.onTarget(target)}>
          + {op.toUpperCase()}
        </button>
      );
    }

    return (
      <>
        {target.kind === TARGET.NEW_ROW ? null : <span className={connectorClass(op, false)}>{op.toUpperCase()}</span>}
        <span className="applied-filter-next" title="The filter that is being added">
          {editor.draft ? (
            <>
              <span className="applied-filter-name">{editor.draft.name}</span>
              <span className="applied-filter-operator">{editor.draft.sign}</span>
              <span className="applied-filter-value">{editor.draft.value}</span>
            </>
          ) : "Next filter"}
          {editor.fixedTarget ? null : (
            <a className="applied-filter-remove" title="Add the next filter where it goes by default"
               onClick={(e) => { e.preventDefault(); editor.onTarget(null); }}>
              <i className="fa-solid fa-xmark" />
            </a>
          )}
        </span>
      </>
    );
  }

  const chip = (filter, path) => {
    const selected = !!editor.onSelect && editor.selected.includes(pathKey(path));

    return (
      <span className={"applied-filter-chip" + (editor.onSelect ? " applied-filter-chip--selectable" : "")
                + (selected ? " applied-filter-chip--selected" : "")}
            title={editor.onSelect ? "Select to group or negate" : undefined}
            onClick={editor.onSelect ? () => editor.onSelect(path) : undefined}>
        <span className="applied-filter-name">{filter.name}</span>
        <span title={filter.operator} className="applied-filter-operator">{filter.sign}</span>
        <span className="applied-filter-value">{valueOf(filter)}</span>
        {editor.onRemove ? (
          <a className="applied-filter-remove" title="Remove filter"
             onClick={(e) => { e.preventDefault(); e.stopPropagation(); editor.onRemove(path); }}>
            <i className="fa-solid fa-xmark" />
          </a>
        ) : null}
      </span>
    );
  }

  const members = (group, path) => {
    return group.items.map((item, i) => (
      <React.Fragment key={i}>
        {i > 0 ? connector(group.op, path, i - 1, false) : null}
        {node(item, path.concat([i]))}
      </React.Fragment>
    ));
  }

  const node = (item, path) => {
    if (!isGroup(item)) {
      return chip(item, path);
    }

    return (
      <span className="applied-filter-group">
        {editor.onNegate ? (
          <button type="button"
                  className={"applied-filter-not" + (item.not ? " applied-filter-not--active" : "")}
                  title={item.not ? "Remove negation" : "Negate group"}
                  onClick={() => editor.onNegate(path)}>
            NOT
          </button>
        ) : (item.not ? <span className="applied-filter-not applied-filter-not--active">NOT</span> : null)}

        {members(item, path)}
        {place({kind: TARGET.GROUP, path: path}, item.op)}

        {editor.onDissolve ? (
          <a className="applied-filter-remove" title="Dissolve group"
             onClick={(e) => { e.preventDefault(); editor.onDissolve(path); }}>
            <i className="fa-solid fa-xmark" />
          </a>
        ) : null}
      </span>
    );
  }

  // A row of plain alternatives has no frame.
  const row = (item, index) => {
    return (
      <div className="applied-filters-filtergroup">
        {isGroup(item) && item.op === "or" && !item.not ? members(item, [index]) : node(item, [index])}
        {place({kind: TARGET.ROW, index: index}, "or")}
      </div>
    );
  }

  const newRow = () => {
    if (!editor.onTarget) {
      return null;
    }

    const picked = sameTarget(editor.target, {kind: TARGET.NEW_ROW});

    return (
      <>
        {picked ? <div className={connectorClass("and", true)}>AND</div> : null}
        <div className={"applied-filters-filtergroup" + (picked ? "" : " applied-filters-filtergroup--new")}>
          {place({kind: TARGET.NEW_ROW}, "and")}
        </div>
      </>
    );
  }

  return (
    <>
      {hideHeadline ? null : <h5 className="applied-filters-headline mt-3">Active Filters
        { appliedMonitor ? <small> &#40;Monitor: {appliedMonitor.name}	&#41;</small> : null}</h5> }

      <div className="applied-filters mt-1">
        {root.items.map((item, i) => (
          <React.Fragment key={i}>
            {row(item, i)}
            {i < root.items.length - 1 ? connector("and", [], i, true) : null}
          </React.Fragment>
        ))}

        {newRow()}
      </div>
    </>
  );
}
