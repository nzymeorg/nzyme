import React, {useContext, useEffect, useMemo, useRef, useState} from 'react';
import AppliedFilterList, {pathKey} from "./AppliedFilterList";
import FilterValueInput from "./FilterValueInput";
import FilterExpressionInput from "./FilterExpressionInput";
import {useNavigate} from "react-router-dom";
import {filtersToQueryParameters, queryParametersToFilters} from "./FilterQueryParameters";
import SaveFilterAsMonitorDialog from "./monitors/SaveFilterAsMonitorDialog";
import ApplyExistingMonitorDialog from "./monitors/ApplyExistingMonitorDialog";
import reconstructFromNodeData from "./FilterReconstructor";
import {TapContext} from "../../../App";
import Store from "../../../util/Store";
import {filtersApplied} from "../../../util/Tools";
import useQuery from "../../../util/UseQuery";
import LoadingSpinner from "../../misc/LoadingSpinner";
import MonitorsService from "../../../services/MonitorsService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import WithPermission from "../../misc/WithPermission";
import requiredUserPermissionForMonitorWriteAccess from "../../monitors/shared/MonitorUserPermission";
import {notFound} from "../../monitors/shared/MonitorFormat";
import useAssetTagOptions from "./useAssetTagOptions";
import {
  conditionOf,
  FIELD_TYPE,
  FILTER_TYPE,
  isValidFilterValue,
  OPERATORS,
  operatorsOfType
} from "./FilterDefinitions";
import {
  canNegate,
  conditionsOf,
  fromTree,
  groupingOf,
  hasRowCondition,
  registerMonitorDefinitionFilters,
  registerMonitorFilters,
  structureProblem,
  toTree,
  withCondition,
  withConnector,
  withGroupDissolved,
  withGrouped,
  withGroupNegated,
  withNegated,
  withoutNode,
  withoutRowConditions,
  withRows
} from "./FilterTree";

export {FIELD_TYPE, FILTER_TYPE, OPERATORS};

const monitorsService = new MonitorsService();

const MODE = {
  FORM: "form",
  EXPRESSION: "expression"
};

const NO_FIELD = "0";

