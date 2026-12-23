import {FILTER_TYPE} from "../../../shared/filtering/Filters";
import RemoteSessionService from "../../../../services/ethernet/RemoteSessionService";
import {REMOTE_ACCESS_MONITOR_TYPES} from "./RemoteAccessMonitorTypes";

const TEXT = "text";
const NUMBER = "number";
const FLAG = "flag";
const AUTHENTICATION = "authentication";

const AUTHENTICATION_FIELD = {name: "authentication", title: "Authentication", type: AUTHENTICATION, column: true};

/*
 * The protocols of RemoteAccessProtocol on the node, with the same fields. A field with `column` is a column of the
 * list of sessions, and one with `top` has a list of its most common values under that title.
 */
const PROTOCOLS = [
  {
    id: "telnet",
    role: "TELNET_SERVER",
    tag: "Telnet",
    title: "Telnet",
    transport: "TCP",
    fields: [
      {name: "banner", title: "Banner", type: TEXT, column: true, top: "Top Banners"},
      {name: "login_name", title: "Login Name", type: TEXT, column: true, top: "Top Login Names"},
      {name: "terminal_type", title: "Terminal Type", type: TEXT, top: "Top Terminal Types"},
      {name: "terminal_width", title: "Terminal Width", type: NUMBER},
      {name: "terminal_height", title: "Terminal Height", type: NUMBER}
    ]
  },
  {
    id: "rlogin",
    role: "RLOGIN_SERVER",
    tag: "Rlogin",
    title: "rlogin",
    transport: "TCP",
    fields: [
      {name: "client_user", title: "Client User", type: TEXT, column: true, top: "Top Client Users"},
      {name: "server_user", title: "Server User", type: TEXT, column: true, top: "Top Server Users"},
      {name: "terminal_type", title: "Terminal Type", type: TEXT},
      {name: "terminal_speed", title: "Terminal Speed", type: NUMBER}
    ]
  },
  {
    id: "winrm",
    role: "WINRM_SERVER",
    tag: "WinRM",
    title: "WinRM",
    transport: "TCP",
    fields: [
      {name: "path", title: "Path", type: TEXT},
      {name: "user_agent", title: "User Agent", type: TEXT, top: "Top User Agents"},
      {name: "authentication_scheme", title: "Authentication Scheme", type: TEXT, top: "Top Authentication Schemes"},
      {name: "user_name", title: "User Name", type: TEXT, column: true, top: "Top User Names"},
      {name: "user_domain", title: "User Domain", type: TEXT},
      {name: "workstation", title: "Workstation", type: TEXT, top: "Top Workstations"},
      {name: "server_name", title: "Server Name", type: TEXT},
      {name: "server_dns_name", title: "Server DNS Name", type: TEXT},
      AUTHENTICATION_FIELD,
      {name: "message_encryption", title: "Message Encryption", type: FLAG}
    ]
  },
  {
    id: "ipmi",
    role: "IPMI_CONTROLLER",
    tag: "IPMI",
    title: "IPMI",
    transport: "UDP",
    fields: [
      {name: "version", title: "Version", type: TEXT},
      {name: "user_name", title: "User Name", type: TEXT, column: true, top: "Top User Names"},
      {name: "privilege_level", title: "Privilege Level", type: TEXT, top: "Top Privilege Levels"},
      {name: "authentication_algorithm", title: "Authentication Algorithm", type: TEXT, top: "Top Authentication Algorithms"},
      {name: "integrity_algorithm", title: "Integrity Algorithm", type: TEXT},
      {name: "confidentiality_algorithm", title: "Confidentiality Algorithm", type: TEXT},
      {name: "anonymous_login_enabled", title: "Anonymous Login Enabled", type: FLAG},
      AUTHENTICATION_FIELD,
      {name: "failure_reason", title: "Failure Reason", type: TEXT}
    ]
  }
];

const filterType = (field) => {
  switch (field.type) {
    case NUMBER: return FILTER_TYPE.NUMERIC;
    case FLAG: return FILTER_TYPE.BOOLEAN;
    case AUTHENTICATION: return FILTER_TYPE.REMOTE_ACCESS_AUTHENTICATION;
    default: return FILTER_TYPE.STRING;
  }
}

const filterFields = (protocol) => {
  const fields = {
    session_key: { title: "Session ID", type: FILTER_TYPE.STRING },
    client_address: { title: "Client IP Address", type: FILTER_TYPE.IP_ADDRESS },
    client_mac: { title: "Client MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
    client_tag: { title: "Client Asset Tag", type: FILTER_TYPE.ASSET_TAG },
    server_address: { title: "Server IP Address", type: FILTER_TYPE.IP_ADDRESS },
    server_port: { title: "Server Port", type: FILTER_TYPE.PORT_NUMBER },
    server_mac: { title: "Server MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
    server_tag: { title: "Server Asset Tag", type: FILTER_TYPE.ASSET_TAG }
  };

  protocol.fields.forEach((field) => {
    fields[field.name] = { title: field.title, type: filterType(field) };
  });

  fields.connection_status = { title: "Status", type: FILTER_TYPE.CONNECTION_STATUS };
  fields.bytes_count = { title: "Bytes", type: FILTER_TYPE.NUMERIC };
  fields.duration = { title: "Duration (ms)", type: FILTER_TYPE.NUMERIC };

  return fields;
}

export const REMOTE_ACCESS_PROTOCOLS = PROTOCOLS.map((protocol) => ({
  ...protocol,
  monitorType: Object.keys(REMOTE_ACCESS_MONITOR_TYPES)
      .find((type) => REMOTE_ACCESS_MONITOR_TYPES[type].protocol === protocol.id),
  filterFields: filterFields(protocol),
  service: new RemoteSessionService("remoteaccess/" + protocol.id)
}));

export const remoteAccessProtocol = (id) => REMOTE_ACCESS_PROTOCOLS.find((protocol) => protocol.id === id);

export const remoteAccessProtocolOfMonitorType = (monitorType) => {
  return REMOTE_ACCESS_PROTOCOLS.find((protocol) => protocol.monitorType === monitorType);
}

export const remoteAccessProtocolOfTag = (tag) => REMOTE_ACCESS_PROTOCOLS.find((protocol) => protocol.tag === tag);
