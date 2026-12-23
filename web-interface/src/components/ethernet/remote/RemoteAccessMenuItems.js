import ApiRoutes from "../../../util/ApiRoutes";

const protocol = (name, id) => ({name: name, href: ApiRoutes.ETHERNET.REMOTE.PROTOCOL.INDEX(id)});

export const REMOTE_ACCESS_MENU_ITEMS = [
  {name: "Shells", children: [
    {name: "SSH", href: ApiRoutes.ETHERNET.REMOTE.SSH.INDEX},
    protocol("Telnet", "telnet"),
    protocol("rlogin", "rlogin")
  ]},
  {name: "Desktops", children: [
    {name: "VNC", href: ApiRoutes.ETHERNET.REMOTE.VNC.INDEX},
    {name: "RDP", href: ApiRoutes.ETHERNET.REMOTE.RDP.INDEX}
  ]},
  {name: "Management", children: [
    protocol("WinRM", "winrm"),
    protocol("IPMI", "ipmi"),
    {name: "SNMP", href: ApiRoutes.ETHERNET.REMOTE.SNMP.INDEX}
  ]}
]
