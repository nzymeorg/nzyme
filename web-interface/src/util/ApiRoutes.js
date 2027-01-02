const ApiRoutes = {
  DASHBOARD: '/',
  USERPROFILE: {
    PROFILE: '/profile',
    PASSWORD: '/profile/password'
  },
  SYSTEM: {
    VERSION: '/system/version',
    AUTHENTICATION: {
      MANAGEMENT: {
        INDEX: '/system/authentication',
        SETTINGS: '/system/authentication/settings',
        ORGANIZATIONS: {
          DETAILS: (organizationId) => `/system/authentication/organizations/show/${organizationId}`,
          TENANTS_PAGE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/tenants`,
          ADMINS_PAGE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/administrators`,
          EVENTS_PAGE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/events`,
          DATABASE_PAGE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/database`,
          QUOTAS_PAGE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/quotas`,
          SUBSYSTEMS_PAGE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/subsystems`,
          CREATE: '/system/authentication/organizations/create',
          EDIT: (organizationId) => `/system/authentication/organizations/show/${organizationId}/edit`,
          ADMINS: {
            CREATE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/admins/create`,
            DETAILS: (organizationId, userId) => `/system/authentication/organizations/show/${organizationId}/admins/show/${userId}`,
            EDIT: (organizationId, userId) => `/system/authentication/organizations/show/${organizationId}/admins/show/${userId}/edit`,
          },
          EVENTS: {
            ACTIONS: {
              DETAILS: (organizationId, actionId) => `/system/authentication/organizations/show/${organizationId}/events/actions/show/${actionId}`,
              CREATE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/events/actions/create`,
              EDIT: (organizationId, actionId) => `/system/authentication/organizations/show/${organizationId}/events/actions/show/${actionId}/edit`
            },
            SUBSCRIPTIONS: {
              DETAILS: (organizationId, eventTypeName) => `/system/authentication/organizations/show/${organizationId}/events/subscriptions/${eventTypeName}`
            }
          }
        },
        TENANTS: {
          DETAILS: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}`,
          TAPS_PAGE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/taps`,
          USERS_PAGE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/users`,
          INTEGRATIONS_PAGE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/integrations`,
          DATABASE_PAGE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/database`,
          QUOTAS_PAGE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/quotas`,
          SUBSYSTEMS_PAGE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/subsystems`,
          DASHBOARDS_PAGE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/dashboards`,
          MONITOR_PERFORMANCE_PAGE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/monitors/performance`,
          CREATE: (organizationId) => `/system/authentication/organizations/show/${organizationId}/tenants/create`,
          EDIT: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/edit`,
          INTEGRATIONS: {
          }
        },
        USERS: {
          CREATE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/users/create`,
          DETAILS: (organizationId, tenantId, userId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/users/show/${userId}`,
          EDIT: (organizationId, tenantId, userId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/users/show/${userId}/edit`,
        },
        TAPS: {
          CREATE: (organizationId, tenantId) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/taps/create`,
          DETAILS: (organizationId, tenantId, tapUuid) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/taps/show/${tapUuid}`,
          EDIT: (organizationId, tenantId, tapUuid) => `/system/authentication/organizations/show/${organizationId}/tenants/show/${tenantId}/taps/show/${tapUuid}/edit`,
        },
        SUPERADMINS: {
          CREATE: '/system/authentication/superadmins/create',
          DETAILS: (userId) => `/system/authentication/superadmins/show/${userId}`,
          EDIT: (userId) => `/system/authentication/superadmins/show/${userId}/edit`,
        },
      }
    },
    TAPS: {
      INDEX: '/system/taps',
      DETAILS: uuid => `/system/taps/show/${uuid}`,
      METRICDETAILS: (uuid, metricType, metricName) => `/system/taps/show/${uuid}/metrics/show/${metricType}/${metricName}`
    },
    CRYPTO: {
      INDEX: '/system/crypto',
      TLS: {
        CERTIFICATE: nodeUUID => `/system/crypto/tls/certificate/show/${nodeUUID}`,
        WILDCARD: {
          UPLOAD: '/system/crypto/tls/certificate/wildcard/upload',
          EDIT: (certificateId) => `/system/crypto/tls/certificate/wildcard/show/${certificateId}`
        }
      }
    },
    MONITORING: {
      INDEX: '/system/monitoring',
      PROMETHEUS: {
        INDEX: '/system/monitoring/prometheus'
      }
    },
    CLUSTER: {
      INDEX: '/system/cluster',
      MESSAGING: {
        INDEX: '/system/cluster/messaging'
      },
      NODES: {
        DETAILS: uuid => `/system/cluster/nodes/show/${uuid}`
      }
    },
    HEALTH: {
      INDEX: '/system/health'
    },
    DATABASE: {
      INDEX: '/system/database',
      HEALTH: '/system/database/health',
      SETTINGS: '/system/database/settings'
    },
    INTEGRATIONS: {
      INDEX: '/system/integrations',
      GEOIP: {
        IPINFO: '/system/integrations/geoip/ipinfo'
      }
    },
    EVENTS: {
      INDEX: '/system/events',
      ACTIONS: {
        DETAILS: actionId => `/system/events/actions/show/${actionId}`,
        CREATE: '/system/events/actions/create',
        EDIT: actionId => `/system/events/actions/show/${actionId}/edit`,
      },
      SUBSCRIPTIONS: {
        DETAILS: eventTypeName => `/system/events/subscriptions/show/${eventTypeName}`
      }
    },
    CONNECT: '/system/connect',
    LOOKANDFEEL: '/system/lookandfeel',
    SUBSYSTEMS: '/system/subsystems'
  },
  SEARCH: {
    RESULTS: '/search/results'
  },
  LOCATIONS: {
    INDEX: '/locations',
    DETAILS: uuid => `/locations/show/${uuid}`,
    CREATE: '/locations/create',
    EDIT: uuid => `/locations/show/${uuid}/edit`,
    BUILDING: uuid => `/locations/show/${uuid}/building`,
    FLOOR: (uuid, floorId) => `/locations/show/${uuid}/building?floor=${floorId}`,
  },
  DASHBOARDS: {
    INDEX: '/dashboards',
    CREATE: '/dashboards/create',
    DETAILS: uuid => `/dashboards/show/${uuid}`,
    EDIT: uuid => `/dashboards/show/${uuid}/edit`,
    VIEW: uuid => `/dashboards/show/${uuid}/view`,
    DISPLAYS: {
      INDEX: '/dashboards/displays',
      CREATE: '/dashboards/displays/create',
      DETAILS: uuid => `/dashboards/displays/show/${uuid}`,
      EDIT: uuid => `/dashboards/displays/show/${uuid}/edit`
    }
  },
  DISPLAY: '/display',
  ETHERNET: {
    OVERVIEW: '/ethernet/overview',
    IP: {
      ADDRESS_DETAILS: addressParam => `/ethernet/l4/ip/show/${addressParam}`
    },
    TOPOLOGY: {
      INDEX: '/ethernet/topology'
    },
    SEGMENTATION: {
      INDEX: '/ethernet/segmentation',
      SEGMENTS: {
        INDEX: '/ethernet/segmentation/segments',
        CREATE: '/ethernet/segmentation/segments/create',
        DETAILS: uuid => `/ethernet/segmentation/segments/show/${uuid}`,
        EDIT: uuid => `/ethernet/segmentation/segments/edit/${uuid}`
      },
      POLICIES: {
        INDEX: '/ethernet/segmentation/policies',
        CREATE: '/ethernet/segmentation/policies/create',
        DETAILS: uuid => `/ethernet/segmentation/policies/show/${uuid}`,
        EDIT: uuid => `/ethernet/segmentation/policies/edit/${uuid}`
      },
      FINDINGS: {
        INDEX: '/ethernet/segmentation/findings',
        DETAILS: uuid => `/ethernet/segmentation/findings/show/${uuid}`
      },
      SETTINGS: '/ethernet/segmentation/settings'
    },
    L4: {
      OVERVIEW: '/ethernet/l4',
      SESSIONS: '/ethernet/l4/sessions',
      SETTINGS: '/ethernet/l4/settings',
      TCP: {
        SESSION_DETAILS: (sessionKey, startTime) => `/ethernet/l4/tcp/${sessionKey}/${startTime}`
      },
      UDP: {
        SESSION_DETAILS: (sessionKey, startTime) => `/ethernet/l4/udp/${sessionKey}/${startTime}`
      }
    },
    VAMPIRES: {
      INDEX: '/ethernet/vampires'
    },
    ASSETS: {
      INDEX: '/ethernet/assets',
      DETAILS: uuid => `/ethernet/assets/${uuid}`,
      EXPORT: uuid => `/ethernet/assets/${uuid}/export`,
      DHCP: {
        INDEX: '/ethernet/assets/dhcp',
        TRANSACTION_DETAILS: transactionId => `/ethernet/assets/dhcp/show/${transactionId}`,
        EXCLUSIONS: {
          INDEX: '/ethernet/assets/dhcp/exclusions',
          CREATE: '/ethernet/assets/dhcp/exclusions/create',
          DETAILS: uuid => `/ethernet/assets/dhcp/exclusions/show/${uuid}`,
          EDIT: uuid => `/ethernet/assets/dhcp/exclusions/show/${uuid}/edit`
        }
      },
      ARP: {
        INDEX: '/ethernet/assets/arp'
      },
      NDP: {
        INDEX: '/ethernet/assets/ndp',
        ROUTER_ADVERTISEMENTS: '/ethernet/assets/ndp/router-advertisements'
      },
      IDENTITY: {
        INDEX: '/ethernet/assets/identity/duplicates',
        TAB: tab => `/ethernet/assets/identity/${tab}`,
        DUPLICATES: '/ethernet/assets/identity/duplicates',
        CHANGES: '/ethernet/assets/identity/changes',
        LINKS: '/ethernet/assets/identity/links',
        DUPLICATE_DETAILS: uuid => `/ethernet/assets/identity/duplicates/show/${uuid}`,
        CHANGE_DETAILS: uuid => `/ethernet/assets/identity/changes/show/${uuid}`,
        LINK_DETAILS: uuid => `/ethernet/assets/identity/links/show/${uuid}`,
        EXCLUSIONS: {
          INDEX: '/ethernet/assets/identity/exclusions',
          CREATE: '/ethernet/assets/identity/exclusions/create',
          DETAILS: uuid => `/ethernet/assets/identity/exclusions/show/${uuid}`,
          EDIT: uuid => `/ethernet/assets/identity/exclusions/show/${uuid}/edit`
        }
      },
      RECOGNITION: {
        DEFINITIONS: '/ethernet/assets/recognition/definitions',
        DEFINITION_DETAILS: id => `/ethernet/assets/recognition/definitions/show/${id}`,
        VAMPIRES: '/ethernet/assets/recognition/vampires',
        EXCLUSIONS: {
          INDEX: '/ethernet/assets/recognition/exclusions',
          CREATE: '/ethernet/assets/recognition/exclusions/create',
          DETAILS: uuid => `/ethernet/assets/recognition/exclusions/show/${uuid}`,
          EDIT: uuid => `/ethernet/assets/recognition/exclusions/show/${uuid}/edit`
        }
      },
      TAGS: {
        INDEX: '/ethernet/assets/tags',
        CREATE: '/ethernet/assets/tags/create',
        EDIT: uuid => `/ethernet/assets/tags/edit/${uuid}`
      },
      SETTINGS: '/ethernet/assets/settings'
    },
    DNS: {
      INDEX: '/ethernet/dns',
      TRANSACTION_LOGS: '/ethernet/dns/logs',
      TUNNELS: {
        INDEX: '/ethernet/dns/tunnels',
        DETAILS: uuid => `/ethernet/dns/tunnels/show/${uuid}`,
        SETTINGS: '/ethernet/dns/tunnels/settings',
        EXCLUSIONS: {
          INDEX: '/ethernet/dns/tunnels/exclusions',
          CREATE: '/ethernet/dns/tunnels/exclusions/create',
          DETAILS: uuid => `/ethernet/dns/tunnels/exclusions/show/${uuid}`,
          EDIT: uuid => `/ethernet/dns/tunnels/exclusions/show/${uuid}/edit`
        }
      }
    },
    TUNNELS: {
      SOCKS: {
        INDEX: '/ethernet/tunnels/socks',
        TUNNEL_DETAILS: sessionId => `/ethernet/tunnels/socks/tunnels/show/${sessionId}`
      },
      VPN: {
        INDEX: '/ethernet/tunnels/vpn',
        TUNNEL_DETAILS: sessionId => `/ethernet/tunnels/vpn/tunnels/show/${sessionId}`,
        SETTINGS: '/ethernet/tunnels/vpn/settings'
      },
      IPV6_TRANSITION: {
        INDEX: '/ethernet/tunnels/ipv6',
        TUNNEL_DETAILS: sessionId => `/ethernet/tunnels/ipv6/tunnels/show/${sessionId}`
      }
    },
    REMOTE: {
      SSH: {
        INDEX: '/ethernet/remoteaccess/ssh',
        SESSION_DETAILS: sessionId => `/ethernet/remoteaccess/ssh/sessions/show/${sessionId}`
      },
      SNMP: {
        INDEX: '/ethernet/remoteaccess/snmp',
        PAIR_DETAILS: pairKey => `/ethernet/remoteaccess/snmp/pairs/show/${pairKey}`
      },
      VNC: {
        INDEX: '/ethernet/remoteaccess/vnc',
        SESSION_DETAILS: sessionId => `/ethernet/remoteaccess/vnc/sessions/show/${sessionId}`
      },
      RDP: {
        INDEX: '/ethernet/remoteaccess/rdp',
        SESSION_DETAILS: sessionId => `/ethernet/remoteaccess/rdp/sessions/show/${sessionId}`
      },
      PROTOCOL: {
        INDEX: protocol => `/ethernet/remoteaccess/${protocol}`,
        SESSION_DETAILS: (protocol, sessionId) => `/ethernet/remoteaccess/${protocol}/sessions/show/${sessionId}`
      }
    },
    TLS: {
      SESSIONS: {
        INDEX: '/ethernet/tls/sessions',
        DETAILS: (sessionKey) => `/ethernet/tls/sessions/show/${sessionKey}`
      },
      CERTIFICATES: {
        INDEX: '/ethernet/tls/certificates',
        DETAILS: (sha256) => `/ethernet/tls/certificates/show/${sha256}`
      }
    },
    STREAMS: {
      RTSP: {
        INDEX: '/ethernet/streams/rtsp',
        DETAILS: (sessionKey) => `/ethernet/streams/rtsp/show/${sessionKey}`
      },
      WEBRTC: {
        INDEX: '/ethernet/streams/webrtc',
        DETAILS: (negotiationKey) => `/ethernet/streams/webrtc/show/${negotiationKey}`
      }
    },
    TIME: {
      NTP: {
        INDEX: '/ethernet/time/ntp',
        TRANSACTION_DETAILS: (transactionId) => `/ethernet/time/ntp/transactions/show/${transactionId}`,
      },
      PTP: {
        INDEX: '/ethernet/time/ptp'
      }
    },
    NAT: {
      TRAVERSAL: {
        STUN_DISCOVERY: {
          INDEX: '/ethernet/nat/traversal/stun/discovery'
        },
        STUN_CONNECTIONS: {
          INDEX: '/ethernet/nat/traversal/stun/connections',
          DETAILS: (negotiationKey) => `/ethernet/nat/traversal/stun/connections/show/${negotiationKey}`
        }
      }
    },
    PORTAL_INTEGRITY: {
      INDEX: '/ethernet/portalintegrity',
      REPORT_DETAILS: (uuid) => `/ethernet/portalintegrity/show/${uuid}`,
      CONTROL_URL_DETAILS: (uuid) => `/ethernet/portalintegrity/controlurls/show/${uuid}`
    },
    MONITORING: {
      MONITORS: {
        INDEX: '/ethernet/monitoring/monitors'
      }
    },
    BEACONS: {
      INDEX: '/ethernet/beacons',
      DETAILS: uuid => `/ethernet/beacons/show/${uuid}`,
      SETTINGS: '/ethernet/beacons/settings',
      EXCLUSIONS: {
        INDEX: '/ethernet/beacons/exclusions',
        CREATE: '/ethernet/beacons/exclusions/create',
        DETAILS: uuid => `/ethernet/beacons/exclusions/show/${uuid}`,
        EDIT: uuid => `/ethernet/beacons/exclusions/show/${uuid}/edit`
      }
    },
    ICMP: {
      OVERVIEW: '/ethernet/icmp',
      REDIRECTS: {
        INDEX: '/ethernet/icmp/redirects',
        DETAILS: uuid => `/ethernet/icmp/redirects/show/${uuid}`
      },
      TRACEROUTES: {
        INDEX: '/ethernet/icmp/traceroutes',
        DETAILS: uuid => `/ethernet/icmp/traceroutes/show/${uuid}`
      },
      UNREACHABLES: '/ethernet/icmp/unreachables',
      UNREACHABLE_HOSTS: '/ethernet/icmp/unreachable-hosts',
      TUNNELS: {
        INDEX: '/ethernet/icmp/tunnels',
        DETAILS: uuid => `/ethernet/icmp/tunnels/show/${uuid}`
      },
      EXCLUSIONS: {
        INDEX: '/ethernet/icmp/exclusions',
        CREATE: '/ethernet/icmp/exclusions/create',
        DETAILS: uuid => `/ethernet/icmp/exclusions/show/${uuid}`,
        EDIT: uuid => `/ethernet/icmp/exclusions/show/${uuid}/edit`
      },
      SETTINGS: '/ethernet/icmp/settings'
    },
    SPOOFING: {
      ARP: {
        INDEX: '/ethernet/spoofing/arp',
        DETAILS: uuid => `/ethernet/spoofing/arp/show/${uuid}`
      },
      DHCP: {
        INDEX: '/ethernet/spoofing/dhcp',
        DETAILS: uuid => `/ethernet/spoofing/dhcp/show/${uuid}`
      },
      NAME_RESOLUTION: {
        INDEX: '/ethernet/spoofing/nameres',
        DETAILS: uuid => `/ethernet/spoofing/nameres/show/${uuid}`
      },
      DNS: {
        INDEX: '/ethernet/spoofing/dns',
        DETAILS: uuid => `/ethernet/spoofing/dns/show/${uuid}`
      },
      SETTINGS: '/ethernet/spoofing/settings',
      EXCLUSIONS: {
        INDEX: '/ethernet/spoofing/exclusions',
        CREATE: '/ethernet/spoofing/exclusions/create',
        DETAILS: uuid => `/ethernet/spoofing/exclusions/show/${uuid}`,
        EDIT: uuid => `/ethernet/spoofing/exclusions/show/${uuid}/edit`
      }
    },
    RECON: {
      FINGERPRINTING: {
        INDEX: '/ethernet/recon/fingerprinting',
        DETAILS: uuid => `/ethernet/recon/fingerprinting/show/${uuid}`
      },
      HOSTS: {
        INDEX: '/ethernet/recon/hosts',
        DETAILS: address => `/ethernet/recon/hosts/show/${address}`
      },
      SCANS: {
        INDEX: '/ethernet/recon/scans',
        DETAILS: uuid => `/ethernet/recon/scans/show/${uuid}`,
        SETTINGS: '/ethernet/recon/scans/settings',
        EXCLUSIONS: {
          INDEX: '/ethernet/recon/scans/exclusions',
          CREATE: '/ethernet/recon/scans/exclusions/create',
          DETAILS: uuid => `/ethernet/recon/scans/exclusions/show/${uuid}`,
          EDIT: uuid => `/ethernet/recon/scans/exclusions/show/${uuid}/edit`
        }
      }
    }
  },
  DOT11: {
    OVERVIEW: '/dot11/overview',
    MONITORING: {
      INDEX: '/dot11/monitoring',
      CREATE: '/dot11/monitoring/ssids/create',
      SSID_DETAILS: (uuid) => `/dot11/monitoring/ssids/show/${uuid}`,
      CONFIGURATION_IMPORT: (uuid) => `/dot11/monitoring/ssids/show/${uuid}/configuration/import`,
      SIMILAR_SSID_CONFIGURATION: (uuid) => `/dot11/monitoring/ssids/show/${uuid}/configuration/similarssids`,
      CHANNEL_SWITCH_CONFIGURATION: (uuid) => `/dot11/monitoring/ssids/show/${uuid}/configuration/channelswitches`,
      SIGNAL_TRACK_CONFIGURATION: (uuid) => `/dot11/monitoring/ssids/show/${uuid}/configuration/signaltracks`,
      RESTRICTED_SUBSTRINGS_CONFIGURATION: (uuid) => `/dot11/monitoring/ssids/show/${uuid}/configuration/restrictedsubstrings`,
      CLIENTS_CONFIGURATION: (uuid) => `/dot11/monitoring/ssids/show/${uuid}/configuration/clients`,
      DISCO: {
        CONFIGURATION: (uuid) => `/dot11/monitoring/ssids/show/${uuid}/disco/configuration`,
      },
      PROBE_REQUESTS: {
        INDEX: "/dot11/monitoring/proberequests",
        CREATE: "/dot11/monitoring/proberequests/create",
        EDIT: (id) => `/dot11/monitoring/proberequests/edit/${id}`
      },
      SSIDS: {
        INDEX: "/dot11/monitoring/ssids",
        HIDDEN_ACCESS_POINTS: "/dot11/monitoring/ssids#hidden-access-points"
      },
      MONITORS: {
        INDEX: "/dot11/monitoring/monitors"
      }
    },
    NETWORKS: {
      BSSIDS: {
        INDEX: "/dot11/bssids",
        DETAILS: (bssid) => `/dot11/bssids/show/${bssid}`,
        TIMELIME: (bssid) => `/dot11/bssids/show/${bssid}/timeline`,
        ANOMALIES: {
          INDEX: '/dot11/bssids/anomalies',
          DETAILS: (uuid) => `/dot11/bssids/anomalies/show/${uuid}`
        },
        DEVICE_DEFINITIONS: {
          INDEX: '/dot11/bssids/devicedefinitions',
          DETAILS: (id) => `/dot11/bssids/devicedefinitions/show/${encodeURIComponent(id)}`,
          EXCLUSIONS: {
            CREATE: '/dot11/bssids/settings/devicedefinitions/exclusions/create',
            DETAILS: (uuid) => `/dot11/bssids/settings/devicedefinitions/exclusions/show/${uuid}`,
            EDIT: (uuid) => `/dot11/bssids/settings/devicedefinitions/exclusions/edit/${uuid}`
          }
        },
        SETTINGS: '/dot11/bssids/settings',
        EXCLUSIONS: {
          CREATE: '/dot11/bssids/settings/exclusions/create',
          DETAILS: (uuid) => `/dot11/bssids/settings/exclusions/show/${uuid}`,
          EDIT: (uuid) => `/dot11/bssids/settings/exclusions/edit/${uuid}`
        }
      },
      SSIDS: {
        DETAILS: (bssid, ssid, frequency) => `/dot11/bssids/show/${bssid}/ssids/show/${ssid}/frequencies/show/${frequency}`,
        TIMELINE: (bssid, ssid, frequency) => `/dot11/bssids/show/${bssid}/ssids/show/${ssid}/frequencies/show/${frequency}/timeline`,
      }
    },
    CLIENTS: {
      CONNECTED: '/dot11/clients/connected',
      DISCONNECTED: '/dot11/clients/disconnected',
      DETAILS: (mac) => `/dot11/clients/show/${mac}`
    },
    DISCO: {
      INDEX: '/dot11/disco',
      ANOMALIES: {
        INDEX: '/dot11/disco/anomalies',
        DETAILS: (uuid) => `/dot11/disco/anomalies/show/${uuid}`
      },
      SIGNAL: '/dot11/disco/signal',
      SETTINGS: '/dot11/disco/settings'
    },
    BANDITS: {
      INDEX: "/dot11/bandits",
      DETECTION_DETAILS: (uuid) => `/dot11/bandits/detections/show/${uuid}`,
      DEFINITIONS: "/dot11/bandits/definitions",
      CONNECT_DETAILS: (id) => `/dot11/bandits/definitions/connect/show/${encodeURIComponent(id)}`,
      CREATE: "/dot11/bandits/definitions/custom/create",
      CUSTOM_DETAILS: (id) => `/dot11/bandits/definitions/custom/show/${id}`,
      EDIT: (id) => `/dot11/bandits/definitions/custom/show/${id}/edit`,
      SETTINGS: "/dot11/bandits/settings",
      EXCLUSIONS: {
        INDEX: "/dot11/bandits/exclusions",
        CREATE: "/dot11/bandits/exclusions/create",
        DETAILS: (uuid) => `/dot11/bandits/exclusions/show/${uuid}`,
        EDIT: (uuid) => `/dot11/bandits/exclusions/show/${uuid}/edit`
      }
    },
    CHANNEL_SWITCHES: {
      INDEX: '/dot11/channelswitches',
      ANOMALIES: {
        INDEX: '/dot11/channelswitches/anomalies',
        DETAILS: (id) => `/dot11/channelswitches/anomalies/show/${id}`
      },
      SIGNAL: '/dot11/channelswitches/signal',
      SETTINGS: '/dot11/channelswitches/settings'
    }
  },
  BLUETOOTH: {
    OVERVIEW: '/bluetooth/overview',
    DEVICES: {
      INDEX: '/bluetooth/devices',
      DETAILS: (mac) => `/bluetooth/devices/show/${mac}`
    },
    MONITORING: {
      MONITORS: {
        INDEX: "/bluetooth/monitoring/monitors"
      }
    }
  },
  UAV: {
    INDEX: '/uavs/all',
    DETAILS: (identifier) => `/uavs/all/show/${identifier}`,
    MONITORING: {
      INDEX: '/uavs/monitoring'
    },
    TYPES: {
      INDEX: '/uavs/types',
      CREATE: "/uavs/types/create",
      EDIT: (uuid) => `/uavs/types/show/${uuid}/edit`,
    }
  },
  CONTEXT: {
    MAC_ADDRESSES: {
      INDEX: '/context/macs',
      SHOW: (uuid) => `/context/macs/show/${uuid}`,
      EDIT: (uuid) => `/context/macs/show/${uuid}/edit`,
      CREATE: '/context/macs/create'
    },
    NETWORKS: {
      INDEX: '/context/networks',
      CREATE: '/context/networks/create',
      SHOW: (uuid) => `/context/networks/show/${uuid}`,
      EDIT: (uuid) => `/context/networks/show/${uuid}/edit`,
    }
  },
  NOT_FOUND: '/notfound',
  ALERTS: {
    INDEX: '/alerts/overview',
    DETAILS: (uuid) => `/alerts/show/${uuid}`,
    SUBSCRIPTIONS: {
      INDEX: '/alerts/subscriptions',
      DETAILS: (detectionName) => `/alerts/subscriptions/types/show/${detectionName}`
    },
    MONITORS: {
      DETAILS: (id) => `/alerts/monitors/show/${id}`,
      EDIT: (id) => `/alerts/monitors/edit/${id}`,
      CONNECT: {
        DETAILS: (id) => `/alerts/monitors/connect/show/${encodeURIComponent(id)}`
      },
      EXCLUSIONS: {
        CREATE: (monitorId) => `/alerts/monitors/show/${monitorId}/exclusions/create`,
        DETAILS: (monitorId, uuid) => `/alerts/monitors/show/${monitorId}/exclusions/show/${uuid}`,
        EDIT: (monitorId, uuid) => `/alerts/monitors/show/${monitorId}/exclusions/edit/${uuid}`
      }
    }
  }
}

export default ApiRoutes
