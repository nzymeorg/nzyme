// Without imports, because the filter definitions load the names of monitor types.
export const REMOTE_ACCESS_MONITOR_TYPES = {
  ETHERNET_TELNET_SESSION: {protocol: "telnet", title: "Telnet"},
  ETHERNET_RLOGIN_SESSION: {protocol: "rlogin", title: "rlogin"},
  ETHERNET_WINRM_SESSION: {protocol: "winrm", title: "WinRM"},
  ETHERNET_IPMI_SESSION: {protocol: "ipmi", title: "IPMI"}
};
