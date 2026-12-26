import React from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import ApiRoutes from "../../../../util/ApiRoutes";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import ColumnSorting from "../../../shared/ColumnSorting";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import AutomaticDot11MacAddressLink from "../../../shared/context/macs/AutomaticDot11MacAddressLink";
import AccessPointFingerprint from "../../fingerprints/AccessPointFingerprint";
import BanditDeviceId from "../BanditDeviceId";

const ANY = <span className="text-muted">Any</span>;

export default function BanditExclusionsTable({exclusions, page, setPage, perPage, orderColumn, setOrderColumn,
                                                orderDirection, setOrderDirection, filterFields, setFilters,
                                                filtered}) {

  if (!exclusions) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (exclusions.total === 0) {
    return (
        <div className="alert alert-info mb-0">
          {filtered ? "No exclusions match the filters." : "No exclusions created."}
        </div>
    )
  }

  const columnSorting = (columnName) => {
    return <ColumnSorting thisColumn={columnName}
                          orderColumn={orderColumn}
                          setOrderColumn={setOrderColumn}
                          orderDirection={orderDirection}
                          setOrderDirection={setOrderDirection} />
  }

  const filterIcon = (field, value) => {
    return <FilterValueIcon setFilters={setFilters} fields={filterFields} field={field} value={value} />
  }

  const matchesKnown = exclusions.exclusions.every((e) => e.match_count !== null && e.match_count !== undefined);

  return (
      <React.Fragment>
        <p className="mb-2 mt-0">
          <strong>Total:</strong> {numeral(exclusions.total).format("0,0")}
        </p>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Name {columnSorting("name")}</th>
            <th>Bandit {columnSorting("bandit_name")}</th>
            <th>BSSID {columnSorting("bssid")}</th>
            <th>SSID {columnSorting("ssid")}</th>
            <th>Fingerprint</th>
            <th>Device ID</th>
            <th>Status {columnSorting("enabled")}</th>
            {matchesKnown ?
                <React.Fragment>
                  <th>Matches {columnSorting("match_count")}</th>
                  <th>Last Match {columnSorting("last_matched_at")}</th>
                </React.Fragment> : null}
          </tr>
          </thead>
          <tbody>
          {exclusions.exclusions.map((exclusion) => {
            return (
                <tr key={exclusion.uuid}>
                  <td className="text-break" style={{maxWidth: 320}}>
                    <Link to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.DETAILS(exclusion.uuid)}>
                      <bdi>{exclusion.name}</bdi>
                    </Link>{" "}
                    {filterIcon("name", exclusion.name)}
                  </td>
                  <td className="text-break" style={{maxWidth: 260}}>
                    {exclusion.bandit_id ?
                        <React.Fragment>
                          <bdi>{exclusion.bandit_name}</bdi> {filterIcon("bandit_name", exclusion.bandit_name)}
                        </React.Fragment> : ANY}
                  </td>
                  <td>
                    {exclusion.bssid ?
                        <AutomaticDot11MacAddressLink mac={exclusion.bssid.mac.address}
                                                      type={exclusion.bssid.type}
                                                      addressWithContext={exclusion.bssid.mac}
                                                      filterElement={filterIcon("bssid", exclusion.bssid.mac.address)} />
                        : ANY}
                  </td>
                  <td className="text-break" style={{maxWidth: 220}}>
                    {exclusion.ssid ?
                        <React.Fragment>
                          <bdi>{exclusion.ssid}</bdi> {filterIcon("ssid", exclusion.ssid)}
                        </React.Fragment> : ANY}
                  </td>
                  <td>
                    {exclusion.fingerprint ?
                        <React.Fragment>
                          <AccessPointFingerprint fingerprint={exclusion.fingerprint} shortened={true} />{" "}
                          {filterIcon("fingerprint", exclusion.fingerprint)}
                        </React.Fragment> : ANY}
                  </td>
                  <td>
                    {exclusion.device_id ?
                        <React.Fragment>
                          <BanditDeviceId id={exclusion.device_id} shortened={true} />{" "}
                          {filterIcon("device_id", exclusion.device_id)}
                        </React.Fragment> : ANY}
                  </td>
                  <td>
                    {exclusion.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}{" "}
                    {filterIcon("enabled", exclusion.enabled ? "true" : "false")}
                  </td>
                  {matchesKnown ?
                      <React.Fragment>
                        <td>{numeral(exclusion.match_count).format("0,0")}</td>
                        <td>
                          {exclusion.last_matched_at ?
                              <span title={moment(exclusion.last_matched_at).format()}>
                                {moment(exclusion.last_matched_at).fromNow()}
                              </span>
                              : <span className="text-muted">Never</span>}
                        </td>
                      </React.Fragment> : null}
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={exclusions.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
