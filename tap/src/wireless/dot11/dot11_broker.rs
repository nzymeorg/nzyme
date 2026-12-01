use std::{panic::catch_unwind, sync::{Arc, Mutex}, thread};

use log::{error, info, trace};

use crate::{messagebus::bus::Bus, metrics::Metrics, to_pipeline};
use crate::messagebus::channel_names::Dot11ChannelName;
use crate::protocols::parsers::dot11::dot11_header_parser;
use crate::wireless::dot11::assigned_frequencies::{rejected_frames_gauge_name, AssignedFrequencies};
use crate::wireless::dot11::frames::{Dot11CaptureSource, Dot11Frame, Dot11RawFrame, FrameType, FrameTypeInformation, RadiotapHeader, RadiotapHeaderFlags, RadiotapHeaderPresentFlags};

pub struct Dot11Broker {
    num_threads: usize,
    bus: Arc<Bus>,
    assigned_frequencies: Arc<AssignedFrequencies>,
    metrics: Arc<Mutex<Metrics>>
}

impl Dot11Broker {

    pub fn new(bus: Arc<Bus>,
               num_threads: usize,
               assigned_frequencies: Arc<AssignedFrequencies>,
               metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            num_threads,
            bus,
            assigned_frequencies,
            metrics
        }
    }

    pub fn run(&mut self) {
        for num in 0..self.num_threads {
            info!("Installing WiFi broker thread <{}>.", num);
           
            let receiver = self.bus.dot11_broker.receiver.clone();
            let bus = self.bus.clone();
            let assigned_frequencies = self.assigned_frequencies.clone();
            let metrics = self.metrics.clone();
            thread::spawn(move || {
                for frame in receiver.iter() {
                    let handler_result = catch_unwind(|| {
                        Self::handle(&frame, &bus, &assigned_frequencies, &metrics)
                    });

                    if handler_result.is_err() {
                        error!("Unexpected error in frame handling. Skipping.");
                    }
                }
            });
        }
    }

    fn reject_frequency(data: &Dot11RawFrame,
                        frame: &Dot11Frame,
                        assigned_frequencies: &AssignedFrequencies) -> Option<u64> {
        match (&data.capture_source, frame.header.frequency) {
            (Dot11CaptureSource::Acquisition, Some(frequency)) =>
                assigned_frequencies.reject(&data.interface_name, frequency),
            _ => None
        }
    }

    #[allow(unused_assignments)] // for the last cursor assignment, which is good to avoid bugs when extending.
    fn handle(data: &Arc<Dot11RawFrame>,
              bus: &Arc<Bus>,
              assigned_frequencies: &Arc<AssignedFrequencies>,
              metrics: &Arc<Mutex<Metrics>>) {
        let (dot11_frame, payload_len) = match dot11_header_parser::parse(data) {
            Ok((dot11_header, payload_len)) => (dot11_header, payload_len),
            Err(e) => {
                trace!("{}", e);
                return;
            }
        };

        if let Some(rejected_frames) = Self::reject_frequency(data, &dot11_frame, assigned_frequencies) {
            trace!("Filtering out frame on frequency <{:?}> that is not assigned to [{}].",
                dot11_frame.header.frequency, data.interface_name);

            match metrics.lock() {
                Ok(mut metrics) => metrics.set_gauge(
                    &rejected_frames_gauge_name(&data.interface_name), rejected_frames as i128
                ),
                Err(e) => error!("Could not acquire metrics mutex: {}", e)
            }

            return;
        }
        
        // Send to processor pipeline.
        to_pipeline!(
            Dot11ChannelName::Dot11FramesPipeline,
            bus.dot11_frames_pipeline.sender,
            Arc::new(dot11_frame),
            payload_len
        );
    }
}

#[cfg(test)]
mod tests {
    use std::collections::HashMap;
    use std::time::Instant;

    use super::*;
    use crate::wireless::dot11::supported_frequency::{SupportedChannelWidth, SupportedFrequency};

    fn beacon(interface_name: &str, capture_source: Dot11CaptureSource, frequency: u16) -> Arc<Dot11RawFrame> {
        // Radiotap with flags, rate, channel and signal.
        let mut data = vec![0x00, 0x00, 0x0f, 0x00, 0x2e, 0x00, 0x00, 0x00, 0x00, 0x02];
        data.extend(frequency.to_le_bytes());
        data.extend([0x00, 0x00, 0xd0]);
        data.extend([0x80, 0x00, 0x00, 0x00]);
        data.extend([0xff; 6]);
        data.extend([0x02, 0x11, 0x22, 0x33, 0x44, 0x55]);
        data.extend([0x02, 0x11, 0x22, 0x33, 0x44, 0x55]);
        data.extend([0x10, 0x00]);
        data.extend([0; 12]);

        Arc::new(Dot11RawFrame { interface_name: interface_name.to_string(), capture_source, data, captured_at: Instant::now() })
    }

    fn assigned() -> AssignedFrequencies {
        let mut assignments = HashMap::new();
        assignments.insert("wlan5g".to_string(), [5180u32, 5745].iter().map(|&frequency| {
            SupportedFrequency { frequency, channel_widths: vec![SupportedChannelWidth::Mhz20] }
        }).collect());

        let assigned = AssignedFrequencies::new();
        assigned.assign(&assignments);
        assigned
    }

    fn rejected(raw: &Arc<Dot11RawFrame>, assigned: &AssignedFrequencies) -> Option<u64> {
        let (frame, _) = dot11_header_parser::parse(raw).unwrap();
        Dot11Broker::reject_frequency(raw, &frame, assigned)
    }

    #[test]
    fn keeps_frames_on_assigned_frequencies() {
        let assigned = assigned();

        assert_eq!(rejected(&beacon("wlan5g", Dot11CaptureSource::Acquisition, 5745), &assigned), None);
        assert_eq!(rejected(&beacon("wlan5g", Dot11CaptureSource::Acquisition, 5180), &assigned), None);
    }

    #[test]
    fn rejects_frames_on_the_default_channel_of_another_band() {
        let assigned = assigned();

        assert_eq!(rejected(&beacon("wlan5g", Dot11CaptureSource::Acquisition, 2412), &assigned), Some(1));
        assert_eq!(rejected(&beacon("wlan5g", Dot11CaptureSource::Acquisition, 2412), &assigned), Some(2));
    }

    #[test]
    fn keeps_frames_of_engagements_and_other_interfaces() {
        let assigned = assigned();

        assert_eq!(rejected(&beacon("wlan5g", Dot11CaptureSource::Engagement, 2412), &assigned), None);
        assert_eq!(rejected(&beacon("wlan2g", Dot11CaptureSource::Acquisition, 2412), &assigned), None);
        assert_eq!(rejected(&beacon("sona-0613471EC7C40324", Dot11CaptureSource::Acquisition, 2412), &assigned), None);
    }

}
