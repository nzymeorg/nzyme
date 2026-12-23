use crate::helpers::encoding::to_hex;
use crate::protocols::detection::taggers::remote_access::text;

const SEQUENCE: u8 = 0x30;
const INTEGER: u8 = 0x02;
const OCTET_STRING: u8 = 0x04;
const OBJECT_IDENTIFIER: u8 = 0x06;

const PDU_GET: u8 = 0xa0;
const PDU_GET_NEXT: u8 = 0xa1;
const PDU_RESPONSE: u8 = 0xa2;
const PDU_SET: u8 = 0xa3;
const PDU_TRAP_V1: u8 = 0xa4;
const PDU_GET_BULK: u8 = 0xa5;
const PDU_INFORM: u8 = 0xa6;
const PDU_TRAP_V2: u8 = 0xa7;
const PDU_REPORT: u8 = 0xa8;

const VERSION_1: i64 = 0;
const VERSION_2C: i64 = 1;
const VERSION_3: i64 = 3;

const FLAG_AUTHENTICATION: u8 = 0x01;
const FLAG_PRIVACY: u8 = 0x02;
const FLAG_REPORTABLE: u8 = 0x04;

const USER_BASED_SECURITY_MODEL: i64 = 3;

// sysDescr.0 and sysName.0
const SYSTEM_DESCRIPTION: &[u8] = &[0x2b, 0x06, 0x01, 0x02, 0x01, 0x01, 0x01, 0x00];
const SYSTEM_NAME: &[u8] = &[0x2b, 0x06, 0x01, 0x02, 0x01, 0x01, 0x05, 0x00];

