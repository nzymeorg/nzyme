use std::collections::HashSet;
use std::io::{self, IoSliceMut};
use std::net::{IpAddr, SocketAddr, UdpSocket};
use std::os::fd::{AsFd, AsRawFd};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use anyhow::{bail, Result};
use chrono::Utc;
use cidr::IpCidr;
use log::{debug, error, info, warn};
use nix::cmsg_space;
use nix::errno::Errno;
use nix::sys::socket::{recvmsg, setsockopt, getsockopt, sockopt, ControlMessageOwned, MsgFlags, SockaddrStorage};

use crate::messagebus::bus::Bus;
use crate::metrics::Metrics;
use crate::wired::packets::EthernetData;
use crate::wired::encapsulated::{is_captured_frame, Decapsulated, Encapsulation};

const MAX_DATAGRAM_SIZE: usize = 65_535;
const MAX_REPORTED_UNKNOWN_SENDERS: usize = 32;

pub struct Capture {
    pub metrics: Arc<Mutex<Metrics>>,
    pub bus: Arc<Bus>,
    pub buffer_size: i32,
    pub encapsulation: Encapsulation,
    pub listen: SocketAddr,
    pub senders: Vec<IpCidr>
}

impl Capture {

    #[allow(clippy::cast_possible_truncation)]
    pub fn run(&mut self, name: &str) {
        info!("Starting {} capture [{}] on [{}].", self.encapsulation, name, self.listen);

        let mut listener = match Listener::bind(self.listen, self.buffer_size) {
            Ok(listener) => listener,
            Err(e) => {
                error!("Could not start {} capture [{}] on [{}]: {}", self.encapsulation, name, self.listen, e);
                return;
            }
        };

        if listener.buffer_size < self.buffer_size as usize {
            warn!("The kernel limits the receive buffer of {} capture [{}] to <{}> bytes, not the configured \
                <{}> bytes. Raise net.core.rmem_max if this capture drops packets.",
                self.encapsulation, name, listener.buffer_size, self.buffer_size);
        }

        match self.metrics.lock() {
            Ok(mut metrics) => metrics.start_capture_drop_counters_from_zero(name),
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }

        let mut buffer = vec![0u8; MAX_DATAGRAM_SIZE];
        let mut reported_unknown_senders: HashSet<IpAddr> = HashSet::new();

        loop {
            let received = match listener.receive(&mut buffer) {
                Ok(received) => received,
                Err(e) => {
                    error!("{} capture [{}] failed: {}", self.encapsulation, name, e);
                    return;
                }
            };

            let frame = received.and_then(|(length, sender)| {
                frame_of(self.encapsulation, &self.senders, name, &buffer[..length], sender,
                    &mut reported_unknown_senders)
            });

            // Also without a frame: a mirror can be silent for a while, and the capture is running all the same.
            match self.metrics.lock() {
                Ok(mut metrics) => {
                    if let Some(frame) = frame {
                        metrics.increment_processed_bytes_total(frame.len() as u32);
                    }

                    metrics.update_capture(name, true, Some(listener.dropped), None, frame.is_some());
                },
                Err(e) => error!("Could not acquire metrics mutex: {}", e)
            }

            if let Some(frame) = frame {
                let len = frame.len();
                let data = EthernetData {
                    data: frame.to_vec(),
                    timestamp: Utc::now()
                };

                match self.bus.ethernet_broker.sender.lock() {
                    Ok(mut sender) => { sender.send_packet(Arc::new(data), len as u32) },
                    Err(e) => error!("Could not acquire ethernet broker channel mutex: {}", e)
                }
            }
        }
    }

}

fn frame_of<'a>(encapsulation: Encapsulation,
                senders: &[IpCidr],
                name: &str,
                datagram: &'a [u8],
                sender: Option<IpAddr>,
                reported_unknown_senders: &mut HashSet<IpAddr>) -> Option<&'a [u8]> {
    if !sender.is_some_and(|sender| senders.iter().any(|allowed| allowed.contains(&sender))) {
        if let Some(sender) = sender {
            if reported_unknown_senders.len() < MAX_REPORTED_UNKNOWN_SENDERS
                    && reported_unknown_senders.insert(sender) {
                warn!("{} capture [{}] ignores packets of [{}], which is not one of its configured senders.",
                    encapsulation, name, sender);

                if reported_unknown_senders.len() == MAX_REPORTED_UNKNOWN_SENDERS {
                    warn!("{} capture [{}] does not report any further senders it ignores.", encapsulation, name);
                }
            }
        }

        return None;
    }

    match encapsulation.decapsulate(datagram) {
        Ok(Decapsulated::EthernetFrame(frame)) => {
            if is_captured_frame(frame) {
                Some(frame)
            } else {
                None
            }
        },
        Ok(Decapsulated::Other) => None,
        Err(e) => {
            debug!("Could not parse {} packet on capture [{}]: {}", encapsulation, name, e);
            None
        }
    }
}

