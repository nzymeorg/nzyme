use sha2::{Digest, Sha256};
use crate::helpers::encoding::{bit_length, to_hex};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DhGroup {
    pub name: &'static str,
    pub bits: u32
}

/*
 * Well-known finite field Diffie-Hellman groups with the SHA-256 digest of their prime (big-endian, no leading
 * zeros): RFC 2409 (modp768, modp1024), RFC 3526 (modp1536 to modp8192), RFC 5114 (the groups with a prime order
 * subgroup, IKE groups 22 to 24) and RFC 7919 (ffdhe). The names are the ones of strongSwan and of the TLS
 * supported groups registry.
 */
const GROUPS: [(&str, u32, &str); 16] = [
    ("modp768", 768, "b52ba6a3026520a6c49d37e4587601801bee500123b3259b6bf03e7cecc3e63d"),
    ("modp1024", 1024, "3f35a3f5f6c4376a744acad409bb22f8d897f949d2311d885adaa890981b67a0"),
    ("modp1536", 1536, "64fcc83ec403930bf18393dbc883ccaa1fbb08ac876f77f7aa99748ca945019b"),
    ("modp2048", 2048, "d66436f79bbd6b2e38c0ffbd079be904d2641415e2e67140e09448be9a60890e"),
    ("modp3072", 3072, "48cf8b092fbce4359d9871abf74f98e25b6163379eaa15cd9087e800c6d1c55c"),
    ("modp4096", 4096, "4ee95187682bcb230ad26a95205f6920e84708f6251b3894329b09ec23919e33"),
    ("modp6144", 6144, "d1bfe6d0925ce7e4da262b62861514a7755e35831e429f343e7b864848657efd"),
    ("modp8192", 8192, "39ab4feab950a3128fb71accb9fc3965d857012e081998a85996e3ea8b3c3bcf"),
    ("modp1024s160", 1024, "44c55cfee5c075927cf682da5b681bdecbd5c3eb0784c14f5dce7610f0ef133d"),
    ("modp2048s224", 2048, "bfe545862ca102ad1eeddb5fbfa5bf855ac4995c56a8b408ce3fe099dce93a9d"),
    ("modp2048s256", 2048, "0b7835722cb619827610c2549fdda5587421686c4409a13865e76225522ddcc9"),
    ("ffdhe2048", 2048, "9cd3b7f336872f46c09428d1bbc19877a4d440512cda8d1c1cf0cd6e33698966"),
    ("ffdhe3072", 3072, "0eaf67db3a839156d5013494a5318a772b5697d270d721f37f092efc69ea5a17"),
    ("ffdhe4096", 4096, "4648414224ac881b3d0dc59b466f96d06a558278776807797ecf1f66ff397b3e"),
    ("ffdhe6144", 6144, "227ac9066b3ddd9e193670cda2388fa884f65ba0cf98b742d1fe77a6687c79c7"),
    ("ffdhe8192", 8192, "770b14efaf6f049929c523113b3fa99a8d11dab1b18af3609590122075d19833")
];

const TLS_FFDHE_GROUPS: [(u16, &str); 5] = [
    (256, "ffdhe2048"),
    (257, "ffdhe3072"),
    (258, "ffdhe4096"),
    (259, "ffdhe6144"),
    (260, "ffdhe8192")
];

const SSH_FIXED_GROUPS: [(&str, &str); 6] = [
    ("group1-", "modp1024"),
    ("group14-", "modp2048"),
    ("group15-", "modp3072"),
    ("group16-", "modp4096"),
    ("group17-", "modp6144"),
    ("group18-", "modp8192")
];

fn named(name: &str) -> Option<DhGroup> {
    GROUPS.iter()
        .find(|(group, _, _)| *group == name)
        .map(|(name, bits, _)| DhGroup { name, bits: *bits })
}

// Only a prime of the size of a known group is hashed. The size comes from the network and is not limited here.
pub fn of_prime(prime: &[u8]) -> Option<DhGroup> {
    let bits = bit_length(prime);
    if !GROUPS.iter().any(|(_, known, _)| *known == bits) {
        return None;
    }

    let first = prime.iter().position(|b| *b != 0)?;
    let digest = to_hex(&Sha256::digest(&prime[first..]));

    GROUPS.iter()
        .find(|(_, _, known)| *known == digest)
        .map(|(name, bits, _)| DhGroup { name, bits: *bits })
}

pub fn of_tls_group(number: u16) -> Option<DhGroup> {
    TLS_FFDHE_GROUPS.iter()
        .find(|(group, _)| *group == number)
        .and_then(|(_, name)| named(name))
}

pub fn tls_group_of(group: &DhGroup) -> Option<u16> {
    TLS_FFDHE_GROUPS.iter()
        .find(|(_, name)| *name == group.name)
        .map(|(number, _)| *number)
}

pub fn of_ssh_kex(kex: &str) -> Option<DhGroup> {
    let method = kex.strip_prefix("diffie-hellman-").or_else(|| kex.strip_prefix("gss-"))?;

    SSH_FIXED_GROUPS.iter()
        .find(|(prefix, _)| method.starts_with(prefix))
        .and_then(|(_, name)| named(name))
}

#[cfg(test)]
pub mod tests {
    use super::*;

