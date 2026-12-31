import React, {useContext, useEffect, useState} from "react";
import moment from "moment";
import numeral from "numeral";
import Dot11Service from "../../../../services/Dot11Service";
import ApiRoutes from "../../../../util/ApiRoutes";
import {TapContext} from "../../../../App";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import LoadError from "../../../shared/LoadError";
import Paginator from "../../../misc/Paginator";
import ColumnSorting from "../../../shared/ColumnSorting";
import Dot11MacAddress from "../../../shared/context/macs/Dot11MacAddress";

const dot11Service = new Dot11Service();

const PER_PAGE = 25;

export default function RecognizedBssids({definitionId, timeRange, revision}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;
  const tapsKey = Array.isArray(selectedTaps) ? selectedTaps.join(",") : selectedTaps;

  const [bssids, setBssids] = useState(null);
  const [error, setError] = useState(null);

  const [orderColumn, setOrderColumn] = useState("last_seen");
  const [orderDirection, setOrderDirection] = useState("DESC");
  const [page, setPage] = useState(1);

  useEffect(() => {
    setPage(1);
  }, [definitionId, timeRange, tapsKey, orderColumn, orderDirection]);

  useEffect(() => {
    const request = new AbortController();

    setBssids(null);
    setError(null);
    dot11Service.findBssidsOfDeviceDefinition(definitionId, timeRange, selectedTaps, orderColumn, orderDirection,
        PER_PAGE, (page - 1) * PER_PAGE, setBssids, setError, request.signal);

    return () => request.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [definitionId, timeRange, tapsKey, orderColumn, orderDirection, page, revision]);

  if (error) {
    return <LoadError error={error} name="recognized BSSIDs" />
  }

  if (!bssids) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (bssids.total === 0) {
    return (
        <div className="alert alert-info mb-0">
          The selected taps recognized no BSSID as this device in the time range.
        </div>
    )
  }

  const sorting = (column) => (
      <ColumnSorting thisColumn={column}
                     orderColumn={orderColumn}
                     setOrderColumn={setOrderColumn}
                     orderDirection={orderDirection}
                     setOrderDirection={setOrderDirection} />
  );

  return (
      <React.Fragment>
        <p className="mb-2 mt-0">
          <strong>Total:</strong> {numeral(bssids.total).format("0,0")}
        </p>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>BSSID {sorting("bssid")}</th>
            <th>OUI</th>
            <th>Taps {sorting("tap_count")}</th>
            <th style={{width: 210}}>First Recognized {sorting("first_seen")}</th>
            <th style={{width: 210}}>Last Recognized {sorting("last_seen")}</th>
          </tr>
          </thead>
          <tbody>
          {bssids.bssids.map((recognized) => {
            return (
                <tr key={recognized.bssid.address}>
                  <td>
                    <Dot11MacAddress addressWithContext={recognized.bssid}
                                     href={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(recognized.bssid.address)} />
                  </td>
                  <td>{recognized.bssid.oui ? recognized.bssid.oui : <span className="text-muted">Unknown</span>}</td>
                  <td>{numeral(recognized.tap_count).format("0,0")}</td>
                  <td>{moment(recognized.first_seen).format()}</td>
                  <td>{moment(recognized.last_seen).format()}</td>
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={bssids.total} perPage={PER_PAGE} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