struct Listener {
    socket: UdpSocket,
    control: Vec<u8>,

    // Size of the receive buffer as the kernel set it.
    buffer_size: usize,

    // Datagrams the kernel could not queue because the receive buffer was full, since the socket was opened.
    dropped: u32
}

impl Listener {

    fn bind(address: SocketAddr, buffer_size: i32) -> Result<Self> {
        let socket = match UdpSocket::bind(address) {
            Ok(socket) => socket,
            Err(e) => bail!("Could not bind: {}", e)
        };

        // Lets the capture report as running while nothing is sent to it.
        if let Err(e) = socket.set_read_timeout(Some(Duration::from_secs(1))) {
            bail!("Could not set read timeout: {}", e);
        }

        /*
         * A mirror arrives in bursts, and what does not fit into the receive buffer is lost. The kernel caps the
         * buffer at net.core.rmem_max unless the tap is allowed to force it, which it often is not in a container.
         */
        let buffer_size = buffer_size.max(0) as usize;
        if setsockopt(&socket.as_fd(), sockopt::RcvBufForce, &buffer_size).is_err() {
            if let Err(e) = setsockopt(&socket.as_fd(), sockopt::RcvBuf, &buffer_size) {
                bail!("Could not set receive buffer size: {}", e);
            }
        }

        // The kernel reports twice the size it was asked for, to account for its own bookkeeping.
        let buffer_size = match getsockopt(&socket.as_fd(), sockopt::RcvBuf) {
            Ok(size) => size / 2,
            Err(e) => bail!("Could not read receive buffer size: {}", e)
        };

        if let Err(e) = setsockopt(&socket.as_fd(), sockopt::RxqOvfl, &1) {
            bail!("Could not enable drop counter: {}", e);
        }

        Ok(Self { socket, control: cmsg_space!(u32), buffer_size, dropped: 0 })
    }

