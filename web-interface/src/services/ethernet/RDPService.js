import RemoteSessionService, {detailsError, orTooMuchData, tapsList} from "./RemoteSessionService";
import RESTClient from "../../util/RESTClient";

export default class RDPService extends RemoteSessionService {

  constructor() {
    super("rdp");
  }

  findUdpTransportsOfSession(sessionId, organizationId, tenantId, taps, limit, offset, setTransports) {
    RESTClient.get(`${this.root}/show/${encodeURIComponent(sessionId)}/udptransports`,
        { organization_id: organizationId, tenant_id: tenantId, taps: tapsList(taps), limit: limit, offset: offset },
        (response) => setTransports(response.data), orTooMuchData(setTransports)
    )
  }

  findUdpTransportOfConversation(udpSessionKey, organizationId, tenantId, taps, setTransport, onNotFound, onFailed) {
    RESTClient.get(`/ethernet/rdp/udptransports/conversation/${encodeURIComponent(udpSessionKey)}`,
        { organization_id: organizationId, tenant_id: tenantId, taps: tapsList(taps) },
        (response) => setTransport(response.data), detailsError(onNotFound, onFailed)
    )
  }

}
