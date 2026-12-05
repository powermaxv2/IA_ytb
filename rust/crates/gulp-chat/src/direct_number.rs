//! Phone number normalization, country codes, `wa.me` link builder, and recents
//! mirroring `core/direct/DirectNumber.kt`.

use std::collections::HashSet;
use std::sync::OnceLock;

use regex::Regex;
use serde::{Deserialize, Serialize};

/// A country a phone number can be read in when written without its `+code`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Country {
    /// ISO 3166-1 alpha-2 code (`"FR"`).
    pub iso: String,
    pub name: String,
    /// International dialling code without `"+"` (`"33"`).
    pub code: String,
    pub flag: String,
    /// Inclusive digit-length range `(min, max)` of a national number once the trunk `"0"` is dropped.
    pub national_length: Option<(usize, usize)>,
    /// Whether the leading `"0"` of national numbers is dropped internationally (`false` in Italy).
    pub trunk_zero: bool,
    /// Starting prefixes of mobile numbers (national form without trunk `0`); empty = not checked.
    pub mobile: Vec<String>,
}

/// Static definition of a supported country.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CountrySpec {
    pub iso: &'static str,
    pub name: &'static str,
    pub code: &'static str,
    pub flag: &'static str,
    pub national_length: Option<(usize, usize)>,
    pub trunk_zero: bool,
    pub mobile: &'static [&'static str],
}

impl CountrySpec {
    /// Converts this static spec into an owned [`Country`].
    pub fn to_country(self) -> Country {
        Country {
            iso: self.iso.to_string(),
            name: self.name.to_string(),
            code: self.code.to_string(),
            flag: self.flag.to_string(),
            national_length: self.national_length,
            trunk_zero: self.trunk_zero,
            mobile: self.mobile.iter().map(|s| (*s).to_string()).collect(),
        }
    }
}

