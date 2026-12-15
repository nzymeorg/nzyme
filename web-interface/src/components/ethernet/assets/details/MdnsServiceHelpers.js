const SERVICE_TITLES = {
  "_airplay._tcp": "AirPlay",
  "_raop._tcp": "AirPlay Audio",
  "_companion-link._tcp": "Apple Companion Link",
  "_sleep-proxy._udp": "Bonjour Sleep Proxy",
  "_device-info._tcp": "Device Information",
  "_hap._tcp": "HomeKit Accessory",
  "_hap._udp": "HomeKit Accessory",
  "_homekit._tcp": "HomeKit",
  "_matter._tcp": "Matter",
  "_matterc._udp": "Matter Commissioning",
  "_meshcop._udp": "Thread Border Agent",
  "_trel._udp": "Thread Radio Encapsulation Link",
  "_googlecast._tcp": "Google Cast",
  "_androidtvremote2._tcp": "Android TV Remote",
  "_adb._tcp": "Android Debug Bridge",
  "_adb-tls-connect._tcp": "Android Debug Bridge",
  "_spotify-connect._tcp": "Spotify Connect",
  "_tidalconnect._tcp": "TIDAL Connect",
  "_qobuz-connect._tcp": "Qobuz Connect",
  "_sonos._tcp": "Sonos",
  "_daap._tcp": "Music Sharing (DAAP)",
  "_ipp._tcp": "Printing (IPP)",
  "_ipps._tcp": "Printing (IPP over TLS)",
  "_printer._tcp": "Printing (LPD)",
  "_pdl-datastream._tcp": "Printing (PDL Data Stream)",
  "_scanner._tcp": "Scanning",
  "_uscan._tcp": "Scanning (eSCL)",
  "_uscans._tcp": "Scanning (eSCL over TLS)",
  "_http._tcp": "Web Interface",
  "_https._tcp": "Web Interface (TLS)",
  "_ssh._tcp": "SSH",
  "_sftp-ssh._tcp": "SFTP",
  "_smb._tcp": "File Sharing (SMB)",
  "_afpovertcp._tcp": "File Sharing (AFP)",
  "_nfs._tcp": "File Sharing (NFS)",
  "_rfb._tcp": "Screen Sharing (VNC)",
  "_workstation._tcp": "Workstation",
  "_rtsp._tcp": "RTSP",
  "_mqtt._tcp": "MQTT",
  "_hue._tcp": "Philips Hue Bridge",
  "_elg._tcp": "Elgato",
  "_esphomelib._tcp": "ESPHome",
  "_home-assistant._tcp": "Home Assistant",
  "_dosvc._tcp": "Windows Delivery Optimization"
}

// Keys that vendors use for the same fact, in lower case. The first key that an instance has is taken.
// AirPlay audio uses "md" for its metadata types.
const OTHER_MEANING = {"_raop._tcp": ["md"]}

const TXT_DETAILS = [
  {label: "Model", keys: ["md", "model", "ty", "rpmd", "am", "mn", "usb_mdl", "mdl", "modelname", "modelid"]},
  {label: "Manufacturer", keys: ["manufacturer", "usb_mfg", "mfg", "vendor"]},
  {label: "Name", keys: ["fn", "name", "friendlyname"]},
  {label: "Version", keys: ["fv", "srcvers", "fw", "firmware", "swversion"]},
  {label: "Serial Number", keys: ["serialnumber", "serial", "sn"]}
]

export const mdnsServiceTitle = (serviceType) => SERVICE_TITLES[serviceType] || null;

export const parseTxtString = (string) => {
  const separator = string.indexOf("=");
  if (separator < 0) {
    return {key: string, value: null};
  }

  return {key: string.substring(0, separator), value: string.substring(separator + 1)};
}

export const mdnsTxtKeyMeaning = (serviceType, key) => {
  const k = key.toLowerCase();
  if ((OTHER_MEANING[serviceType] || []).includes(k)) {
    return null;
  }

  const detail = TXT_DETAILS.find((d) => d.keys.includes(k));
  return detail ? detail.label : null;
}

export const mdnsModel = (serviceType, txt) => {
  if (!txt) {
    return null;
  }

  const entries = txt.map(parseTxtString).filter((entry) => entry.value);
  const keys = TXT_DETAILS[0].keys.filter((k) => !(OTHER_MEANING[serviceType] || []).includes(k));
  for (const key of keys) {
    const entry = entries.find((e) => e.key.toLowerCase() === key);
    if (entry) {
      return entry.value;
    }
  }

  return null;
}
