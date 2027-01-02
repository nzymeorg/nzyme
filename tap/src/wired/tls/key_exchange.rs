#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum KeyExchangeMethod {
    DheSigned,
    DheAnonymous,
    DhePsk,
    EcdheSigned,
    EcdheAnonymous,
    EcdhePsk
}

impl KeyExchangeMethod {

    pub fn elliptic_curve(&self) -> bool {
        matches!(self, Self::EcdheSigned | Self::EcdheAnonymous | Self::EcdhePsk)
    }

    pub fn signed(&self) -> bool {
        matches!(self, Self::DheSigned | Self::EcdheSigned)
    }

    pub fn pre_shared_key(&self) -> bool {
        matches!(self, Self::DhePsk | Self::EcdhePsk)
    }

}

/*
 * The cipher suites of TLS 1.2 and older with an ephemeral Diffie-Hellman key exchange, from the IANA TLS cipher
 * suite registry. The layout of the ServerKeyExchange message depends on the method. Suites with another key
 * exchange send no group the tap could read.
 */
pub fn key_exchange_method(cipher_suite: u16) -> Option<KeyExchangeMethod> {
    match cipher_suite {
        0x0011..=0x0016 | 0x0032..=0x0033 | 0x0038..=0x0039 | 0x0040 | 0x0044..=0x0045 | 0x0067
            | 0x006A..=0x006B | 0x0087..=0x0088 | 0x0099..=0x009A | 0x009E..=0x009F | 0x00A2..=0x00A3
            | 0x00BD..=0x00BE | 0x00C3..=0x00C4 | 0xC042..=0xC045 | 0xC052..=0xC053 | 0xC056..=0xC057
            | 0xC07C..=0xC07D | 0xC080..=0xC081 | 0xC09E..=0xC09F | 0xC0A2..=0xC0A3 | 0xCCAA
            => Some(KeyExchangeMethod::DheSigned),
        0x0017..=0x001B | 0x0034 | 0x003A | 0x0046 | 0x006C..=0x006D | 0x0089 | 0x009B | 0x00A6..=0x00A7
            | 0x00BF | 0x00C5 | 0xC046..=0xC047 | 0xC05A..=0xC05B | 0xC084..=0xC085
            => Some(KeyExchangeMethod::DheAnonymous),
        0x002D | 0x008E..=0x0091 | 0x00AA..=0x00AB | 0x00B2..=0x00B5 | 0xC066..=0xC067 | 0xC06C..=0xC06D
            | 0xC090..=0xC091 | 0xC096..=0xC097 | 0xC0A6..=0xC0A7 | 0xC0AA..=0xC0AB | 0xCCAD
            => Some(KeyExchangeMethod::DhePsk),
        0xC006..=0xC00A | 0xC010..=0xC014 | 0xC023..=0xC024 | 0xC027..=0xC028 | 0xC02B..=0xC02C
            | 0xC02F..=0xC030 | 0xC048..=0xC049 | 0xC04C..=0xC04D | 0xC05C..=0xC05D | 0xC060..=0xC061
            | 0xC072..=0xC073 | 0xC076..=0xC077 | 0xC086..=0xC087 | 0xC08A..=0xC08B | 0xC0AC..=0xC0AF
            | 0xCCA8..=0xCCA9
            => Some(KeyExchangeMethod::EcdheSigned),
        0xC015..=0xC019
            => Some(KeyExchangeMethod::EcdheAnonymous),
        0xC033..=0xC03B | 0xC070..=0xC071 | 0xC09A..=0xC09B | 0xCCAC | 0xD001..=0xD003 | 0xD005
            => Some(KeyExchangeMethod::EcdhePsk),
        _ => None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn classifies_cipher_suites() {
        // TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256, TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256
        assert_eq!(key_exchange_method(0xC02F), Some(KeyExchangeMethod::EcdheSigned));
        assert_eq!(key_exchange_method(0xCCA9), Some(KeyExchangeMethod::EcdheSigned));
        // TLS_DHE_RSA_WITH_AES_256_GCM_SHA384, TLS_DHE_DSS_WITH_AES_128_CBC_SHA, TLS_DHE_RSA_WITH_CHACHA20_POLY1305_SHA256
        assert_eq!(key_exchange_method(0x009F), Some(KeyExchangeMethod::DheSigned));
        assert_eq!(key_exchange_method(0x0032), Some(KeyExchangeMethod::DheSigned));
        assert_eq!(key_exchange_method(0xCCAA), Some(KeyExchangeMethod::DheSigned));
        // TLS_DH_anon_WITH_AES_128_CBC_SHA, TLS_ECDH_anon_WITH_AES_128_CBC_SHA
        assert_eq!(key_exchange_method(0x0034), Some(KeyExchangeMethod::DheAnonymous));
        assert_eq!(key_exchange_method(0xC018), Some(KeyExchangeMethod::EcdheAnonymous));
        // TLS_DHE_PSK_WITH_AES_128_CBC_SHA, TLS_ECDHE_PSK_WITH_AES_128_CBC_SHA
        assert_eq!(key_exchange_method(0x0090), Some(KeyExchangeMethod::DhePsk));
        assert_eq!(key_exchange_method(0xC035), Some(KeyExchangeMethod::EcdhePsk));
        // TLS_PSK_DHE_WITH_AES_128_CCM_8: the registry has the two names of RFC 6655 the other way round.
        assert_eq!(key_exchange_method(0xC0AA), Some(KeyExchangeMethod::DhePsk));
    }

    #[test]
    fn other_key_exchanges_have_no_method() {
        // TLS_RSA_WITH_AES_128_GCM_SHA256, TLS_DH_RSA_WITH_AES_128_CBC_SHA, TLS_ECDH_ECDSA_WITH_AES_128_CBC_SHA
        assert_eq!(key_exchange_method(0x009C), None);
        assert_eq!(key_exchange_method(0x0031), None);
        assert_eq!(key_exchange_method(0xC004), None);
        // TLS_PSK_WITH_AES_128_CBC_SHA, TLS_RSA_PSK_WITH_AES_128_CBC_SHA, TLS_AES_128_GCM_SHA256
        assert_eq!(key_exchange_method(0x008C), None);
        assert_eq!(key_exchange_method(0x0094), None);
        assert_eq!(key_exchange_method(0x1301), None);
    }
}