export default function Filters(props) {

  const [organizationId, tenantId] = useSelectedTenant();
  const navigate = useNavigate();
  const tapContext = useContext(TapContext);
  const urlQuery = useQuery();

  const fields = props.fields;
  const filters = props.filters ? props.filters : {};
  const setFilters = props.setFilters;
  const root = toTree(filters);

  const previousFiltersRef = useRef(null);

  const assetTagOptions = useAssetTagOptions(
    !!fields && Object.keys(fields).some((field) => fields[field].type === FILTER_TYPE.ASSET_TAG)
  );
  const dynamicOptions = useMemo(() => ({asset_tags: assetTagOptions}), [assetTagOptions]);

  const hideAppliedFilters = props.hideAppliedFilters === undefined || props.hideAppliedFilters === null ? false : props.hideAppliedFilters;
  const preSelectedField = props.preSelectedField;
  const preSelectedValue = props.preSelectedValue;
  const preSelectedOperator = props.preSelectedOperator;
  const quickFilters = props.quickFilters;
  // An embedded instance, like one inside a form, keeps the page URL as it is.
  const embedded = Boolean(props.embedded);
  const urlParameter = props.urlParameter ? props.urlParameter : "filters";

  const onSaveAsMonitor = props.onSaveAsMonitor;
  const monitorType = props.monitorType;
  const onMonitorsReady = props.onMonitorsReady;
  const [showSaveAsMonitorDialog, setShowSaveAsMonitorDialog] = useState(false);
  const [showApplyExistingMonitorDialog, setShowApplyExistingMonitorDialog] = useState(false);
  const [showUrlAppliedFilterHint, setShowUrlAppliedFilterHint] = useState(false);

  const urlMonitor = urlQuery.get("monitor");
  const [urlRequestedMonitor, setUrlRequestedMonitor] = useState(urlMonitor);

  // Follow the URL parameter when navigation changes it while the page stays mounted.
  useEffect(() => {
    setUrlRequestedMonitor(urlMonitor);
  }, [urlMonitor]);
  const [appliedMonitor, setAppliedMonitor] = useState(null);
  const [showMonitorClearedHint, setShowMonitorClearedHint] = useState(false);

  const urlDefinition = preSelectedField || embedded || props.urlParameter || urlMonitor || !monitorType
      ? null : urlQuery.get("monitor_definition");
  const [appliedDefinition, setAppliedDefinition] = useState(null);
  const [definitionPending, setDefinitionPending] = useState(!!urlDefinition);
  const [definitionError, setDefinitionError] = useState(null);

  /*
   * Back and forward can take the monitor out of the address while this bar stays mounted. The monitor then no
   * longer belongs to the filters that are shown. A monitor that was just loaded is not in the address yet, so only
   * one that has been there is let go.
   */
  const monitorInAddress = useRef(false);
  useEffect(() => {
    if (preSelectedField || embedded) {
      return;
    }

    if (!appliedMonitor) {
      monitorInAddress.current = false;
    } else if (urlMonitor === appliedMonitor.uuid) {
      monitorInAddress.current = true;
    } else if (!urlMonitor && monitorInAddress.current) {
      monitorInAddress.current = false;
      setAppliedMonitor(null);
    }
  }, [urlMonitor, appliedMonitor]);

  const [mode, setMode] = useState(() => {
    return !preSelectedField && Store.get("filter_input_mode") === MODE.EXPRESSION ? MODE.EXPRESSION : MODE.FORM;
  });
  const [expressionStatus, setExpressionStatus] = useState(null);

  const [selectedField, setSelectedField] = useState(NO_FIELD);
  const [selectedOperator, setSelectedOperator] = useState(OPERATORS.EQUALS);
  const [filterValue, setFilterValue] = useState("");

  const [selected, setSelected] = useState([]);
  const [pickedTarget, setPickedTarget] = useState(null);
  const [refusal, setRefusal] = useState(null);

  // Where the next filter goes. A dialog around this form can decide it.
  const target = props.target !== undefined ? props.target : pickedTarget;
  const fieldSelect = useRef(null);

  const selectionMade = selectedField !== NO_FIELD && !!fields[selectedField];
  const selectedType = selectionMade ? fields[selectedField].type : FILTER_TYPE.STRING;
  const allowedOperators = selectionMade ? operatorsOfType(selectedType) : [OPERATORS.EQUALS];
  const validatorsFailed = !isValidFilterValue(selectedType, selectedOperator, filterValue);

  const draftOptions = selectedOperator.dynamic_options === "asset_tags" ? assetTagOptions : selectedOperator.options;
  const draftOption = (draftOptions || []).find((option) => String(option.value) === String(filterValue));
  const draft = !selectionMade ? null : {
    name: fields[selectedField].title,
    field: selectedField,
    operator: selectedOperator.name,
    sign: selectedOperator.sign,
    value: draftOption ? draftOption.name : filterValue
  };
  const draftSignature = JSON.stringify(draft);

  const changeField = (field) => {
    setFilterValue("");
    setSelectedField(fields[field] ? field : NO_FIELD);

    const offered = fields[field] ? operatorsOfType(fields[field].type) : [OPERATORS.EQUALS];
    const preSelected = preSelectedOperator ? offered.find((operator) => operator.name === preSelectedOperator) : null;
    setSelectedOperator(preSelected ? preSelected : offered[0]);
  }

  const onFilterSelected = (e) => {
    e.preventDefault();
    changeField(e.target.options[e.target.selectedIndex].value);
  }

  const onOperatorSelected = (e) => {
    e.preventDefault();

    const operator = OPERATORS[e.target.value.toUpperCase()];

    if (operator.no_value) {
      setFilterValue("");
    }

    setSelectedOperator(operator);
  }

  const onFilterValueChanged = (e) => {
    e.preventDefault();
    setFilterValue(e.target.value);
  }

  useEffect(() => {
    if (preSelectedField && preSelectedValue != null) {
      changeField(preSelectedField);
      setFilterValue(preSelectedValue);
    }
  }, [preSelectedField, preSelectedValue]);

  useEffect(() => {
    if (props.onDraftChanged) {
      props.onDraftChanged(draft);
    }
  }, [draftSignature]);

  const filtersSignature = JSON.stringify(filtersToQueryParameters(filters));

  // Paths only mean something for the filters they were taken from.
  useEffect(() => {
    setSelected([]);
    setPickedTarget(null);
    setRefusal(null);
  }, [filtersSignature]);

  // Store filters in URL query param. The instance embedded in a quick filter dialog must not touch the page URL.
  useEffect(() => {
    if (preSelectedField || embedded) {
      return;
    }

    const queryParams = new URLSearchParams(window.location.search);
    const currentFilters = queryParams.get(urlParameter);

    if (previousFiltersRef.current !== filtersSignature && !appliedMonitor && !definitionPending) {
      previousFiltersRef.current = filtersSignature;
      if (appliedDefinition && appliedDefinition.signature === filtersSignature) {
        return;
      }

      setAppliedDefinition(null);
      queryParams.delete("monitor_definition");

      if (currentFilters !== filtersSignature) {
        // A link without filters, or with the same filters in the shape from before groups, is rewritten in place.
        const sameFilters = filtersSignature
            === JSON.stringify(filtersToQueryParameters(queryParametersToFilters(currentFilters, fields) || {}));

        queryParams.set(urlParameter, filtersSignature);
        navigate({ search: queryParams.toString() }, { replace: sameFilters });
      }
    }
  }, [filtersSignature, navigate]);

  // Store monitor that was loaded by user in URL query param.
  useEffect(() => {
    if (appliedMonitor) {
      const queryParams = new URLSearchParams(window.location.search);
      queryParams.set("monitor", appliedMonitor.uuid);
      queryParams.delete("filters");
      queryParams.delete("monitor_definition");
      navigate({ search: queryParams.toString() });
    }
  }, [appliedMonitor])

  useEffect(() => {
    const queryParams = new URLSearchParams(window.location.search);
    if (appliedDefinition && queryParams.has(urlParameter)) {
      queryParams.delete(urlParameter);
      navigate({ search: queryParams.toString() }, { replace: true });
    }
  }, [appliedDefinition])

  // Load monitor that was requested via URL query param.
  useEffect(() => {
    if (!preSelectedField && !embedded && urlRequestedMonitor && (!appliedMonitor || urlRequestedMonitor !== appliedMonitor.uuid)) {
      monitorsService.findOne(urlRequestedMonitor, organizationId, tenantId, applyMonitor)
      setShowUrlAppliedFilterHint(true);
    } else if (!definitionPending) {
      if (onMonitorsReady) {
        onMonitorsReady();
      }
    }
  }, [urlRequestedMonitor])

  useEffect(() => {
    if (!urlDefinition || (appliedDefinition && appliedDefinition.id === urlDefinition)) {
      return undefined;
    }

    const request = new AbortController();
    const loaded = () => {
      setDefinitionPending(false);
      if (onMonitorsReady) {
        onMonitorsReady();
      }
    }

    setDefinitionPending(true);
    setDefinitionError(null);
    monitorsService.findConnectDefinition(urlDefinition, organizationId, tenantId, (definition) => {
      if (definition.type !== monitorType) {
        setDefinitionError("The monitor is not a monitor of this data.");
      } else {
        const definitionFilters = reconstructFromNodeData(JSON.parse(definition.filters), fields);
        registerMonitorDefinitionFilters(definitionFilters, definition.id);
        setFilters(definitionFilters);
        setAppliedDefinition({
          id: definition.id, signature: JSON.stringify(filtersToQueryParameters(definitionFilters))
        });
      }

      loaded();
    }, (error) => {
      setDefinitionError(notFound(error)
          ? "Nzyme Connect does not provide this monitor." : "The monitor could not be loaded.");
      loaded();
    }, request.signal);

    return () => request.abort();
  }, [urlDefinition])

  // The node refuses some combinations. They are refused here first, with the reason.
  const change = (next) => {
    const problem = structureProblem(next, fields);
    if (problem) {
      setRefusal(problem);
      return;
    }

    setRefusal(null);
    setSelected([]);
    setPickedTarget(null);
    setFilters(fromTree(next));
  }

  const onFilterAdded = (e) => {
    e.preventDefault();

    change(withCondition(root, conditionOf(fields, selectedField, selectedOperator, filterValue), target));
    setFilterValue("");
  }

  // The focus moves to the form, so that picking a place visibly leads to the next step.
  const onTargetPicked = (picked) => {
    setPickedTarget(picked);
    if (picked && fieldSelect.current) {
      fieldSelect.current.focus();
    }
  }

  const onReset = () => {
    if (!confirm("Really remove all filters?")) {
      return;
    }

    change(toTree(null));
  }

  const standingProblem = structureProblem(root, fields);

  const selectedPaths = selected.map((key) => key.split(".").map(Number));
  const grouping = groupingOf(root, selectedPaths);

  const onFilterSelectedForGrouping = (path) => {
    const key = pathKey(path);
    setSelected(selected.includes(key) ? selected.filter((s) => s !== key) : selected.concat([key]));
  }

  const editor = {
    selected: selected,
    target: target,
    draft: draft,
    onSelect: onFilterSelectedForGrouping,
    onRemove: (path) => change(withoutNode(root, path)),
    onConnector: (groupPath, index, op) => change(withConnector(root, groupPath, index, op)),
    onNegate: (path) => change(withGroupNegated(root, path)),
    onDissolve: (path) => change(withGroupDissolved(root, path)),
    onTarget: mode === MODE.FORM ? onTargetPicked : null
  };

  const quickFilterActive = (quickFilter) => quickFilter.filters.every((wanted) => hasRowCondition(root, wanted));

  const onQuickFilterSelected = (quickFilter) => {
    const wasActive = quickFilterActive(quickFilter);

    const replaced = quickFilters.filter(quickFilterActive).flatMap((active) => active.filters);
    let next = withoutRowConditions(root, replaced);

    if (!wasActive) {
      const wanted = queryParametersToFilters(JSON.stringify({op: "and", items: quickFilter.filters}), fields);
      next = withRows(next, conditionsOf(wanted));
    }

    change(next);
  }

  const switchMode = () => {
    const next = mode === MODE.FORM ? MODE.EXPRESSION : MODE.FORM;
    Store.set("filter_input_mode", next);
    setPickedTarget(null);
    setMode(next);
  }

  const toggleSaveAsMonitor = () => {
    setShowSaveAsMonitorDialog(!showSaveAsMonitorDialog);
  }

  const toggleApplyExistingMonitor = () => {
    setShowApplyExistingMonitorDialog(!showApplyExistingMonitorDialog);
  }

  const applyExistingMonitorDialog = () => {
    if (!showApplyExistingMonitorDialog) {
      return null;
    }

    return <ApplyExistingMonitorDialog monitorType={monitorType}
                                       onApply={(monitor) => {
                                         // Only the details of a monitor have the filters with its exclusions.
                                         if (monitor.source === "CONNECT") {
                                           monitorsService.findOne(monitor.uuid, organizationId, tenantId, applyMonitor);
                                         } else {
                                           applyMonitor(monitor);
                                         }

                                         toggleApplyExistingMonitor();
                                       }}
                                       onClose={toggleApplyExistingMonitor} />
  }

  const saveAsMonitorDialog = () => {
    if (!showSaveAsMonitorDialog) {
      return null;
    }

    return <SaveFilterAsMonitorDialog filters={filters}
                                      appliedMonitor={appliedMonitor}
                                      onClose={toggleSaveAsMonitor}
                                      onSave={onSaveAsMonitor}  />
  }

  const applyMonitor = (monitor) => {
    const monitorFilters = reconstructFromNodeData(JSON.parse(monitor.effective_filters || monitor.filters), fields);
    registerMonitorFilters(monitorFilters, monitor.uuid);
    setFilters(monitorFilters);

    let newTaps = monitor.taps;
    if (monitor.taps === null) {
      newTaps = "*";
    }

    Store.set("selected_taps", newTaps);
    tapContext.set(newTaps);

    setAppliedMonitor(monitor);
    setAppliedDefinition(null);
    if (onMonitorsReady) {
      onMonitorsReady();
    }
  }

  const clearMonitor = (e) => {
    e.preventDefault();

    setAppliedMonitor(null);
    setUrlRequestedMonitor(null);
    setFilters(null);

    const queryParams = new URLSearchParams(window.location.search);
    queryParams.delete("monitor");
    navigate({ search: queryParams.toString() });

    setShowMonitorClearedHint(true);
  }

  if (!preSelectedField && !embedded && ((urlRequestedMonitor && !appliedMonitor) || definitionPending)) {
    return (
      <LoadingSpinner/>
    )
  }

  const form = () => {
    return (
      <>
        <select className="form-select form-select-sm" value={selectedField} ref={fieldSelect}
                onChange={onFilterSelected}>
          <option value={NO_FIELD}>Select a Field</option>

          {Object.keys(fields).map((field, i) => {
            return <option value={field} key={i}>{fields[field].title}</option>
          })}
        </select>

        <select className="form-select form-select-sm" value={selectedOperator.name}
                onChange={onOperatorSelected} disabled={!selectionMade}>
          {allowedOperators.map((operator, i) => {
            return <option value={operator.name} key={i}>{operator.sign}</option>
          })}
        </select>

        <FilterValueInput filterValue={filterValue}
                          operator={selectedOperator}
                          options={selectedOperator.dynamic_options === "asset_tags"
                            ? (assetTagOptions ? assetTagOptions : []) : undefined}
                          filterType={selectedType}
                          onChange={onFilterValueChanged}
                          disabled={!selectionMade || (selectionMade && selectedOperator.no_value)} />

        <button className="btn btn-primary" type="button"
                disabled={validatorsFailed || !selectionMade}
                onClick={onFilterAdded}>
          Add Filter
        </button>
      </>
    )
  }

  const actions = () => {
    return (
      <>
        { quickFilters && quickFilters.length > 0 ?
          <>
            <button className="btn btn-outline-secondary dropdown-toggle" type="button"
                    data-bs-toggle="dropdown" aria-expanded="false">
              Quick Filters
            </button>
            <ul className="dropdown-menu dropdown-menu-end">
              {quickFilters.map((quickFilter) => (
                <li key={quickFilter.title}>
                  <button className="dropdown-item d-flex align-items-center" type="button"
                          onClick={() => onQuickFilterSelected(quickFilter)}>
                    <span className="me-auto">{quickFilter.title}</span>
                    {quickFilterActive(quickFilter) ? <i className="fa-solid fa-check ms-3" /> : null}
                  </button>
                </li>
              ))}
            </ul>
          </> : null }

        { preSelectedField ? null :
          <button className="btn btn-outline-secondary" type="button" disabled={!filtersApplied(filters)}
                  onClick={onReset}>
            Reset
          </button> }

        { onSaveAsMonitor && monitorType ?
          <>
            <WithPermission permission={requiredUserPermissionForMonitorWriteAccess(monitorType)}>
              <button className="btn btn-outline-secondary" type="button"
                      disabled={!filtersApplied(filters)}
                      onClick={toggleSaveAsMonitor}>
                { appliedMonitor ? "Save Monitor" : "Save as new Monitor" }
              </button>
            </WithPermission>
            <button className="btn btn-outline-secondary" type="button" onClick={toggleApplyExistingMonitor}>
              Load Existing Monitor
            </button>

            {applyExistingMonitorDialog()}
            {saveAsMonitorDialog()}
          </> : null }
      </>
    )
  }

  const selectionControls = () => {
    if (selected.length === 0) {
      return null;
    }

    return (
      <div className="applied-filters-selection mt-2">
        <button className="btn btn-sm btn-outline-secondary" type="button" disabled={!grouping}
                onClick={() => change(withGrouped(root, selectedPaths))}>
          { grouping ? "Group with " + grouping.toUpperCase() : "Group" }
        </button>{' '}
        <button className="btn btn-sm btn-outline-secondary" type="button"
                disabled={!canNegate(root, selectedPaths)}
                onClick={() => change(withNegated(root, selectedPaths))}>
          Negate
        </button>{' '}
        <button className="btn btn-sm btn-outline-secondary" type="button" onClick={() => setSelected([])}>
          Clear Selection
        </button>

        { selected.length > 1 && !canNegate(root, selectedPaths) ?
          <span className="applied-filters-selection-hint">
            Only filters of the same row or group can be combined.
          </span> : null }
      </div>
    )
  }

  return (
      <div className="filters">
        <div className="input-group">
          { preSelectedField ? null :
            <button className="btn btn-outline-secondary" type="button" onClick={switchMode}
                    title={mode === MODE.FORM ? "Write filters as text" : "Build filters with the form"}>
              <i className={mode === MODE.FORM ? "fa-solid fa-code" : "fa-solid fa-list"} />
            </button> }

          { mode === MODE.FORM ? form() :
            <FilterExpressionInput fields={fields}
                                   dynamicOptions={dynamicOptions}
                                   filters={filters}
                                   onApply={change}
                                   onStatus={setExpressionStatus}
                                   applyOnBlur={Boolean(props.partOfForm)}
                                   onValidity={props.onInputValidity} /> }

          { mode === MODE.FORM ? actions() : null }
        </div>

        { mode === MODE.EXPRESSION && expressionStatus ?
          <div className={"filter-expression-status filter-expression-status--" + expressionStatus.kind}>
            {expressionStatus.text}
          </div> : null }

        { mode === MODE.EXPRESSION ? <div className="input-group mt-2">{actions()}</div> : null }

        {!hideAppliedFilters && <AppliedFilterList filters={filters}
                                                   appliedMonitor={appliedMonitor}
                                                   editor={editor} />}

        {!hideAppliedFilters && selectionControls()}

        { refusal || standingProblem ?
          <div className="applied-filters-refusal mt-2">{refusal || standingProblem}</div> : null }

        { appliedMonitor ?
          <a href="#" className="btn btn-outline-secondary btn-sm mt-2" onClick={clearMonitor}>Clear Monitor</a> : null }
        { showMonitorClearedHint ?
          <div className="alert alert-info alert-dismissible mt-2 mb-0">
            Monitor cleared. Tap selection may have changed. Please verify.

            <button type="button" className="btn-close" onClick={(e) => {
              e.preventDefault();
              setShowMonitorClearedHint(false)
            }}></button>
          </div> : null}
        { (appliedMonitor && appliedMonitor.partial_data) ?
          <div className="alert alert-warning mt-2 mb-0">
            At least one tap of the loaded monitor is not accessible by you. You may see partial
            data. Please check the monitor configuration.
          </div> : null }

        { definitionError ? <div className="alert alert-warning mt-2 mb-0">{definitionError}</div> : null }

        { showUrlAppliedFilterHint ?
          <div className="alert alert-info alert-dismissible mt-2 mb-0">
            Monitor loaded. Tap selection may have changed. Please verify.

            <button type="button" className="btn-close" onClick={(e) => {
              e.preventDefault();
              setShowUrlAppliedFilterHint(false)
            }}></button>
          </div> : null}
      </div>
  )

}