    // The length of a received datagram and who sent it. Nothing when no datagram arrived within the read timeout.
    fn receive(&mut self, buffer: &mut [u8]) -> io::Result<Option<(usize, Option<IpAddr>)>> {
        let mut iov = [IoSliceMut::new(buffer)];

        let message = match recvmsg::<SockaddrStorage>(
            self.socket.as_raw_fd(), &mut iov, Some(&mut self.control), MsgFlags::empty()
        ) {
            Ok(message) => message,
            Err(Errno::EAGAIN | Errno::EINTR) => return Ok(None),
            Err(e) => return Err(io::Error::from(e))
        };

        if let Ok(control_messages) = message.cmsgs() {
            for control_message in control_messages {
                if let ControlMessageOwned::RxqOvfl(dropped) = control_message {
                    self.dropped = dropped;
                }
            }
        }

        let sender = message.address.as_ref().and_then(|address| {
            if let Some(v4) = address.as_sockaddr_in() {
                Some(IpAddr::V4(v4.ip()))
            } else {
                // A socket for both address families reports IPv4 senders as mapped IPv6 addresses.
                address.as_sockaddr_in6().map(|v6| IpAddr::V6(v6.ip()).to_canonical())
            }
        });

        Ok(Some((message.bytes, sender)))
    }

}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::wired::encapsulated::{parse_senders, MAX_FRAME_LENGTH};
    use crate::wired::encapsulated::test_frames::{frame, wrap};

    fn listener() -> (Listener, SocketAddr) {
        let listener = Listener::bind("127.0.0.1:0".parse().unwrap(), 2 * 1024 * 1024).unwrap();
        let address = listener.socket.local_addr().unwrap();

        (listener, address)
    }

    #[test]
    fn receives_a_datagram_and_its_sender() {
        let (mut listener, address) = listener();
        let sender = UdpSocket::bind("127.0.0.1:0").unwrap();
        sender.send_to(&[1, 0, 0, 1, 1, 0xAA, 0xBB], address).unwrap();

        let mut buffer = vec![0u8; MAX_DATAGRAM_SIZE];
        let (length, from) = listener.receive(&mut buffer).unwrap().unwrap();

        assert_eq!(&buffer[..length], &[1, 0, 0, 1, 1, 0xAA, 0xBB]);
        assert_eq!(from, Some("127.0.0.1".parse().unwrap()));
        assert_eq!(listener.dropped, 0);
    }

    #[test]
    fn receives_nothing_within_the_timeout() {
        let (mut listener, _) = listener();
        let mut buffer = vec![0u8; MAX_DATAGRAM_SIZE];

        assert!(listener.receive(&mut buffer).unwrap().is_none());
    }

    fn senders(senders: &[&str]) -> Vec<IpCidr> {
        parse_senders(&senders.iter().map(|sender| (*sender).to_string()).collect::<Vec<String>>()).unwrap()
    }

    #[test]
    fn frames_are_only_taken_from_configured_senders() {
        let frame = frame([0x08, 0x06]);
        let datagram = wrap(&[0x08, 0, 0, 0, 0, 0, 1, 0], &frame);
        let allowed = senders(&["10.0.1.0/24", "192.168.0.1", "2001:db8::/64"]);
        let mut reported = HashSet::new();

        let mut from = |sender: Option<&str>| {
            frame_of(Encapsulation::Vxlan, &allowed, "test", &datagram, sender.map(|s| s.parse().unwrap()),
                &mut reported).is_some()
        };

        assert!(from(Some("10.0.1.77")));
        assert!(from(Some("192.168.0.1")));
        assert!(from(Some("2001:db8::9")));

        assert!(!from(Some("10.0.2.1")));
        assert!(!from(Some("192.168.0.2")));
        assert!(!from(Some("2001:db9::9")));
        assert!(!from(None));
    }

    #[test]
    fn frames_have_to_parse_and_pass_the_capture_filter() {
        let allowed = senders(&["10.0.1.1"]);
        let sender = Some("10.0.1.1".parse().unwrap());
        let mut reported = HashSet::new();

        let mut taken = |encapsulation: Encapsulation, datagram: &[u8]| {
            frame_of(encapsulation, &allowed, "test", datagram, sender, &mut reported).map(<[u8]>::to_vec)
        };

        let arp = frame([0x08, 0x06]);
        assert_eq!(taken(Encapsulation::Tzsp, &wrap(&[1, 0, 0, 1, 1], &arp)), Some(arp.clone()));
        assert_eq!(taken(Encapsulation::Vxlan, &wrap(&[0x08, 0, 0, 0, 0, 0, 1, 0], &arp)), Some(arp.clone()));

        // The other format on each of them.
        assert_eq!(taken(Encapsulation::Vxlan, &wrap(&[1, 0, 0, 1, 1], &arp)), None);
        assert_eq!(taken(Encapsulation::Tzsp, &wrap(&[0x08, 0, 0, 0, 0, 0, 1, 0], &arp)), None);

        // LLDP, a keepalive, a header without a frame.
        assert_eq!(taken(Encapsulation::Tzsp, &wrap(&[1, 0, 0, 1, 1], &frame([0x88, 0xCC]))), None);
        assert_eq!(taken(Encapsulation::Tzsp, &[1, 4, 0, 1, 1]), None);
        assert_eq!(taken(Encapsulation::Vxlan, &[0x08, 0, 0, 0, 0, 0, 1, 0]), None);

        let mut large = frame([0x08, 0x00]);
        large.resize(MAX_FRAME_LENGTH + 1, 0);
        assert_eq!(taken(Encapsulation::Vxlan, &wrap(&[0x08, 0, 0, 0, 0, 0, 1, 0], &large)), None);
    }

    #[test]
    fn ignored_senders_are_remembered_up_to_a_limit() {
        let allowed = senders(&["10.0.1.1"]);
        let mut reported = HashSet::new();

        for i in 0..1000u32 {
            let sender = IpAddr::V4(std::net::Ipv4Addr::from(0xC0A8_0000 + i));
            assert!(frame_of(Encapsulation::Tzsp, &allowed, "test", &[1, 4, 0, 1, 1], Some(sender), &mut reported)
                .is_none());
        }

        assert_eq!(reported.len(), MAX_REPORTED_UNKNOWN_SENDERS);
    }

    #[test]
    fn mapped_ipv4_senders_are_ipv4_addresses() {
        let mut listener = match Listener::bind("[::]:0".parse().unwrap(), 2 * 1024 * 1024) {
            Ok(listener) => listener,
            Err(_) => return // No IPv6 on this host.
        };
        let port = listener.socket.local_addr().unwrap().port();

        let sender = UdpSocket::bind("127.0.0.1:0").unwrap();
        if sender.send_to(&[1, 4, 0, 1, 1], ("127.0.0.1", port)).is_err() {
            return;
        }

        let mut buffer = vec![0u8; MAX_DATAGRAM_SIZE];
        match listener.receive(&mut buffer).unwrap() {
            Some((_, from)) => assert_eq!(from, Some("127.0.0.1".parse().unwrap())),
            None => {} // The host does not deliver IPv4 to sockets of both address families.
        }
    }

    #[test]
    fn counts_datagrams_that_did_not_fit_the_receive_buffer() {
        let mut listener = Listener::bind("127.0.0.1:0".parse().unwrap(), 4096).unwrap();
        let address = listener.socket.local_addr().unwrap();
        let sender = UdpSocket::bind("127.0.0.1:0").unwrap();

        let datagram = vec![0u8; 1400];
        for _ in 0..2000 {
            sender.send_to(&datagram, address).unwrap();
        }

        // The counter arrives with the datagrams that were queued after the drops.
        let mut buffer = vec![0u8; MAX_DATAGRAM_SIZE];
        while listener.receive(&mut buffer).unwrap().is_some() {}
        sender.send_to(&datagram, address).unwrap();
        listener.receive(&mut buffer).unwrap();

        assert!(listener.dropped > 0);
    }
}