    // RFC 5114, section 2.3.
    pub const MODP2048S256_PRIME: &str = concat!(
        "87A8E61DB4B6663CFFBBD19C651959998CEEF608660DD0F25D2CEED4435E3B00E00DF8F1D61957D4FAF7DF4561B2AA30",
        "16C3D91134096FAA3BF4296D830E9A7C209E0C6497517ABD5A8A9D306BCF67ED91F9E6725B4758C022E0B1EF4275BF7B",
        "6C5BFC11D45F9088B941F54EB1E59BB8BC39A0BF12307F5C4FDB70C581B23F76B63ACAE1CAA6B7902D52526735488A0E",
        "F13C6D9A51BFA4AB3AD8347796524D8EF6A167B5A41825D967E144E5140564251CCACB83E6B486F6B3CA3F7971506026",
        "C0B857F689962856DED4010ABD0BE621C3A3960A54E710C375F26375D7014103A4B54330C198AF126116D2276E11715F",
        "693877FAD7EF09CADB094AE91E1A1597"
    );

    // RFC 7919, appendix A.1.
    pub const FFDHE2048_PRIME: &str = concat!(
        "FFFFFFFFFFFFFFFFADF85458A2BB4A9AAFDC5620273D3CF1D8B9C583CE2D3695A9E13641146433FBCC939DCE249B3EF9",
        "7D2FE363630C75D8F681B202AEC4617AD3DF1ED5D5FD65612433F51F5F066ED0856365553DED1AF3B557135E7F57C935",
        "984F0C70E0E68B77E2A689DAF3EFE8721DF158A136ADE73530ACCA4F483A797ABC0AB182B324FB61D108A94BB2C8E3FB",
        "B96ADAB760D7F4681D4F42A3DE394DF4AE56EDE76372BB190B07A7C8EE0A6D709E02FCE1CDF7E2ECC03404CD28342F61",
        "9172FE9CE98583FF8E4F1232EEF28183C3FE3B1B4C6FAD733BB5FCBC2EC22005C58EF1837D1683B2C6F34A26C1B2EFFA",
        "886B423861285C97FFFFFFFFFFFFFFFF"
    );

    pub fn bytes(hex: &str) -> Vec<u8> {
        (0..hex.len()).step_by(2).map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap()).collect()
    }

    #[test]
    fn recognizes_primes() {
        assert_eq!(of_prime(&bytes(MODP2048S256_PRIME)), Some(DhGroup { name: "modp2048s256", bits: 2048 }));
        assert_eq!(of_prime(&bytes(FFDHE2048_PRIME)), Some(DhGroup { name: "ffdhe2048", bits: 2048 }));
    }

    #[test]
    fn ignores_leading_zeros() {
        let mut prime = vec![0, 0];
        prime.extend(bytes(MODP2048S256_PRIME));

        assert_eq!(of_prime(&prime).map(|g| g.name), Some("modp2048s256"));
        assert_eq!(bit_length(&prime), 2048);
    }

    #[test]
    fn does_not_recognize_other_primes() {
        let mut prime = bytes(MODP2048S256_PRIME);
        *prime.last_mut().unwrap() ^= 2;

        assert_eq!(of_prime(&prime), None);
        assert_eq!(of_prime(&[]), None);
        assert_eq!(of_prime(&[0, 0]), None);
    }

    #[test]
    fn every_group_is_listed_once_with_the_size_in_its_name() {
        for (i, (name, bits, digest)) in GROUPS.iter().enumerate() {
            assert!(name.contains(&bits.to_string()), "{}", name);
            assert_eq!(digest.len(), 64);
            assert!(GROUPS.iter().skip(i + 1).all(|(other, _, other_digest)| other != name && other_digest != digest));
        }
    }

    #[test]
    fn maps_tls_groups() {
        assert_eq!(of_tls_group(256), Some(DhGroup { name: "ffdhe2048", bits: 2048 }));
        assert_eq!(of_tls_group(260).map(|g| g.bits), Some(8192));
        assert_eq!(of_tls_group(29), None);
        assert_eq!(tls_group_of(&of_prime(&bytes(FFDHE2048_PRIME)).unwrap()), Some(256));
        assert_eq!(tls_group_of(&of_prime(&bytes(MODP2048S256_PRIME)).unwrap()), None);
    }

    #[test]
    fn maps_ssh_key_exchange_methods() {
        assert_eq!(of_ssh_kex("diffie-hellman-group1-sha1"), Some(DhGroup { name: "modp1024", bits: 1024 }));
        assert_eq!(of_ssh_kex("diffie-hellman-group14-sha256").map(|g| g.name), Some("modp2048"));
        assert_eq!(of_ssh_kex("diffie-hellman-group16-sha512").map(|g| g.bits), Some(4096));
        assert_eq!(of_ssh_kex("diffie-hellman-group18-sha512").map(|g| g.name), Some("modp8192"));
        assert_eq!(of_ssh_kex("gss-group14-sha256-toWM5Slw5Ew8Mqkay+al2g==").map(|g| g.name), Some("modp2048"));
        assert_eq!(of_ssh_kex("diffie-hellman-group-exchange-sha256"), None);
        assert_eq!(of_ssh_kex("gss-gex-sha1-toWM5Slw5Ew8Mqkay+al2g=="), None);
        assert_eq!(of_ssh_kex("curve25519-sha256"), None);
        assert_eq!(of_ssh_kex("ecdh-sha2-nistp256"), None);
    }
}
