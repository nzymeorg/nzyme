import {useEffect, useState} from "react";
import Dot11Service from "../../../services/Dot11Service";

const dot11Service = new Dot11Service();

export default function useBanditRuleOptions() {

  const [options, setOptions] = useState(null);

  useEffect(() => {
    const request = new AbortController();

    dot11Service.findBanditRuleOptions(setOptions, undefined, request.signal);

    return () => request.abort();
  }, []);

  return options;

}
