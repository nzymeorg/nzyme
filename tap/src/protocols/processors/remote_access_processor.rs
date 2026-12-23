use std::sync::{Arc, Mutex};
use log::error;
use crate::wired::packets::RemoteAccessObservation;
use crate::state::tables::rdp_table::RdpTable;
use crate::state::tables::remote_access_table::RemoteAccessTable;
use crate::state::tables::ssh_table::SshTable;
use crate::state::tables::vnc_table::VncTable;

pub struct RemoteAccessProcessor {
    ssh: Arc<Mutex<SshTable>>,
    vnc: Arc<Mutex<VncTable>>,
    rdp: Arc<Mutex<RdpTable>>,
    sessions: Arc<Mutex<RemoteAccessTable>>
}

impl RemoteAccessProcessor {

    pub fn new(ssh: Arc<Mutex<SshTable>>,
               vnc: Arc<Mutex<VncTable>>,
               rdp: Arc<Mutex<RdpTable>>,
               sessions: Arc<Mutex<RemoteAccessTable>>) -> Self {
        Self { ssh, vnc, rdp, sessions }
    }

    pub fn process(&mut self, observation: Arc<RemoteAccessObservation>) {
        match &*observation {
            RemoteAccessObservation::Ssh(session) => match self.ssh.lock() {
                Ok(table) => table.register_session(session),
                Err(e) => error!("Could not acquire SSH session table mutex: {}", e)
            },
            RemoteAccessObservation::Vnc(session) => match self.vnc.lock() {
                Ok(table) => table.register_session(session),
                Err(e) => error!("Could not acquire VNC session table mutex: {}", e)
            },
            RemoteAccessObservation::Rdp(session) => match self.rdp.lock() {
                Ok(table) => table.register_session(session),
                Err(e) => error!("Could not acquire RDP session table mutex: {}", e)
            },
            RemoteAccessObservation::RdpUdpTransports(transports) => match self.rdp.lock() {
                Ok(table) => table.register_udp_transports(transports),
                Err(e) => error!("Could not acquire RDP session table mutex: {}", e)
            },
            RemoteAccessObservation::Session(session) => match self.sessions.lock() {
                Ok(table) => table.register_session(session),
                Err(e) => error!("Could not acquire remote access session table mutex: {}", e)
            }
        }
    }

}
