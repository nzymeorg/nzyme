import React, {useContext} from "react";
import {toast} from "react-toastify";
import DeviceRecognitionService from "../../../../services/ethernet/DeviceRecognitionService";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";

const deviceRecognitionService = new DeviceRecognitionService();

export default function RecognitionSwitch({category = false, target, enabled, organizationId, tenantId, onChanged}) {

  const user = useContext(UserContext);

  if (!userHasPermission(user, "ethernet_assets_manage")) {
    return enabled ? "On" : "Off";
  }

  const subject = (category ? "the category \"" : "\"") + target.name + "\"";

  const onToggle = () => {
    const question = enabled
        ? "Really switch off recognition of " + subject + "? Assets are no longer recognized as "
            + (category ? "any device of this category" : "this device") + ". All assets are evaluated again."
        : "Really switch on recognition of " + subject + "? All assets are evaluated again.";

    if (!confirm(question)) {
      return;
    }

    const onSuccess = () => {
      toast.success("Recognition of " + subject + " switched " + (enabled ? "off." : "on."));
      onChanged();
    }

    if (category) {
      deviceRecognitionService.setCategoryEnabled(target.id, organizationId, tenantId, !enabled, onSuccess);
    } else {
      deviceRecognitionService.setDefinitionEnabled(target.id, organizationId, tenantId, !enabled, onSuccess);
    }
  }

  return (
    <div className="form-check form-switch mb-0">
      <input className="form-check-input"
             type="checkbox"
             role="switch"
             aria-label={"Recognition of " + subject}
             checked={enabled}
             onChange={onToggle} />
    </div>
  )

}

export function DefinitionRecognitionSwitch({definition, organizationId, tenantId, onChanged}) {

  if (!definition.category_enabled) {
    return "Off, because the category is off";
  }

  return <RecognitionSwitch target={definition}
                            enabled={definition.enabled}
                            organizationId={organizationId}
                            tenantId={tenantId}
                            onChanged={onChanged} />

}