/// All 21 supported countries in display order matching `Countries.all`.
pub const COUNTRIES: &[CountrySpec] = &[
    CountrySpec {
        iso: "FR",
        name: "France",
        code: "33",
        flag: "🇫🇷",
        national_length: Some((9, 9)),
        trunk_zero: true,
        mobile: &["6", "7"],
    },
    CountrySpec {
        iso: "BE",
        name: "Belgique",
        code: "32",
        flag: "🇧🇪",
        national_length: Some((8, 9)),
        trunk_zero: true,
        mobile: &["4"],
    },
    CountrySpec {
        iso: "CH",
        name: "Suisse",
        code: "41",
        flag: "🇨🇭",
        national_length: Some((9, 9)),
        trunk_zero: true,
        mobile: &["7"],
    },
    CountrySpec {
        iso: "LU",
        name: "Luxembourg",
        code: "352",
        flag: "🇱🇺",
        national_length: Some((6, 11)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "CA",
        name: "Canada",
        code: "1",
        flag: "🇨🇦",
        national_length: Some((10, 10)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "US",
        name: "États-Unis",
        code: "1",
        flag: "🇺🇸",
        national_length: Some((10, 10)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "MA",
        name: "Maroc",
        code: "212",
        flag: "🇲🇦",
        national_length: Some((9, 9)),
        trunk_zero: true,
        mobile: &["6", "7"],
    },
    CountrySpec {
        iso: "DZ",
        name: "Algérie",
        code: "213",
        flag: "🇩🇿",
        national_length: Some((8, 9)),
        trunk_zero: true,
        mobile: &["5", "6", "7"],
    },
    CountrySpec {
        iso: "TN",
        name: "Tunisie",
        code: "216",
        flag: "🇹🇳",
        national_length: Some((8, 8)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "SN",
        name: "Sénégal",
        code: "221",
        flag: "🇸🇳",
        national_length: Some((9, 9)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "CI",
        name: "Côte d'Ivoire",
        code: "225",
        flag: "🇨🇮",
        national_length: Some((10, 10)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "CM",
        name: "Cameroun",
        code: "237",
        flag: "🇨🇲",
        national_length: Some((9, 9)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "ES",
        name: "Espagne",
        code: "34",
        flag: "🇪🇸",
        national_length: Some((9, 9)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "PT",
        name: "Portugal",
        code: "351",
        flag: "🇵🇹",
        national_length: Some((9, 9)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "IT",
        name: "Italie",
        code: "39",
        flag: "🇮🇹",
        national_length: Some((6, 11)),
        trunk_zero: false,
        mobile: &[],
    },
    CountrySpec {
        iso: "DE",
        name: "Allemagne",
        code: "49",
        flag: "🇩🇪",
        national_length: Some((6, 13)),
        trunk_zero: true,
        mobile: &[],
    },
    CountrySpec {
        iso: "GB",
        name: "Royaume-Uni",
        code: "44",
        flag: "🇬🇧",
        national_length: Some((9, 10)),
        trunk_zero: true,
        mobile: &["7"],
    },
    CountrySpec {
        iso: "RE",
        name: "La Réunion",
        code: "262",
        flag: "🇷🇪",
        national_length: Some((9, 9)),
        trunk_zero: true,
        mobile: &[],
    },
    CountrySpec {
        iso: "GP",
        name: "Guadeloupe",
        code: "590",
        flag: "🇬🇵",
        national_length: Some((9, 9)),
        trunk_zero: true,
        mobile: &[],
    },
    CountrySpec {
        iso: "MQ",
        name: "Martinique",
        code: "596",
        flag: "🇲🇶",
        national_length: Some((9, 9)),
        trunk_zero: true,
        mobile: &[],
    },
    CountrySpec {
        iso: "GF",
        name: "Guyane",
        code: "594",
        flag: "🇬🇫",
        national_length: Some((9, 9)),
        trunk_zero: true,
        mobile: &[],
    },
];

/// Returns all supported countries as owned [`Country`] values.
pub fn all_countries() -> Vec<Country> {
    COUNTRIES.iter().map(|c| c.to_country()).collect()
}

/// Returns France (the default country).
pub fn france() -> Country {
    COUNTRIES[0].to_country()
}

/// Finds a country by case-insensitive ISO code.
pub fn country_by_iso(iso: Option<&str>) -> Option<Country> {
    let iso = iso?;
    COUNTRIES
        .iter()
        .find(|c| c.iso.eq_ignore_ascii_case(iso))
        .map(|c| c.to_country())
}

/// The phone's country when it is in [`COUNTRIES`], else France.
pub fn default_country(locale_country: Option<&str>) -> Country {
    country_by_iso(locale_country).unwrap_or_else(france)
}

/// The country of an international number (`"33612…"` -> France), longest code first;
/// ties keep the earliest entry in [`COUNTRIES`].
pub fn country_of_international(digits: &str) -> Option<Country> {
    let mut best: Option<CountrySpec> = None;
    for &c in COUNTRIES {
        if digits.starts_with(c.code)
            && best.is_none_or(|current| c.code.len() > current.code.len())
        {
            best = Some(c);
        }
    }
    best.map(CountrySpec::to_country)
}

/// Result of parsing a typed phone number.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum DirectNumber {
    /// Nothing typed yet.
    Empty,
    /// Not a usable number; `reason` is shown under the field.
    Bad { reason: String },
    /// A number WhatsApp can open.
    Ok {
        /// International form without `"+"` (`"33612345678"`).
        digits: String,
        /// Human-readable form (`"+33 6 12 34 56 78"`).
        pretty: String,
        /// Matching country when its code is known.
        country: Option<Country>,
        /// `true` when the number looks like a landline (which usually has no WhatsApp).
        maybe_landline: bool,
    },
}

/// E.164 minimum digit length (including country code).
const MIN_DIGITS: usize = 8;
/// E.164 maximum digit length (including country code).
const MAX_DIGITS: usize = 15;

/// Longest message put in the `wa.me` link.
pub const MAX_MESSAGE: usize = 1_000;

fn trunk_in_brackets_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"\(\s*0\s*\)").expect("valid TRUNK_IN_BRACKETS regex"))
}

fn candidate_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?:\+|\b)[0-9][0-9 .\-()/\u{00A0}\u{202F}]{5,22}[0-9]")
            .expect("valid CANDIDATE regex")
    })
}

/// Parses `input` as a phone number; numbers without `"+"` or `"00"` are interpreted in `country`.
pub fn parse(input: &str, country: &Country) -> DirectNumber {
    let trimmed = input.trim();
    let stripped = trimmed
        .strip_prefix("tel:")
        .unwrap_or(trimmed)
        .strip_prefix("TEL:")
        .unwrap_or_else(|| trimmed.strip_prefix("tel:").unwrap_or(trimmed));
    let raw = trunk_in_brackets_regex().replace_all(stripped, "");
    if raw.trim().is_empty() {
        return DirectNumber::Empty;
    }
    if raw.bytes().any(|b| b.is_ascii_alphabetic()) {
        return DirectNumber::Bad {
            reason: "Un numéro ne contient que des chiffres.".to_string(),
        };
    }
    let plus = raw.trim_start().starts_with('+');
    let digits: String = raw.chars().filter(char::is_ascii_digit).collect();
    if digits.is_empty() {
        return DirectNumber::Bad {
            reason: "Écris un numéro de téléphone.".to_string(),
        };
    }
    let international = if plus {
        digits.clone()
    } else if let Some(rest) = digits.strip_prefix("00") {
        rest.to_string()
    } else {
        match national(&digits, country) {
            Some(intl) => intl,
            None => {
                return DirectNumber::Bad {
                    reason: length_hint(country),
                };
            }
        }
    };
    if international.starts_with('0') {
        return DirectNumber::Bad {
            reason: "Après l'indicatif, le numéro ne commence pas par 0.".to_string(),
        };
    }
    if international.len() < MIN_DIGITS {
        return DirectNumber::Bad {
            reason: "Il manque des chiffres.".to_string(),
        };
    }
    if international.len() > MAX_DIGITS {
        return DirectNumber::Bad {
            reason: "Il y a trop de chiffres.".to_string(),
        };
    }
    let known = country_of_international(&international);
    if let Some(ref k) = known {
        let rest = international
            .strip_prefix(&k.code)
            .unwrap_or(&international);
        if rest.starts_with('0') && k.trunk_zero {
            return DirectNumber::Bad {
                reason: format!("Avec +{}, enlève le 0 du début du numéro.", k.code),
            };
        }
        if let Some((min_len, max_len)) = k.national_length {
            let in_range = rest.len() >= min_len && rest.len() <= max_len;
            if !in_range && (k.code == country.code || plus || digits.starts_with("00")) {
                return DirectNumber::Bad {
                    reason: length_hint(k),
                };
            }
        }
    }
    let formatted = pretty(&international);
    let landline = maybe_landline(&international, known.as_ref());
    DirectNumber::Ok {
        digits: international,
        pretty: formatted,
        country: known,
        maybe_landline: landline,
    }
}

fn national(digits: &str, country: &Country) -> Option<String> {
    if country.code == "1" {
        let rest = if digits.len() == 11 && digits.starts_with('1') {
            &digits[1..]
        } else {
            digits
        };
        return if rest.len() == 10 {
            Some(format!("1{rest}"))
        } else {
            None
        };
    }
    let rest = if country.trunk_zero && digits.starts_with('0') {
        &digits[1..]
    } else {
        digits
    };
    if country.trunk_zero && rest.starts_with('0') {
        return None;
    }
    if let Some((min_len, max_len)) = country.national_length {
        if rest.len() < min_len || rest.len() > max_len {
            return None;
        }
    }
    Some(format!("{}{}", country.code, rest))
}

fn length_hint(country: &Country) -> String {
    match country.iso.as_str() {
        "FR" => "Un numéro français a 10 chiffres, par exemple 06 12 34 56 78.".to_string(),
        "BE" => "Un numéro belge a 9 ou 10 chiffres, par exemple 0470 12 34 56.".to_string(),
        "CH" => "Un numéro suisse a 10 chiffres, par exemple 079 123 45 67.".to_string(),
        _ => format!(
            "Ce numéro n'a pas le bon nombre de chiffres pour {}. Ajoute +indicatif s'il est d'un autre pays.",
            country.name
        ),
    }
}

fn maybe_landline(digits: &str, country: Option<&Country>) -> bool {
    let Some(c) = country else {
        return false;
    };
    if c.mobile.is_empty() {
        return false;
    }
    let rest = digits.strip_prefix(&c.code).unwrap_or(digits);
    !c.mobile.iter().any(|prefix| rest.starts_with(prefix))
}

fn chunk_ascii(s: &str, size: usize) -> Vec<&str> {
    s.as_bytes()
        .chunks(size)
        .map(|chunk| std::str::from_utf8(chunk).expect("ascii digits"))
        .collect()
}

/// Formats international digits for people (`"33612345678"` -> `"+33 6 12 34 56 78"`).
pub fn pretty(digits: &str) -> String {
    let Some(country) = country_of_international(digits) else {
        return format!("+{digits}");
    };
    let rest = digits.strip_prefix(&country.code).unwrap_or(digits);
    let groups: Vec<&str> = if country.code == "1" && rest.len() == 10 {
        vec![&rest[..3], &rest[3..6], &rest[6..]]
    } else if country.national_length == Some((9, 9)) && country.trunk_zero && !rest.is_empty() {
        let mut g = vec![&rest[..1]];
        g.extend(chunk_ascii(&rest[1..], 2));
        g
    } else if rest.len() % 3 == 1 && rest.len() > 4 {
        let split = rest.len() - 4;
        let mut g = chunk_ascii(&rest[..split], 3);
        g.push(&rest[split..]);
        g
    } else {
        chunk_ascii(rest, 3)
    };
    format!("+{} {}", country.code, groups.join(" "))
}

/// Finds the first substring in `text` that parses as a valid number in `country`, as written.
pub fn find(text: &str, country: &Country) -> Option<String> {
    candidate_regex()
        .find_iter(text)
        .map(|m| m.as_str().trim())
        .find(|candidate| matches!(parse(candidate, country), DirectNumber::Ok { .. }))
        .map(str::to_string)
}

/// Builds WhatsApp's official click-to-chat URL (`https://wa.me/<digits>` with optional `?text=`).
pub fn link(digits: &str, message: &str) -> String {
    let text = take_utf16_prefix(message.trim(), MAX_MESSAGE);
    if text.is_empty() {
        return format!("https://wa.me/{digits}");
    }
    format!("https://wa.me/{digits}?text={}", encode_query_value(&text))
}

/// Truncates `text` to at most `max_utf16` UTF-16 code units without splitting any scalar value.
pub(crate) fn take_utf16_prefix(text: &str, max_utf16: usize) -> String {
    let mut out = String::new();
    let mut units = 0usize;
    for ch in text.chars() {
        let len = ch.len_utf16();
        if units + len > max_utf16 {
            break;
        }
        out.push(ch);
        units += len;
    }
    out
}

/// Percent-encoding matching Java's `URLEncoder.encode(text, "UTF-8").replace("+", "%20")`.
fn encode_query_value(text: &str) -> String {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    let mut out = String::with_capacity(text.len());
    for &b in text.as_bytes() {
        match b {
            b'a'..=b'z' | b'A'..=b'Z' | b'0'..=b'9' | b'.' | b'-' | b'*' | b'_' => {
                out.push(b as char);
            }
            b' ' => out.push_str("%20"),
            _ => {
                out.push('%');
                out.push(HEX[(b >> 4) as usize] as char);
                out.push(HEX[(b & 0x0F) as usize] as char);
            }
        }
    }
    out
}

/// Storage helpers for recently opened numbers (newest first, up to [`DirectRecents::MAX`]).
pub struct DirectRecents;

impl DirectRecents {
    pub const MAX: usize = 8;

    pub fn add(recents: &[String], digits: &str) -> Vec<String> {
        let mut out = Vec::with_capacity(Self::MAX);
        out.push(digits.to_string());
        for item in recents {
            if item != digits && out.len() < Self::MAX {
                out.push(item.clone());
            }
        }
        out
    }

    pub fn remove(recents: &[String], digits: &str) -> Vec<String> {
        recents
            .iter()
            .filter(|item| item.as_str() != digits)
            .cloned()
            .collect()
    }

    pub fn encode(recents: &[String]) -> String {
        recents.join("\n")
    }

    pub fn decode(saved: Option<&str>) -> Vec<String> {
        let Some(saved) = saved else {
            return Vec::new();
        };
        let mut seen = HashSet::new();
        let mut out = Vec::new();
        for line in saved.split('\n') {
            let trimmed = line.trim();
            if (MIN_DIGITS..=MAX_DIGITS).contains(&trimmed.len())
                && trimmed.bytes().all(|b| b.is_ascii_digit())
                && seen.insert(trimmed.to_string())
            {
                out.push(trimmed.to_string());
                if out.len() == Self::MAX {
                    break;
                }
            }
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ok(input: &str, country: &Country) -> (String, String, Option<Country>, bool) {
        match parse(input, country) {
            DirectNumber::Ok {
                digits,
                pretty,
                country,
                maybe_landline,
            } => (digits, pretty, country, maybe_landline),
            other => panic!("expected Ok for {input:?}, got {other:?}"),
        }
    }

    #[test]
    fn french_numbers_written_every_way() {
        let fr = france();
        let inputs = [
            "06 12 34 56 78",
            "0612345678",
            "06.12.34.56.78",
            "06-12-34-56-78",
            "+33 6 12 34 56 78",
            "+33 (0)6 12 34 56 78",
            "0033 6 12 34 56 78",
            "+33612345678",
            "tel:+33612345678",
            " 06 12 34 56 78 ",
        ];
        for input in inputs {
            assert_eq!("33612345678", ok(input, &fr).0, "failed on {input}");
        }
    }

    #[test]
    fn pretty_form() {
        let fr = france();
        assert_eq!("+33 6 12 34 56 78", ok("0612345678", &fr).1);
        assert_eq!("+1 514 555 0199", ok("+1 514 555 0199", &fr).1);
        assert_eq!("+32 470 123 456", ok("+32 470 12 34 56", &fr).1);
        assert_eq!(
            Some("France"),
            ok("0612345678", &fr).2.as_ref().map(|c| c.name.as_str())
        );
    }

    #[test]
    fn national_numbers_are_read_in_the_chosen_country() {
        assert_eq!(
            "32470123456",
            ok("0470 12 34 56", &country_by_iso(Some("BE")).unwrap()).0
        );
        assert_eq!(
            "41791234567",
            ok("079 123 45 67", &country_by_iso(Some("CH")).unwrap()).0
        );
        assert_eq!(
            "15145550199",
            ok("514 555 0199", &country_by_iso(Some("CA")).unwrap()).0
        );
        assert_eq!(
            "15145550199",
            ok("1 514 555 0199", &country_by_iso(Some("US")).unwrap()).0
        );
        // Italy keeps its 0.
        assert_eq!(
            "390612345678",
            ok("06 1234 5678", &country_by_iso(Some("IT")).unwrap()).0
        );
        assert_eq!(
            "212612345678",
            ok("0612345678", &country_by_iso(Some("MA")).unwrap()).0
        );
    }

    #[test]
    fn foreign_number_with_its_code_ignores_the_chosen_country() {
        let fr = france();
        let uk = ok("+44 7911 123456", &fr);
        assert_eq!("447911123456", uk.0);
        assert_eq!(Some("Royaume-Uni"), uk.2.as_ref().map(|c| c.name.as_str()));
        let far = ok("+81 90 1234 5678", &fr);
        assert_eq!("819012345678", far.0);
        assert_eq!("+819012345678", far.1);
        assert!(far.2.is_none());
    }

    #[test]
    fn bad_numbers_say_why() {
        let fr = france();
        assert_eq!(DirectNumber::Empty, parse("   ", &fr));
        assert!(matches!(parse("06 12 34", &fr), DirectNumber::Bad { .. }));
        assert!(matches!(
            parse("06 12 34 56 78 9", &fr),
            DirectNumber::Bad { .. }
        ));
        assert!(matches!(
            parse("appelle-moi", &fr),
            DirectNumber::Bad { .. }
        ));
        assert!(matches!(
            parse("+33 06 12 34 56 78", &fr),
            DirectNumber::Bad { .. }
        ));
        assert!(matches!(
            parse("+1234567890123456", &fr),
            DirectNumber::Bad { .. }
        ));
        match parse("06 12", &fr) {
            DirectNumber::Bad { reason } => assert!(reason.contains("10 chiffres"), "{reason}"),
            other => panic!("expected Bad, got {other:?}"),
        }
    }

    #[test]
    fn landlines_are_flagged() {
        let fr = france();
        assert!(ok("01 23 45 67 89", &fr).3);
        assert!(!ok("07 12 34 56 78", &fr).3);
        assert!(!ok("+81 90 1234 5678", &fr).3);
    }

    #[test]
    fn finds_a_number_in_a_pasted_text() {
        let fr = france();
        assert_eq!(
            Some("06 12 34 56 78".to_string()),
            find("Salut c'est Léa, mon num : 06 12 34 56 78 bisous", &fr)
        );
        assert_eq!(
            Some("+33 6 12 34 56 78".to_string()),
            find("Tél. +33 6 12 34 56 78\nMerci", &fr)
        );
        assert_eq!(None, find("RDV le 12/10 à 18h, code 1234", &fr));
        assert_eq!(None, find("", &fr));
    }

    #[test]
    fn link_with_and_without_message() {
        assert_eq!("https://wa.me/33612345678", link("33612345678", ""));
        assert_eq!("https://wa.me/33612345678", link("33612345678", "   "));
        assert_eq!(
            "https://wa.me/33612345678?text=Bonjour%20%C3%A0%20vous%20%26%20merci%20%3F",
            link("33612345678", "Bonjour à vous & merci ?")
        );
    }

    #[test]
    fn default_country_comes_from_the_phone() {
        assert_eq!("BE", default_country(Some("be")).iso);
        assert_eq!("FR", default_country(Some("JP")).iso);
        assert_eq!("FR", default_country(None).iso);
    }

    #[test]
    fn recents_stay_short_newest_first_and_clean() {
        let mut r: Vec<String> = Vec::new();
        for i in 1..=10 {
            let num: String = format!("3361234567{i}").chars().take(11).collect();
            r = DirectRecents::add(&r, &num);
        }
        assert_eq!(DirectRecents::MAX, r.len());
        let last = r.last().unwrap().clone();
        r = DirectRecents::add(&r, &last);
        let decoded = DirectRecents::decode(Some(&DirectRecents::encode(&r)));
        assert_eq!(r.first(), decoded.first());
        assert_eq!(
            vec!["33612345678"],
            DirectRecents::decode(Some("33612345678\nabc\n\n12\n33612345678"))
        );
        assert!(DirectRecents::decode(None).is_empty());
        assert_eq!(
            vec!["33612345678"],
            DirectRecents::remove(
                &["33612345678".to_string(), "32470123456".to_string()],
                "32470123456"
            )
        );
    }
}
