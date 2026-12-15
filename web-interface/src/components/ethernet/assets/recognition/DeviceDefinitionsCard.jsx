import React, {useEffect, useState} from "react";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import DeviceRecognitionService from "../../../../services/ethernet/DeviceRecognitionService";
import DeviceDefinitionsTable from "./DeviceDefinitionsTable";

const deviceRecognitionService = new DeviceRecognitionService();

const PER_PAGE = 25;

export default function DeviceDefinitionsCard({organizationId, tenantId, filters, setFilters, revision}) {

  const [orderColumn, setOrderColumn] = useState("category");
  const [orderDirection, setOrderDirection] = useState("ASC");

  const [definitions, setDefinitions] = useState(null);
  const [localRevision, setLocalRevision] = useState(0);

  // The page belongs to what is listed. Another selection starts at the first page without a request for the old one.
  const listed = JSON.stringify([organizationId, tenantId, filters, orderColumn, orderDirection]);
  const [paging, setPaging] = useState({listed: listed, page: 1});
  const page = paging.listed === listed ? paging.page : 1;
  const setPage = (p) => setPaging({listed: listed, page: p});

  useEffect(() => {
    let current = true;

    setDefinitions(null);
    deviceRecognitionService.findDefinitions(organizationId, tenantId, filters, orderColumn, orderDirection, PER_PAGE,
      (page - 1) * PER_PAGE, (response) => {
        if (!current) {
          return;
        }

        // The page can be past the end after a definition left the listing. The last page is shown then.
        if (response.definitions.length === 0 && response.total > 0 && page > 1) {
          setPage(Math.ceil(response.total / PER_PAGE));
        } else {
          setDefinitions(response);
        }
      });

    return () => { current = false; }
  }, [organizationId, tenantId, filters, orderColumn, orderDirection, page, revision, localRevision]);

  return (
    <React.Fragment>
      <CardTitleWithControls title="Definitions"
                             refreshAction={() => setLocalRevision((r) => r + 1)} />

      <p className="text-muted">
        An asset is only recognized as a device when recognition is on for both the definition and its category.
      </p>

      <DeviceDefinitionsTable definitions={definitions}
                              page={page}
                              setPage={setPage}
                              perPage={PER_PAGE}
                              orderColumn={orderColumn}
                              setOrderColumn={setOrderColumn}
                              orderDirection={orderDirection}
                              setOrderDirection={setOrderDirection}
                              setFilters={setFilters}
                              organizationId={organizationId}
                              tenantId={tenantId}
                              onChanged={() => setLocalRevision((r) => r + 1)} />
    </React.Fragment>
  )

}
