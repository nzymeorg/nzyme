import React, {useContext, useEffect, useState} from "react";
import {toast} from "react-toastify";
import SectionMenuBar from "../../../shared/SectionMenuBar";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import ApiRoutes from "../../../../util/ApiRoutes";
import usePageTitle from "../../../../util/UsePageTitle";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import DeviceRecognitionService from "../../../../services/ethernet/DeviceRecognitionService";
import {UserContext} from "../../../../App";
import {apiErrorMessage, userHasPermission} from "../../../../util/Tools";
import {ASSETS_MENU_ITEMS} from "../AssetsMenuItems";
import DeviceDefinitionsUnavailableCard from "./DeviceDefinitionsUnavailableCard";
import VampireCategoriesTable from "./VampireCategoriesTable";
import VampiresTable from "./VampiresTable";
import VampireAlertingScopeDialog from "./VampireAlertingScopeDialog";

const deviceRecognitionService = new DeviceRecognitionService();

const PER_PAGE = 25;

export default function VampiresPage() {

  usePageTitle("Vampire Alerting");

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canEdit = userHasPermission(user, "ethernet_assets_manage")
      && userHasPermission(user, "ethernet_monitoring_manage");

  const [available, setAvailable] = useState(null);
  const [categories, setCategories] = useState(null);
  const [vampires, setVampires] = useState(null);
  const [page, setPage] = useState(1);

  const [categoriesRevision, setCategoriesRevision] = useState(0);
  const [vampiresRevision, setVampiresRevision] = useState(0);

  const [editedCategory, setEditedCategory] = useState(null);
  const [editedVampire, setEditedVampire] = useState(null);

  useEffect(() => {
    let current = true;

    deviceRecognitionService.getStatus(organizationId, tenantId, (response) => {
      if (current) {
        setAvailable(response.available);
      }
    });

    return () => { current = false; }
  }, [organizationId, tenantId]);

  useEffect(() => {
    if (!available) {
      return;
    }

    let current = true;

    setCategories(null);
    deviceRecognitionService.findAllCategories(organizationId, tenantId, (response) => {
      if (current) {
        setCategories(response);
      }
    });

    return () => { current = false; }
  }, [available, organizationId, tenantId, categoriesRevision]);

  useEffect(() => {
    if (!available) {
      return;
    }

    let current = true;

    setVampires(null);
    deviceRecognitionService.findAllDefinitions(organizationId, tenantId, null, true, null, PER_PAGE,
      (page - 1) * PER_PAGE, (response) => {
        if (current) {
          setVampires(response);
        }
      });

    return () => { current = false; }
  }, [available, organizationId, tenantId, page, vampiresRevision]);

  const refreshCategories = () => {
    setCategoriesRevision((r) => r + 1);
    setVampiresRevision((r) => r + 1);
  }

  const onCategorySaved = () => {
    toast.success("Alerting of the category saved.");
    setEditedCategory(null);
    refreshCategories();
  }

  const onVampireSaved = () => {
    toast.success("Alerting of the vampire saved.");
    setEditedVampire(null);
    setVampiresRevision((r) => r + 1);
  }

  const onError = (error) => toast.error(apiErrorMessage(error, "Could not save the alerting."));

  // The scope stays as it is. A deleted segment cannot be saved again.
  const segmentsOf = (target) => target.alerting && target.alerting.scope === "SEGMENTS"
      ? target.alerting.segments.filter((s) => s.name).map((s) => s.uuid) : [];
  const scopeLost = (target) => target.alerting && target.alerting.scope === "SEGMENTS" && segmentsOf(target).length === 0;
  const alertingRequest = (target, enabled) => segmentsOf(target).length > 0
      ? {enabled: enabled, scope: "SEGMENTS", segments: segmentsOf(target)}
      : {enabled: enabled, scope: "ALL", segments: []};

  const setCategoryAlerting = (category, enabled) => {
    // Without the segments it was limited to, the alerting would apply everywhere. That is decided in the dialog.
    if (enabled && scopeLost(category)) {
      setEditedCategory(category);
      return;
    }

    deviceRecognitionService.setCategoryAlerting(category.id, organizationId, tenantId, alertingRequest(category, enabled), () => {
      toast.success("Alerting of the category \"" + category.name + "\" " + (enabled ? "enabled." : "disabled."));
      refreshCategories();
    }, onError);
  }

  const setVampireAlerting = (vampire, enabled) => {
    if (enabled && scopeLost(vampire)) {
      setEditedVampire(vampire);
      return;
    }

    deviceRecognitionService.setDefinitionAlerting(vampire.id, organizationId, tenantId, alertingRequest(vampire, enabled), () => {
      toast.success(enabled === null
          ? "\"" + vampire.name + "\" follows the alerting of its category again."
          : "Alerting of \"" + vampire.name + "\" " + (enabled ? "enabled." : "disabled."));
      setVampiresRevision((r) => r + 1);
    }, onError);
  }

  const content = () => {
    if (available === null) {
      return <div className="mt-3"><LoadingSpinner /></div>
    }

    if (!available) {
      return <DeviceDefinitionsUnavailableCard />
    }

    return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Alerting by Category"
                                       refreshAction={refreshCategories}
                                       helpLink="https://go.nzyme.org/ethernet-vampires-alerting" />

                <p className="text-muted">
                  An asset that is recognized as a vampire raises an alert if alerting is enabled for the vampire
                  or for its category.
                </p>

                <VampireCategoriesTable categories={categories}
                                        canEdit={canEdit}
                                        onSetAlerting={setCategoryAlerting}
                                        onEditScope={setEditedCategory} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Vampires"
                                       refreshAction={() => setVampiresRevision((r) => r + 1)} />

                <p className="text-muted">
                  A vampire follows the alerting of its category until it gets a setting of its own.
                </p>

                <VampiresTable vampires={vampires}
                               page={page}
                               setPage={setPage}
                               perPage={PER_PAGE}
                               canEdit={canEdit}
                               onSetAlerting={setVampireAlerting}
                               onEditScope={setEditedVampire} />
              </div>
            </div>
          </div>
        </div>

        {editedCategory ?
          <VampireAlertingScopeDialog organizationId={organizationId}
                                      tenantId={tenantId}
                                      category={true}
                                      target={editedCategory}
                                      alerting={editedCategory.alerting}
                                      onClose={() => setEditedCategory(null)}
                                      onComplete={onCategorySaved} /> : null}

        {editedVampire ?
          <VampireAlertingScopeDialog organizationId={organizationId}
                                      tenantId={tenantId}
                                      target={editedVampire}
                                      alerting={editedVampire.alerting}
                                      onClose={() => setEditedVampire(null)}
                                      onComplete={onVampireSaved} /> : null}
      </React.Fragment>
    )
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <SectionMenuBar items={ASSETS_MENU_ITEMS}
                          activeRoute={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.VAMPIRES} />
        </div>
      </div>

      {content()}
    </React.Fragment>
  )

}
