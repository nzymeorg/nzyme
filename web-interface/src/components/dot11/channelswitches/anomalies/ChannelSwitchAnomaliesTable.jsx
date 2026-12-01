import React, {useContext} from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import Dot11Service from "../../../../services/Dot11Service";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import ColumnSorting from "../../../shared/ColumnSorting";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import AutomaticDot11MacAddressLink from "../../../shared/context/macs/AutomaticDot11MacAddressLink";
import PivotLink from "../../../shared/PivotLink";
import ApiRoutes from "../../../../util/ApiRoutes";
import FindingsBulkActions from "../../../ethernet/assets/identity/FindingsBulkActions";
import useRowSelection from "../../../ethernet/assets/identity/useRowSelection";
import {discoAnomalySignalTimeRange} from "../../disco/signal/DiscoSignalLinks";
import {CHANNEL_SWITCH_FILTER_FIELDS} from "../ChannelSwitchFilterFields";
import {channelSwitchSignalLink} from "../ChannelSwitchSignalLinks";
import {
  channelSwitchAnomalySummary,
  channelSwitchAnomalyTypeFilterField,
  channelSwitchAnomalyTypesOf,
  channelSwitchAnomalyTypeToName
} from "./ChannelSwitchAnomalyTypes";

const dot11Service = new Dot11Service();

export default function ChannelSwitchAnomaliesTable(props) {

  const anomalies = props.anomalies;
  const page = props.page;
  const setPage = props.setPage;
  const perPage = props.perPage;
  const setFilters = props.setFilters;
  const bulk = props.bulk;

  const user = useContext(UserContext);
  const selection = useRowSelection(anomalies ? anomalies.announcements : [], "id");
  const canManage = Boolean(bulk) && userHasPermission(user, "dot11_monitoring_manage");

  const done = (message) => () => {
    selection.clear();
    toast.success(message);
    bulk.onChanged();
  }

  const deleteSelected = (e) => {
    e.preventDefault();

    if (!confirm("Really delete the selected anomalies? This deletes their announcements.")) {
      return;
    }

    dot11Service.deleteChannelSwitches(selection.selected, bulk.organizationId, bulk.tenantId,
        done("Selected anomalies deleted."));
  }

  const deleteMatching = (e) => {
    e.preventDefault();

    if (!confirm("Really delete all anomalies that match the current filters and time range? This deletes their "
        + "announcements, also affects anomalies on other pages of the list and cannot be undone.")) {
      return;
    }

    dot11Service.deleteFilteredChannelSwitches(bulk.organizationId, bulk.tenantId, bulk.timeRange, bulk.filters,
        bulk.taps, true, done("Matching anomalies deleted."));
  }

  const columnSorting = (columnName) => {
    return <ColumnSorting thisColumn={columnName}
                          orderColumn={props.orderColumn}
                          setOrderColumn={props.setOrderColumn}
                          orderDirection={props.orderDirection}
                          setOrderDirection={props.setOrderDirection} />
  }

  const filterIcon = (field, value) => {
    if (!setFilters) {
      return null;
    }

    return <FilterValueIcon setFilters={setFilters} fields={CHANNEL_SWITCH_FILTER_FIELDS} field={field} value={value} />
  }

  if (!anomalies) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (anomalies.total === 0) {
    return <div className="alert alert-info mb-0">No anomalies recorded.</div>
  }

  return (
      <React.Fragment>
        {canManage ?
            <div className="d-flex align-items-center mb-2">
              <FindingsBulkActions selectedCount={selection.selected.length}
                                   matchingCount={anomalies.total}
                                   noun="anomaly"
                                   nounPlural="anomalies"
                                   actions={[{label: "Delete", onSelected: deleteSelected, onMatching: deleteMatching}]} />

              <span className="ms-3"><strong>Total:</strong> {numeral(anomalies.total).format("0,0")}</span>
            </div>
            : <p className="mb-2 mt-0">
              <strong>Total:</strong> {numeral(anomalies.total).format("0,0")}
            </p>}

        <table className="table table-sm table-hover table-striped mb-4 mt-3">
          <thead>
          <tr>
            {canManage ?
                <th>
                  <input className="form-check-input" type="checkbox" title="Select all rows of this page"
                         checked={selection.allSelected} onChange={selection.toggleAll} />
                </th> : null}
            <th>Anomaly {columnSorting("anomalies")}</th>
            <th>Access Point {columnSorting("bssid")}</th>
            <th>Observed</th>
            <th>Tap</th>
            <th style={{width: 210}}>Time {columnSorting("created_at")}</th>
          </tr>
          </thead>
          <tbody>
          {anomalies.announcements.map((cs) => {
            return (
                <tr key={cs.id}>
                  {canManage ?
                      <td>
                        <input className="form-check-input" type="checkbox"
                               checked={selection.selected.includes(cs.id)}
                               onChange={() => selection.toggle(cs.id)} />
                      </td> : null}
                  <td>
                    {channelSwitchAnomalyTypesOf(cs).map((type, i) => {
                      return (
                          <React.Fragment key={type}>
                            {i > 0 ? ", " : null}
                            <Link to={ApiRoutes.DOT11.CHANNEL_SWITCHES.ANOMALIES.DETAILS(cs.id)}>
                              {channelSwitchAnomalyTypeToName(type)}
                            </Link>
                            {filterIcon(channelSwitchAnomalyTypeFilterField(type), type)}
                          </React.Fragment>
                      )
                    })}
                  </td>
                  <td>
                    <AutomaticDot11MacAddressLink mac={cs.bssid.mac.address}
                                                  type={cs.bssid.type}
                                                  addressWithContext={cs.bssid.mac}
                                                  filterElement={filterIcon("bssid", cs.bssid.mac.address)} />
                  </td>
                  <td>
                    {channelSwitchAnomalySummary(cs)}
                    <PivotLink to={channelSwitchSignalLink([cs.bssid.mac.address],
                                   discoAnomalySignalTimeRange(cs.timestamp, cs.timestamp))}
                               title="Signal strength investigation of these frames"
                               icon={true}
                               className="ms-2 small" />
                  </td>
                  <td>{cs.tap_name ? cs.tap_name : <span className="text-muted">Unknown</span>}</td>
                  <td>{moment(cs.timestamp).format()}</td>
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={anomalies.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
