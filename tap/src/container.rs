use std::env;
use std::fs;
use std::os::unix::fs::MetadataExt;
use std::path::Path;

const MAX_NAME_LENGTH: usize = 32;

pub fn detect_container() -> Option<String> {
    // Checked first: CRI-O writes /run/.containerenv like Podman does.
    if env::var_os("KUBERNETES_SERVICE_HOST").is_some() {
        return Some("kubernetes".to_string());
    }

    if Path::new("/run/.containerenv").exists() {
        return Some("podman".to_string());
    }

    if Path::new("/.dockerenv").exists() {
        return Some("docker".to_string());
    }

    env::var("container").ok().and_then(|name| clean_name(&name))
}

pub fn user_id() -> Option<u32> {
    fs::metadata("/proc/self").ok().map(|metadata| metadata.uid())
}

fn clean_name(name: &str) -> Option<String> {
    let cleaned: String = name.trim()
        .to_ascii_lowercase()
        .chars()
        .filter(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || matches!(c, '.' | '_' | '-'))
        .take(MAX_NAME_LENGTH)
        .collect();

    if cleaned.is_empty() { None } else { Some(cleaned) }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn clean_name_keeps_runtime_names() {
        assert_eq!(clean_name("lxc"), Some("lxc".to_string()));
        assert_eq!(clean_name("systemd-nspawn"), Some("systemd-nspawn".to_string()));
        assert_eq!(clean_name(" OCI\n"), Some("oci".to_string()));
    }

    #[test]
    fn clean_name_drops_other_characters_and_limits_length() {
        assert_eq!(clean_name("a b/c<d>"), Some("abcd".to_string()));
        assert_eq!(clean_name(&"x".repeat(100)).unwrap().len(), MAX_NAME_LENGTH);
        assert_eq!(clean_name(""), None);
        assert_eq!(clean_name("  \t"), None);
        assert_eq!(clean_name("§§"), None);
    }
}
