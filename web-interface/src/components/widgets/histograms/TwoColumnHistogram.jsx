import React, {useState} from "react";
import LoadingSpinner from "../../misc/LoadingSpinner";

import SimpleBarChart from "../charts/SimpleBarChart";
import HistogramHeader from "./HistogramHeader";

import Papa from "papaparse";
import {MODE_BAR_CHART, MODE_EXPORT, MODE_TABLE} from "./HistogramModes";
import {EXPORT_TYPE_CSV, EXPORT_TYPE_JSON, EXPORT_TYPE_TEXT, exportValue} from "./ExportTypes";
import HistogramValue from "./HistogramValue";
import Store from "../../../util/Store";
import FilterValueIcon from "../../shared/filtering/FilterValueIcon";
import {L4_SESSIONS_FILTER_FIELDS} from "../../ethernet/l4/L4SessionFilterFields";
import ColumnSorting from "../../shared/ColumnSorting";
import chartLabels from "./chartLabels";

function TwoColumnHistogram(props) {

  const data = props.data;
  const columnTitles = props.columnTitles;
  const customChartMarginLeft = props.customChartMarginLeft;
  const columnOneMaxLength = props.columnOneMaxLength;
  const limit = props.limit;
  const setLimit = props.setLimit;

  const columnFilterElements = props.columnFilterElements ? props.columnFilterElements : [];

  const columnPivotElements = props.columnPivotElements ? props.columnPivotElements : [];

  const withPivot = (filter, index, row) => {
    if (!columnPivotElements[index]) {
      return filter;
    }

    return <React.Fragment>{filter}{columnPivotElements[index](row)}</React.Fragment>
  }

  const orderColumn = props.orderColumn;
  const setOrderColumn = props.setOrderColumn;
  const orderDirection = props.orderDirection;
  const setOrderDirection = props.setOrderDirection;

  const [mode, setMode] = useState(MODE_TABLE);

  const [exportType, setExportType] = useState(EXPORT_TYPE_JSON);
  const [exportCopiedToClipboard, setExportCopiedToClipboard] = useState(false);

  const formatBarChartData = function() {
    const x = data.values.map((d) => d.column_two.value);
    const {labels, hovertext} = chartLabels(data.values.map((d) => d.column_one.value), columnOneMaxLength);

    return [
      {
        x: x.reverse(),
        y: labels.reverse(),
        hovertext: columnOneMaxLength ? hovertext.reverse() : undefined,
        hovertemplate: columnOneMaxLength ? "%{x}<br>%{hovertext}<extra></extra>" : undefined,
        type: 'bar',
        marker: { color: Store.get('dark_mode') ? '#e6e6e6' : '#1d30d7' },
        orientation: "h"
      }
    ]
  }

  const header = () => {
    return <HistogramHeader limit={limit} setLimit={setLimit}
                            mode={mode} setMode={setMode}
                            showBarChart={data.show_bar_chart}
                            count={data.total} />
  }

  const filterElement = (element, value) => {
    if (!element) {
      return null;
    }

    let selectedValue;
    if (element.metadataField) {
      // The filter value lives in the metadata, e.g. a numeric type shown as a human readable name.
      selectedValue = value.metadata ? value.metadata[element.metadataField] : null;
    } else if (Array.isArray(value.value)) {
      selectedValue = value.value[0];
    } else if (value.value && element.valueSubField) {
      // A structured value, like an L4Address, carries the filterable field in a sub field.
      selectedValue = value.value[element.valueSubField];
    } else {
      selectedValue = value.value;
    }

    // An optional metadata field can carry the operator to pre-select, e.g. "greater_than" for a bucket boundary.
    const operator = element.metadataOperatorField && value.metadata
        ? value.metadata[element.metadataOperatorField] : undefined;

    const field = element.metadataFilterField && value.metadata && value.metadata[element.metadataFilterField]
        ? value.metadata[element.metadataFilterField] : element.field;

    return <FilterValueIcon setFilters={element.setFilters}
                            fields={element.fields}
                            field={field}
                            value={selectedValue}
                            operator={operator} />
  }

  const orderElement = (column) => {
    if (!orderColumn || !setOrderColumn || !orderDirection || !setOrderDirection) {
      return null;
    }

    return <ColumnSorting thisColumn={column}
                          orderColumn={orderColumn}
                          setOrderColumn={setOrderColumn}
                          orderDirection={orderDirection}
                          setOrderDirection={setOrderDirection} />
  }

  const formatExport = () => {
    const formatted = [];

    data.values.forEach((d) => {
      formatted.push({
        [columnTitles[0]]: exportValue(d.column_one),
        [columnTitles[1]]: exportValue(d.column_two),
      });
    });

    return formatted;
  }

  const formatJsonExport = () => {
    return JSON.stringify(formatExport(),null, 2)
  }

  const formatCsvExport = () => {
    return Papa.unparse(formatExport(), {quotes: true});
  }

  const formatTextExport = () => {
    let result = "";

    data.values.forEach((d) => {
      result += exportValue(d.column_one) + ": " + d.column_two.value + "\n"
    });

    return result;
  }

  const exportData = () => {
    switch (exportType) {
      case EXPORT_TYPE_JSON:
        return formatJsonExport();
      case EXPORT_TYPE_CSV:
        return formatCsvExport()
      case EXPORT_TYPE_TEXT:
        return formatTextExport()
    }
  }

  const exportToClipboard = () => {
    navigator.clipboard.writeText(exportData()).then(() => setExportCopiedToClipboard(true));
  }

  const copiedToClipboard = () => {
    return <i className="fa-solid fa-check text-success" style={{position: "relative", top: 3, right: -7}}></i>
  }

  if (!data) {
    return <LoadingSpinner />
  }

  if (mode === MODE_TABLE) {
    return (
        <React.Fragment>
          {header()}

          <table className="table table-sm table-hover table-striped mb-0 mt-3">
            <thead>
            <tr>
              <th>#</th>
              <th>{columnTitles[0]} {orderElement("key")}</th>
              <th>{columnTitles[1]} {orderElement("value")}</th>
            </tr>
            </thead>
            <tbody>
            {data.values.map((d, i) => {
              return (
                  <tr key={i}>
                    <td className="text-muted">{i+1}</td>
                    <td>
                      <HistogramValue value={d.column_one}
                                      maxLength={columnOneMaxLength}
                                      filterElement={withPivot(filterElement(columnFilterElements[0], d.column_one), 0, d)} />
                    </td>
                    <td>
                      <HistogramValue value={d.column_two}
                                      filterElement={withPivot(filterElement(columnFilterElements[1], d.column_two), 1, d)} />
                    </td>
                  </tr>
              )
            })}
            </tbody>
          </table>
        </React.Fragment>
    )
  }

  if (mode === MODE_BAR_CHART) {
    return (
        <React.Fragment>
          {header()}

          <div className="mt-3">
            <SimpleBarChart
                height={100+(data.values.length*30)}
                customMarginBottom={25}
                customMarginLeft={customChartMarginLeft ? customChartMarginLeft : 110}
                finalData={formatBarChartData()}
                hovermode="y" />
          </div>
        </React.Fragment>
    )
  }

  if (mode === MODE_EXPORT) {
    return (
        <React.Fragment>
          {header()}

          <div className="mt-3">
            <textarea className="histogram-data-export form-control" value={exportData()} readOnly={true} />

            <div className="btn-group mt-1" style={{marginRight: 2}}>
              <button className="btn btn-outline-secondary btn-sm dropdown-toggle" type="button" data-bs-toggle="dropdown">
                Format: {exportType}
              </button>
              <ul className="dropdown-menu">
                <li>
                  <a className="dropdown-item" href="#"
                     onClick={(e) => {e.preventDefault(); setExportType(EXPORT_TYPE_JSON)}}>
                    JSON
                  </a>
                </li>
                <li>
                  <a className="dropdown-item" href="#"
                     onClick={(e) => {e.preventDefault(); setExportType(EXPORT_TYPE_CSV)}}>
                    CSV
                  </a>
                </li>
                <li>
                  <a className="dropdown-item" href="#"
                     onClick={(e) => {e.preventDefault(); setExportType(EXPORT_TYPE_TEXT)}}>
                    Text
                  </a>
                </li>
              </ul>
            </div>

            <button className="btn btn-sm btn-outline-secondary mt-1" onClick={exportToClipboard}>
              Copy to clipboard
            </button>

            {exportCopiedToClipboard ? copiedToClipboard() : null}
          </div>
        </React.Fragment>
    )
  }

}

export default TwoColumnHistogram;