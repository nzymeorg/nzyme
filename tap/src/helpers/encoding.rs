pub fn to_hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{:02x}", b)).collect()
}

// The longest text of a host on the network that is stored.
pub const MAX_TEXT_CHARACTERS: usize = 255;

// Text from the network that is stored and shown. A byte that is no text becomes one character of one byte, so that
// text never gets longer than it was sent.
pub fn printable(raw: &[u8]) -> String {
    printable_text(&String::from_utf8_lossy(raw))
}

pub fn printable_text(text: &str) -> String {
    text.chars()
        .filter(|c| !c.is_control() && !changes_how_text_is_shown(*c))
        .map(|c| if c == char::REPLACEMENT_CHARACTER { '?' } else { c })
        .collect()
}

fn changes_how_text_is_shown(c: char) -> bool {
    matches!(c, '\u{061C}' | '\u{200B}' | '\u{200E}' | '\u{200F}' | '\u{2028}'..='\u{202E}' | '\u{2066}'..='\u{2069}' | '\u{FEFF}')
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encodes_lowercase_hex() {
        assert_eq!(to_hex(&[]), "");
        assert_eq!(to_hex(&[0x00, 0x0A, 0xFF]), "000aff");
    }
}
