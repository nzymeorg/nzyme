import {useContext, useEffect, useState} from "react";
import {TapContext} from "../../../App";
import TapsService from "../../../services/TapsService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import useUrlParams from "../useUrlParams";
import {singleTapSelected} from "../../../util/Tools";

const tapsService = new TapsService();

export default function useCardTap(urlParameter, strengths) {

  const [organizationId, tenantId] = useSelectedTenant();
  const selectedTaps = useContext(TapContext).taps;

  const defaults = {};
  defaults[urlParameter] = "";
  const [urlParams, setUrlParams] = useUrlParams(defaults);

  const [taps, setTaps] = useState(null);

  useEffect(() => {
    const controller = new AbortController();
    setTaps(null);
    tapsService.findAllTapsHighLevel(organizationId, tenantId,
        (response) => setTaps(response.data.taps), () => setTaps([]), controller.signal);

    return () => controller.abort();
  }, [organizationId, tenantId]);

  const known = (uuid) => taps.some((tap) => tap.uuid === uuid);

  let tap = null;
  if (taps && taps.length > 0) {
    const strongest = (strengths ? strengths : [])
        .filter((s) => known(s.tap_uuid))
        .sort((a, b) => b.signal_strength - a.signal_strength)[0];

    if (known(urlParams[urlParameter])) {
      tap = urlParams[urlParameter];
    } else if (singleTapSelected(selectedTaps) && known(selectedTaps[0])) {
      tap = selectedTaps[0];
    } else {
      tap = strongest ? strongest.tap_uuid : taps[0].uuid;
    }
  }

  const setTap = (uuid) => {
    const patch = {};
    patch[urlParameter] = uuid;
    setUrlParams(patch);
  }

  return {taps: taps, tap: tap, setTap: setTap};

}