const MAX_VARIABLES_READ: usize = 64;
const MAX_ENGINE_ID_LENGTH: usize = 32;
const MAX_COMMUNITY_LENGTH: usize = 255;
const MAX_USER_NAME_LENGTH: usize = 32;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SnmpVersion {
    V1,
    V2c,
    V3
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SnmpSecurityLevel {
    NoAuthNoPriv,
    AuthNoPriv,
    AuthPriv
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SnmpOperation {
    Read,
    Write,
    Response,
    Notification,
    Report
}

#[derive(Debug, PartialEq)]
pub struct SnmpMessage {
    pub version: SnmpVersion,
    // Version 1 and 2c. The password of these versions, so it does not leave the tap as it is.
    pub community: Option<Vec<u8>>,
    pub user_name: Option<String>,
    pub engine_id: Option<String>,
    pub security_level: Option<SnmpSecurityLevel>,
    // Set on what expects an answer. All there is to tell requests from answers when the message is encrypted.
    pub reportable: bool,
    // None when the message is encrypted.
    pub operation: Option<SnmpOperation>,
    pub error: bool,
    pub system_name: Option<String>,
    pub system_description: Option<String>
}

/*
 * SNMP has no magic bytes, and it is read on any port. A datagram is only taken for SNMP when it starts with one BER
 * sequence that has a known version and everything up to the variables of the PDU in place. Agents answer messages
 * with bytes after the message, the PDU or the variables, so these are not looked at.
 */
pub fn parse(payload: &[u8]) -> Option<SnmpMessage> {
    if payload.first() != Some(&SEQUENCE) {
        return None;
    }

    let (message, _) = element(payload, SEQUENCE)?;

    let (version, rest) = element(message, INTEGER)?;

    match integer(version)? {
        VERSION_1 => parse_community_based(SnmpVersion::V1, rest),
        VERSION_2C => parse_community_based(SnmpVersion::V2c, rest),
        VERSION_3 => parse_v3(rest),
        _ => None
    }
}

fn parse_community_based(version: SnmpVersion, data: &[u8]) -> Option<SnmpMessage> {
    let (community, rest) = element(data, OCTET_STRING)?;
    if community.len() > MAX_COMMUNITY_LENGTH {
        return None;
    }

    let pdu = parse_pdu(rest, version)?;

    Some(SnmpMessage {
        version,
        community: Some(community.to_vec()),
        user_name: None,
        engine_id: None,
        security_level: None,
        reportable: false,
        operation: Some(pdu.operation),
        error: pdu.error,
        system_name: pdu.system_name,
        system_description: pdu.system_description
    })
}

fn parse_v3(data: &[u8]) -> Option<SnmpMessage> {
    let (global, rest) = element(data, SEQUENCE)?;

    let (message_id, global) = element(global, INTEGER)?;
    let (max_size, global) = element(global, INTEGER)?;
    let (flags, global) = element(global, OCTET_STRING)?;
    let (security_model, global) = element(global, INTEGER)?;
    integer(message_id)?;
    integer(max_size)?;
    if flags.len() != 1 || !global.is_empty() {
        return None;
    }

    let flags = flags[0];
    let security_level = match (flags & FLAG_AUTHENTICATION != 0, flags & FLAG_PRIVACY != 0) {
        (false, false) => SnmpSecurityLevel::NoAuthNoPriv,
        (true, false) => SnmpSecurityLevel::AuthNoPriv,
        (true, true) => SnmpSecurityLevel::AuthPriv,
        // Privacy without authentication does not exist.
        (false, true) => return None
    };

    let (security_parameters, rest) = element(rest, OCTET_STRING)?;
    let (user_name, engine_id) = if integer(security_model)? == USER_BASED_SECURITY_MODEL {
        parse_user_based_security(security_parameters)?
    } else {
        (None, None)
    };

    let mut message = SnmpMessage {
        version: SnmpVersion::V3,
        community: None,
        user_name,
        engine_id,
        security_level: Some(security_level),
        reportable: flags & FLAG_REPORTABLE != 0,
        operation: None,
        error: false,
        system_name: None,
        system_description: None
    };

    if security_level == SnmpSecurityLevel::AuthPriv {
        element(rest, OCTET_STRING)?;
        return Some(message);
    }

    let (scoped, _) = element(rest, SEQUENCE)?;

    let (_, scoped) = element(scoped, OCTET_STRING)?;
    let (_, scoped) = element(scoped, OCTET_STRING)?;
    let pdu = parse_pdu(scoped, SnmpVersion::V3)?;

    message.operation = Some(pdu.operation);
    message.error = pdu.error;
    message.system_name = pdu.system_name;
    message.system_description = pdu.system_description;

    Some(message)
}

fn parse_user_based_security(parameters: &[u8]) -> Option<(Option<String>, Option<String>)> {
    let (parameters, rest) = element(parameters, SEQUENCE)?;
    if !rest.is_empty() {
        return None;
    }

    let (engine_id, parameters) = element(parameters, OCTET_STRING)?;
    let (boots, parameters) = element(parameters, INTEGER)?;
    let (time, parameters) = element(parameters, INTEGER)?;
    let (user_name, parameters) = element(parameters, OCTET_STRING)?;
    let (_, parameters) = element(parameters, OCTET_STRING)?;
    let (_, parameters) = element(parameters, OCTET_STRING)?;
    integer(boots)?;
    integer(time)?;
    if !parameters.is_empty() || engine_id.len() > MAX_ENGINE_ID_LENGTH || user_name.len() > MAX_USER_NAME_LENGTH {
        return None;
    }

    let engine_id = if engine_id.is_empty() { None } else { Some(to_hex(engine_id)) };

    Some((text(user_name), engine_id))
}

struct Pdu {
    operation: SnmpOperation,
    error: bool,
    system_name: Option<String>,
    system_description: Option<String>
}

fn parse_pdu(data: &[u8], version: SnmpVersion) -> Option<Pdu> {
    let pdu_type = *data.first()?;
    let (pdu, _) = element(data, pdu_type)?;

    let operation = match (pdu_type, version) {
        (PDU_GET | PDU_GET_NEXT, _) => SnmpOperation::Read,
        (PDU_GET_BULK, SnmpVersion::V2c | SnmpVersion::V3) => SnmpOperation::Read,
        (PDU_SET, _) => SnmpOperation::Write,
        (PDU_RESPONSE, _) => SnmpOperation::Response,
        (PDU_TRAP_V1, SnmpVersion::V1) => SnmpOperation::Notification,
        (PDU_INFORM | PDU_TRAP_V2, SnmpVersion::V2c | SnmpVersion::V3) => SnmpOperation::Notification,
        (PDU_REPORT, SnmpVersion::V2c | SnmpVersion::V3) => SnmpOperation::Report,
        _ => return None
    };

    if pdu_type == PDU_TRAP_V1 {
        let (_, pdu) = element(pdu, OBJECT_IDENTIFIER)?;
        // Agent address, generic and specific trap, time stamp.
        let (_, pdu) = element(pdu, 0x40)?;
        let (generic, pdu) = element(pdu, INTEGER)?;
        let (specific, pdu) = element(pdu, INTEGER)?;
        let (_, pdu) = element(pdu, 0x43)?;
        integer(generic)?;
        integer(specific)?;
        element(pdu, SEQUENCE)?;

        return Some(Pdu { operation, error: false, system_name: None, system_description: None });
    }

    let (request_id, pdu) = element(pdu, INTEGER)?;
    let (error_status, pdu) = element(pdu, INTEGER)?;
    let (error_index, pdu) = element(pdu, INTEGER)?;
    let (variables, _) = element(pdu, SEQUENCE)?;
    integer(request_id)?;
    integer(error_index)?;

    // In a bulk request this field is the number of non-repeaters.
    let error = pdu_type == PDU_RESPONSE && integer(error_status)? != 0;

    let (system_name, system_description) = if pdu_type == PDU_RESPONSE && !error {
        read_system_variables(variables)
    } else {
        (None, None)
    };

    Some(Pdu { operation, error, system_name, system_description })
}

fn read_system_variables(mut variables: &[u8]) -> (Option<String>, Option<String>) {
    let mut system_name = None;
    let mut system_description = None;

    for _ in 0..MAX_VARIABLES_READ {
        let Some((variable, rest)) = element(variables, SEQUENCE) else {
            break;
        };
        variables = rest;

        let Some((name, value)) = element(variable, OBJECT_IDENTIFIER) else {
            continue;
        };
        let Some((value, _)) = element(value, OCTET_STRING) else {
            continue;
        };

        if name == SYSTEM_NAME {
            system_name = text(value);
        } else if name == SYSTEM_DESCRIPTION {
            system_description = text(value);
        }
    }

    (system_name, system_description)
}

// The content of the element at the start of the data, and what follows the element.
fn element(data: &[u8], tag: u8) -> Option<(&[u8], &[u8])> {
    if *data.first()? != tag {
        return None;
    }

    let first = *data.get(1)?;
    let (length, header) = if first < 0x80 {
        (first as usize, 2)
    } else {
        let bytes = (first & 0x7f) as usize;
        if bytes == 0 || bytes > 4 {
            return None;
        }

        let mut length: usize = 0;
        for byte in data.get(2..2 + bytes)? {
            length = (length << 8) | *byte as usize;
        }

        (length, 2 + bytes)
    };

    let content = data.get(header..header.checked_add(length)?)?;

    Some((content, &data[header + length..]))
}

fn integer(content: &[u8]) -> Option<i64> {
    if content.is_empty() || content.len() > 8 {
        return None;
    }

    let mut value: i64 = if content[0] & 0x80 != 0 { -1 } else { 0 };
    for byte in content {
        value = (value << 8) | *byte as i64;
    }

    Some(value)
}

#[cfg(test)]
pub mod tests {
    use super::*;

    pub fn tlv(tag: u8, content: &[u8]) -> Vec<u8> {
        let mut out = vec![tag];
        if content.len() < 0x80 {
            out.push(content.len() as u8);
        } else {
            out.extend([0x82, (content.len() >> 8) as u8, content.len() as u8]);
        }
        out.extend(content);
        out
    }

    fn variable(name: &[u8], value: &[u8]) -> Vec<u8> {
        tlv(SEQUENCE, &[tlv(OBJECT_IDENTIFIER, name), value.to_vec()].concat())
    }

    fn pdu(pdu_type: u8, error_status: u8, variables: &[Vec<u8>]) -> Vec<u8> {
        tlv(pdu_type, &[
            tlv(INTEGER, &[0x12, 0x34]),
            tlv(INTEGER, &[error_status]),
            tlv(INTEGER, &[0]),
            tlv(SEQUENCE, &variables.concat())
        ].concat())
    }

    pub fn community_message(version: u8, community: &[u8], pdu: &[u8]) -> Vec<u8> {
        tlv(SEQUENCE, &[tlv(INTEGER, &[version]), tlv(OCTET_STRING, community), pdu.to_vec()].concat())
    }

    pub fn get_request(version: u8, community: &[u8]) -> Vec<u8> {
        community_message(version, community, &pdu(PDU_GET, 0, &[variable(SYSTEM_DESCRIPTION, &[0x05, 0x00])]))
    }

    pub fn set_request(version: u8, community: &[u8]) -> Vec<u8> {
        community_message(version, community, &pdu(PDU_SET, 0, &[variable(SYSTEM_NAME, &tlv(OCTET_STRING, b"x"))]))
    }

    pub fn response(version: u8, community: &[u8], error_status: u8) -> Vec<u8> {
        community_message(version, community, &pdu(PDU_RESPONSE, error_status, &[
            variable(SYSTEM_DESCRIPTION, &tlv(OCTET_STRING, b"Linux core-sw-01 6.1.0 \x07x86_64\r\n")),
            variable(SYSTEM_NAME, &tlv(OCTET_STRING, b"core-sw-01"))
        ]))
    }

    pub fn v3_message(flags: u8, user_name: &[u8], data: &[u8]) -> Vec<u8> {
        let global = tlv(SEQUENCE, &[
            tlv(INTEGER, &[0x01, 0x02]),
            tlv(INTEGER, &[0x05, 0xdc]),
            tlv(OCTET_STRING, &[flags]),
            tlv(INTEGER, &[3])
        ].concat());

        let security = tlv(OCTET_STRING, &tlv(SEQUENCE, &[
            tlv(OCTET_STRING, &[0x80, 0x00, 0x1f, 0x88, 0x80, 0x01, 0x02, 0x03, 0x04]),
            tlv(INTEGER, &[5]),
            tlv(INTEGER, &[0x01, 0x00]),
            tlv(OCTET_STRING, user_name),
            tlv(OCTET_STRING, &[0u8; 12]),
            tlv(OCTET_STRING, &[0u8; 8])
        ].concat()));

        tlv(SEQUENCE, &[tlv(INTEGER, &[3]), global, security, data.to_vec()].concat())
    }

    pub fn v3_plain(flags: u8, user_name: &[u8], pdu_type: u8) -> Vec<u8> {
        let scoped = tlv(SEQUENCE, &[
            tlv(OCTET_STRING, &[0x80, 0x00, 0x1f, 0x88]),
            tlv(OCTET_STRING, b""),
            pdu(pdu_type, 0, &[variable(SYSTEM_NAME, &tlv(OCTET_STRING, b"edge-fw"))])
        ].concat());

        v3_message(flags, user_name, &scoped)
    }

    #[test]
    fn reads_requests_of_version_1_and_2c() {
        let message = parse(&get_request(0, b"public")).unwrap();
        assert_eq!(message.version, SnmpVersion::V1);
        assert_eq!(message.community, Some(b"public".to_vec()));
        assert_eq!(message.operation, Some(SnmpOperation::Read));
        assert!(!message.error);

        let message = parse(&set_request(1, b"s3cret")).unwrap();
        assert_eq!(message.version, SnmpVersion::V2c);
        assert_eq!(message.operation, Some(SnmpOperation::Write));
        assert_eq!(message.system_name, None);
    }

    #[test]
    fn reads_system_variables_from_responses() {
        let message = parse(&response(1, b"public", 0)).unwrap();
        assert_eq!(message.operation, Some(SnmpOperation::Response));
        assert_eq!(message.system_name, Some("core-sw-01".to_string()));
        assert_eq!(message.system_description, Some("Linux core-sw-01 6.1.0 x86_64".to_string()));

        let failed = parse(&response(1, b"public", 2)).unwrap();
        assert!(failed.error);
        assert_eq!(failed.system_name, None);
    }

    #[test]
    fn reads_traps() {
        let trap = tlv(PDU_TRAP_V1, &[
            tlv(OBJECT_IDENTIFIER, &[0x2b, 0x06, 0x01, 0x04, 0x01, 0x09]),
            tlv(0x40, &[10, 0, 0, 1]),
            tlv(INTEGER, &[6]),
            tlv(INTEGER, &[1]),
            tlv(0x43, &[0x01, 0x02, 0x03]),
            tlv(SEQUENCE, &[])
        ].concat());
        assert_eq!(parse(&community_message(0, b"public", &trap)).unwrap().operation, Some(SnmpOperation::Notification));

        // A version 1 trap does not exist in version 2c, and a bulk request does not exist in version 1.
        assert_eq!(parse(&community_message(1, b"public", &trap)), None);
        assert_eq!(parse(&community_message(0, b"public", &pdu(PDU_GET_BULK, 0, &[]))), None);

        let inform = community_message(1, b"public", &pdu(PDU_INFORM, 0, &[]));
        assert_eq!(parse(&inform).unwrap().operation, Some(SnmpOperation::Notification));
    }

    #[test]
    fn reads_version_3() {
        let message = parse(&v3_plain(FLAG_AUTHENTICATION | FLAG_REPORTABLE, b"monitor", PDU_GET)).unwrap();
        assert_eq!(message.version, SnmpVersion::V3);
        assert_eq!(message.community, None);
        assert_eq!(message.user_name, Some("monitor".to_string()));
        assert_eq!(message.engine_id, Some("80001f888001020304".to_string()));
        assert_eq!(message.security_level, Some(SnmpSecurityLevel::AuthNoPriv));
        assert_eq!(message.operation, Some(SnmpOperation::Read));
        assert!(message.reportable);

        let response = parse(&v3_plain(0, b"monitor", PDU_RESPONSE)).unwrap();
        assert_eq!(response.security_level, Some(SnmpSecurityLevel::NoAuthNoPriv));
        assert_eq!(response.system_name, Some("edge-fw".to_string()));

        let encrypted = v3_message(FLAG_AUTHENTICATION | FLAG_PRIVACY, b"admin", &tlv(OCTET_STRING, &[0xaa; 40]));
        let message = parse(&encrypted).unwrap();
        assert_eq!(message.security_level, Some(SnmpSecurityLevel::AuthPriv));
        assert_eq!(message.user_name, Some("admin".to_string()));
        assert_eq!(message.operation, None);

        // The discovery request of a manager: no user and no engine yet.
        let discovery = parse(&v3_plain(FLAG_REPORTABLE, b"", PDU_GET)).unwrap();
        assert_eq!(discovery.user_name, None);
    }

    #[test]
    fn refuses_what_is_not_snmp() {
        let request = get_request(1, b"public");

        assert_eq!(parse(&[]), None);
        assert_eq!(parse(b"GET / HTTP/1.1\r\n"), None);
        assert_eq!(parse(&request[..request.len() - 1]), None);
        assert_eq!(parse(&community_message(2, b"public", &pdu(PDU_GET, 0, &[]))), None);
        assert_eq!(parse(&v3_message(FLAG_PRIVACY, b"admin", &tlv(OCTET_STRING, &[0xaa; 40]))), None);
        assert_eq!(parse(&[0x30, 0x84, 0xff, 0xff, 0xff, 0xff, 0x02, 0x01, 0x00]), None);
        assert_eq!(parse(&[0x30, 0x80, 0x02, 0x01, 0x00]), None);

        for length in 0..request.len() {
            assert_eq!(parse(&request[..length]), None);
        }
    }

    #[test]
    fn reads_messages_with_bytes_an_agent_ignores() {
        let expected = parse(&set_request(1, b"private")).unwrap();
        assert_eq!(expected.operation, Some(SnmpOperation::Write));

        // After the message.
        assert_eq!(parse(&[set_request(1, b"private"), vec![0]].concat()), Some(expected));
        assert!(parse(&[get_request(1, b"public"), vec![0xff; 20]].concat()).is_some());

        // After the PDU and after the variables, inside of the message.
        let after_pdu = tlv(SEQUENCE, &[tlv(INTEGER, &[1]), tlv(OCTET_STRING, b"private"), pdu(PDU_SET, 0, &[]), vec![0x05, 0x00]].concat());
        assert_eq!(parse(&after_pdu).unwrap().operation, Some(SnmpOperation::Write));

        let variables = tlv(SEQUENCE, &[]);
        let after_variables = tlv(PDU_SET, &[tlv(INTEGER, &[7]), tlv(INTEGER, &[0]), tlv(INTEGER, &[0]), variables, vec![0x05, 0x00]].concat());
        let message = tlv(SEQUENCE, &[tlv(INTEGER, &[1]), tlv(OCTET_STRING, b"private"), after_variables].concat());
        assert_eq!(parse(&message).unwrap().operation, Some(SnmpOperation::Write));
    }

    #[test]
    fn survives_changed_messages() {
        let seeds = [
            get_request(0, b"public"),
            response(1, b"public", 0),
            v3_plain(FLAG_AUTHENTICATION, b"monitor", PDU_RESPONSE),
            v3_message(FLAG_AUTHENTICATION | FLAG_PRIVACY, b"admin", &tlv(OCTET_STRING, &[0xaa; 40]))
        ];

        let mut state: u32 = 0x5eed;
        let mut next = move || {
            state ^= state << 13;
            state ^= state >> 17;
            state ^= state << 5;
            state
        };

        for _ in 0..20_000 {
            let mut message = seeds[next() as usize % seeds.len()].clone();
            for _ in 0..(next() % 4) {
                let at = next() as usize % message.len();
                message[at] = next() as u8;
            }

            let _ = parse(&message);
        }
    }
}
