use std::time::Duration;

use anyhow::Error;
use reqwest::blocking::Client;
use reqwest::header::{HeaderMap, AUTHORIZATION, CONTENT_ENCODING, CONTENT_TYPE, RETRY_AFTER};
use reqwest::Url;

use crate::configuration::Configuration;
use crate::link::leaderlink::Leaderlink;
use crate::link::report_queue::core::{Outcome, Outgoing};

pub const REPORT_ID_HEADER: &str = "X-Nzyme-Report-Id";
pub const REPORT_GENERATED_AT_HEADER: &str = "X-Nzyme-Report-Generated-At";
pub const REPORT_AGE_HEADER: &str = "X-Nzyme-Report-Age";

/// On every answer of a node. What a captive portal, a proxy or a load balancer answers in its place must not pass
/// for the leader having taken, refused or deleted anything.
pub const NODE_HEADER: &str = "X-Nzyme-Node";

// The leader stores a report before it answers. A large backlog report can take a while under load.
const TIMEOUT: Duration = Duration::from_secs(60);
const CONNECT_TIMEOUT: Duration = Duration::from_secs(10);

pub struct SendResult {
    pub outcome: Outcome,
    pub status: Option<u16>,
    pub error: Option<String>,
}

pub trait Transport: Send + Sync {
    fn send(&self, report: &Outgoing) -> SendResult;
}

pub struct HttpTransport {
    client: Client,
    uri: Url,
}

impl HttpTransport {
    pub fn new(configuration: &Configuration) -> Result<Self, Error> {
        let uri = Url::parse(&configuration.general.leader_uri)?;

        let mut headers = HeaderMap::new();
        headers.insert(AUTHORIZATION, format!("Bearer {}", configuration.general.leader_secret).parse()?);

        let client = Client::builder()
            .timeout(TIMEOUT)
            .connect_timeout(CONNECT_TIMEOUT)
            .user_agent("nzyme-tap")
            .default_headers(headers)
            .gzip(true)
            // A redirect leads away from the leader, and following one turns the report into a GET.
            .redirect(reqwest::redirect::Policy::none())
            .danger_accept_invalid_certs(configuration.general.accept_insecure_certs)
            .build()?;

        Ok(Self { client, uri })
    }
}

impl Transport for HttpTransport {
    fn send(&self, report: &Outgoing) -> SendResult {
        let mut uri = self.uri.clone();
        uri.set_path(&format!("/api/taps/tables/{}", report.path));

        let result = self.client
            .post(uri)
            .header(CONTENT_TYPE, "application/json")
            .header(CONTENT_ENCODING, "gzip")
            .header(REPORT_ID_HEADER, uuid::Uuid::from_bytes(report.id).to_string())
            .header(REPORT_GENERATED_AT_HEADER, report.generated_at_ms.to_string())
            .header(REPORT_AGE_HEADER, report.age_ms.max(0).to_string())
            .body(report.gzip_body.as_ref().clone())
            .send();

        match result {
            Ok(response) => {
                let status = response.status().as_u16();
                let retry_after_ms = response.headers().get(RETRY_AFTER)
                    .and_then(|value| value.to_str().ok())
                    .and_then(|value| value.trim().parse::<u64>().ok())
                    .map(|seconds| seconds.saturating_mul(1000));

                if !response.headers().contains_key(NODE_HEADER) {
                    return SendResult {
                        outcome: Outcome::Unavailable { retry_after_ms: None },
                        status: Some(status),
                        error: Some(format!("HTTP {} came from something else than a Nzyme node of this version: a \
                            proxy or a captive portal between the tap and [{}], or a node that is older than this tap",
                            status, self.uri.host_str().unwrap_or("the leader")))
                    };
                }

                SendResult { outcome: classify(status, retry_after_ms), status: Some(status), error: None }
            },
            Err(e) => SendResult {
                outcome: Outcome::Unavailable { retry_after_ms: None },
                status: e.status().map(|status| status.as_u16()),
                error: Some(Leaderlink::explain_http_error(&e))
            }
        }
    }
}

pub fn classify(status: u16, retry_after_ms: Option<u64>) -> Outcome {
    match status {
        200..=299 => Outcome::Delivered,
        // The subsystem of this report is disabled on the leader. It does not want the data.
        403 => Outcome::Delivered,
        401 => Outcome::Unauthorized,
        410 => Outcome::Gone,
        408 | 425 | 429 => Outcome::Unavailable { retry_after_ms },
        400..=499 => Outcome::Rejected { status },
        500 => Outcome::ServerError,
        _ => Outcome::Unavailable { retry_after_ms },
    }
}
