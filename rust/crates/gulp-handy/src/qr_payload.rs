//! QR payload parsing & draft encoding (Wi-Fi, vCard, MeCard, HTTP(S) links, mailto/MATMSG,
//! phone, SMS, geo coordinates, product barcodes), scan history persistence, and pure-Rust
//! QR matrix generation powered by `qrcode 0.15.0`.
//!
//! Mirrors `core/qr/QrPayload.kt`, `core/qr/QrHistory.kt`, and the pure encoding side of
//! `core/qr/QrCodec.kt`.

use std::collections::HashMap;
use std::ops::Range;

use chrono::{DateTime, FixedOffset, Utc};
use qrcode::bits::Bits;
use qrcode::{Color, EcLevel, QrCode, Version};
use serde::{Deserialize, Serialize};

/// Barcode scanner format identifiers recognized as retail product barcodes.
pub const PRODUCT_FORMATS: &[&str] = &["EAN_13", "EAN_8", "UPC_A", "UPC_E"];

/// Maximum number of entries retained in [`QrHistory`].
pub const HISTORY_MAX: usize = 8;

/// Maximum payload length persisted in QR scan history.
const HISTORY_MAX_TEXT: usize = 2_000;

const RECORD_SEP: char = '\u{001E}';
const FIELD_SEP: char = '\u{001F}';

/// Maximum character count accepted by [`encode_qr`].
pub const MAX_QR_CHARS: usize = 900;

/// UTF-8 byte length threshold for high error correction (`EcLevel::H`, allowing the centered logo).
const STRONG_MAX_UTF8_BYTES: usize = 400;

/// ECI designator for UTF-8 (ISO/IEC 18004).
const ECI_UTF8: u32 = 26;

/// Wi-Fi security mode in `WIFI:` QR payloads.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
pub enum WifiSecurity {
    #[default]
    Wpa,
    Wep,
    Open,
}

impl WifiSecurity {
    /// Code written into `WIFI:T:...;`.
    pub const fn code(self) -> &'static str {
        match self {
            Self::Wpa => "WPA",
            Self::Wep => "WEP",
            Self::Open => "nopass",
        }
    }

    /// French label displayed in the UI.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Wpa => "WPA / WPA2 / WPA3",
            Self::Wep => "WEP (ancien)",
            Self::Open => "Sans mot de passe",
        }
    }
}

/// Structured meaning of a scanned code (`raw` always retains the exact scanned text).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub enum QrPayload {
    /// HTTP/HTTPS web link (other schemes fall back to [`Self::Text`]).
    Link {
        raw: String,
        url: String,
    },
    Wifi {
        raw: String,
        ssid: String,
        password: String,
        security: WifiSecurity,
        hidden: bool,
    },
    Contact {
        raw: String,
        name: String,
        phones: Vec<String>,
        emails: Vec<String>,
        organization: String,
        url: String,
    },
    Email {
        raw: String,
        address: String,
        subject: String,
        body: String,
    },
    Phone {
        raw: String,
        number: String,
    },
    Sms {
        raw: String,
        number: String,
        message: String,
    },
    Geo {
        raw: String,
        latitude: f64,
        longitude: f64,
    },
    Product {
        raw: String,
        code: String,
        format: String,
    },
    Text {
        raw: String,
    },
}

impl QrPayload {
    /// Returns the original raw text of the code.
    pub fn raw(&self) -> &str {
        match self {
            Self::Link { raw, .. }
            | Self::Wifi { raw, .. }
            | Self::Contact { raw, .. }
            | Self::Email { raw, .. }
            | Self::Phone { raw, .. }
            | Self::Sms { raw, .. }
            | Self::Geo { raw, .. }
            | Self::Product { raw, .. }
            | Self::Text { raw } => raw,
        }
    }

    /// Short French badge label for the payload kind.
    pub const fn kind_label(&self) -> &'static str {
        match self {
            Self::Link { .. } => "Lien",
            Self::Wifi { .. } => "Réseau Wi-Fi",
            Self::Contact { .. } => "Contact",
            Self::Email { .. } => "E-mail",
            Self::Phone { .. } => "Téléphone",
            Self::Sms { .. } => "SMS",
            Self::Geo { .. } => "Lieu",
            Self::Product { .. } => "Code-barres",
            Self::Text { .. } => "Texte",
        }
    }

    /// Single-line summary used in history entries and share text.
    pub fn title(&self) -> String {
        match self {
            Self::Link { url, .. } => {
                let s = url.strip_prefix("https://").unwrap_or(url);
                let s = s.strip_prefix("http://").unwrap_or(s);
                s.strip_suffix('/').unwrap_or(s).to_string()
            }
            Self::Wifi { ssid, .. } => {
                if ssid.is_empty() {
                    "Réseau sans nom".to_string()
                } else {
                    ssid.clone()
                }
            }
            Self::Contact {
                name,
                phones,
                emails,
                ..
            } => {
                if !name.is_empty() {
                    name.clone()
                } else if let Some(p) = phones.first() {
                    p.clone()
                } else if let Some(e) = emails.first() {
                    e.clone()
                } else {
                    "Contact".to_string()
                }
            }
            Self::Email { address, .. } => address.clone(),
            Self::Phone { number, .. } | Self::Sms { number, .. } => number.clone(),
            Self::Geo {
                latitude,
                longitude,
                ..
            } => format!("{latitude:.5}, {longitude:.5}"),
            Self::Product { code, .. } => code.clone(),
            Self::Text { raw } => raw
                .lines()
                .find(|l| !l.trim().is_empty())
                .map(|l| l.trim().to_string())
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Texte vide".to_string()),
        }
    }

    /// Parses `raw` (with optional scanner `format`, e.g. `"QR_CODE"`, `"EAN_13"`) into a [`QrPayload`].
    pub fn parse(raw: &str, format: Option<&str>) -> Self {
        let text = raw.trim();
        if let Some(fmt) = format {
            if PRODUCT_FORMATS.contains(&fmt) && text.chars().all(|c| c.is_ascii_digit()) {
                return Self::Product {
                    raw: raw.to_string(),
                    code: text.to_string(),
                    format: pretty_format(fmt),
                };
            }
        }

        if starts_with_ignore_ascii_case(text, "WIFI:") {
            parse_wifi(raw, text)
        } else if starts_with_ignore_ascii_case(text, "BEGIN:VCARD") {
            parse_vcard(raw, text)
        } else if starts_with_ignore_ascii_case(text, "MECARD:") {
            parse_mecard(raw, text)
        } else if starts_with_ignore_ascii_case(text, "MAILTO:") {
            parse_mailto(raw, text)
        } else if starts_with_ignore_ascii_case(text, "MATMSG:") {
            parse_matmsg(raw, text)
        } else if starts_with_ignore_ascii_case(text, "TEL:") {
            let num = text[4..].trim();
            if num.is_empty() {
                Self::Text {
                    raw: raw.to_string(),
                }
            } else {
                Self::Phone {
                    raw: raw.to_string(),
                    number: num.to_string(),
                }
            }
        } else if starts_with_ignore_ascii_case(text, "SMSTO:")
            || starts_with_ignore_ascii_case(text, "SMS:")
        {
            parse_sms(raw, text)
        } else if starts_with_ignore_ascii_case(text, "GEO:") {
            parse_geo(raw, text)
        } else {
            link_or_none(raw, text).unwrap_or_else(|| Self::Text {
                raw: raw.to_string(),
            })
        }
    }
}

fn starts_with_ignore_ascii_case(text: &str, prefix: &str) -> bool {
    text.len() >= prefix.len()
        && text.is_char_boundary(prefix.len())
        && text[..prefix.len()].eq_ignore_ascii_case(prefix)
}

fn pretty_format(format: &str) -> String {
    match format {
        "EAN_13" => "EAN-13".to_string(),
        "EAN_8" => "EAN-8".to_string(),
        "UPC_A" => "UPC-A".to_string(),
        "UPC_E" => "UPC-E".to_string(),
        other => other.replace('_', " "),
    }
}

/// Matches `^(https?://)?([a-z0-9-]+\.)+[a-z]{2,}(:\d{1,5})?([/?#]\S*)?$` (ASCII case-insensitive).
fn matches_web_address(text: &str) -> bool {
    if text.chars().any(char::is_whitespace) {
        return false;
    }
    let rest = if starts_with_ignore_ascii_case(text, "https://") {
        &text[8..]
    } else if starts_with_ignore_ascii_case(text, "http://") {
        &text[7..]
    } else {
        text
    };

    let authority = match rest.find(['/', '?', '#']) {
        Some(idx) => &rest[..idx],
        None => rest,
    };

    let host = match authority.rfind(':') {
        Some(colon) => {
            let port = &authority[colon + 1..];
            if (1..=5).contains(&port.len()) && port.bytes().all(|b| b.is_ascii_digit()) {
                &authority[..colon]
            } else {
                return false;
            }
        }
        None => authority,
    };

    let labels: Vec<&str> = host.split('.').collect();
    if labels.len() < 2 {
        return false;
    }
    let (prefix_labels, tld) = labels.split_at(labels.len() - 1);
    let tld = tld[0];
    if tld.len() < 2 || !tld.bytes().all(|b| b.is_ascii_alphabetic()) {
        return false;
    }
    prefix_labels
        .iter()
        .all(|l| !l.is_empty() && l.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-'))
}

fn link_or_none(raw: &str, text: &str) -> Option<QrPayload> {
    if text.chars().any(char::is_whitespace) {
        return None;
    }
    if starts_with_ignore_ascii_case(text, "https://")
        || starts_with_ignore_ascii_case(text, "http://")
    {
        let after_scheme = text.split_once("://").map_or("", |(_, a)| a);
        let host_part = after_scheme.split('/').next().unwrap_or("");
        if matches_web_address(text) || host_part.contains('.') {
            return Some(QrPayload::Link {
                raw: raw.to_string(),
                url: text.to_string(),
            });
        }
        None
    } else if starts_with_ignore_ascii_case(text, "www.") && matches_web_address(text) {
        Some(QrPayload::Link {
            raw: raw.to_string(),
            url: format!("https://{text}"),
        })
    } else {
        None
    }
}

/// Splits `"K:v;K2:v2;;"` fields where `\` escapes `;`, `,`, `:`, `\`, `"` (`WIFI:` and `MECARD:`).
pub(crate) fn fields(body: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    let mut current = String::new();
    let mut key: Option<String> = None;
    let mut chars = body.chars();
    while let Some(c) = chars.next() {
        match c {
            '\\' => {
                if let Some(next) = chars.next() {
                    current.push(next);
                } else {
                    current.push('\\');
                }
            }
            ':' if key.is_none() => {
                key = Some(current.trim().to_ascii_uppercase());
                current.clear();
            }
            ';' => {
                if let Some(k) = key.take() {
                    out.push((k, std::mem::take(&mut current)));
                } else {
                    current.clear();
                }
            }
            other => current.push(other),
        }
    }
    if let Some(k) = key {
        out.push((k, current));
    }
    out
}

fn first_field<'a>(pairs: &'a [(String, String)], key: &str) -> &'a str {
    pairs
        .iter()
        .find(|(k, _)| k == key)
        .map_or("", |(_, v)| v.as_str())
}

fn parse_wifi(raw: &str, text: &str) -> QrPayload {
    let f = fields(&text[5..]);
    let ssid = first_field(&f, "S");
    let password = first_field(&f, "P");
    if ssid.is_empty() && password.is_empty() {
        return QrPayload::Text {
            raw: raw.to_string(),
        };
    }
    let kind = first_field(&f, "T").to_ascii_uppercase();
    let security = if kind == "WEP" {
        WifiSecurity::Wep
    } else if kind == "NOPASS" || (kind.is_empty() && password.is_empty()) {
        WifiSecurity::Open
    } else {
        WifiSecurity::Wpa
    };
    let hidden = first_field(&f, "H").eq_ignore_ascii_case("true");
    QrPayload::Wifi {
        raw: raw.to_string(),
        ssid: ssid.to_string(),
        password: if security == WifiSecurity::Open {
            String::new()
        } else {
            password.to_string()
        },
        security,
        hidden,
    }
}

fn parse_mecard(raw: &str, text: &str) -> QrPayload {
    let f = fields(&text[7..]);
    let raw_name = first_field(&f, "N");
    let name = match raw_name.split_once(',') {
        Some((last, first)) => format!("{} {}", first.trim(), last.trim())
            .trim()
            .to_string(),
        None => raw_name.trim().to_string(),
    };
    let phones = f
        .iter()
        .filter(|(k, _)| k == "TEL")
        .map(|(_, v)| v.trim().to_string())
        .filter(|s| !s.is_empty())
        .collect();
    let emails = f
        .iter()
        .filter(|(k, _)| k == "EMAIL")
        .map(|(_, v)| v.trim().to_string())
        .filter(|s| !s.is_empty())
        .collect();
    let organization = first_field(&f, "ORG").trim().to_string();
    let url = first_field(&f, "URL").trim().to_string();
    QrPayload::Contact {
        raw: raw.to_string(),
        name,
        phones,
        emails,
        organization,
        url,
    }
}

fn parse_vcard(raw: &str, text: &str) -> QrPayload {
    let unfolded = text
        .replace("\r\n", "\n")
        .replace("\n ", "")
        .replace("\n\t", "");
    let mut fn_val = String::new();
    let mut n_val = String::new();
    let mut phones = Vec::new();
    let mut emails = Vec::new();
    let mut org = String::new();
    let mut url = String::new();

    for line in unfolded.lines() {
        let Some(colon) = line.find(':') else {
            continue;
        };
        if colon == 0 {
            continue;
        }
        let header = &line[..colon];
        let before_semi = header.split_once(';').map_or(header, |(b, _)| b);
        let prop = before_semi
            .rsplit_once('.')
            .map_or(before_semi, |(_, a)| a)
            .to_ascii_uppercase();
        let value = vcard_unescape(&line[colon + 1..]).trim().to_string();
        if value.is_empty() {
            continue;
        }
        match prop.as_str() {
            "FN" => fn_val = value,
            "N" => {
                let parts: Vec<&str> = value.split(';').collect();
                let mut name_parts: Vec<&str> = Vec::new();
                if let Some(&first) = parts.get(1) {
                    name_parts.push(first.trim());
                }
                if let Some(&last) = parts.first() {
                    name_parts.push(last.trim());
                }
                n_val = name_parts.join(" ").trim().to_string();
            }
            "TEL" => phones.push(value.strip_prefix("tel:").unwrap_or(&value).to_string()),
            "EMAIL" => emails.push(value),
            "ORG" => org = value.replace(';', " ").trim().to_string(),
            "URL" => url = value,
            _ => {}
        }
    }

    QrPayload::Contact {
        raw: raw.to_string(),
        name: if fn_val.is_empty() { n_val } else { fn_val },
        phones,
        emails,
        organization: org,
        url,
    }
}

fn vcard_unescape(value: &str) -> String {
    value
        .replace("\\n", "\n")
        .replace("\\N", "\n")
        .replace("\\,", ",")
        .replace("\\;", ";")
        .replace("\\\\", "\\")
}

fn parse_mailto(raw: &str, text: &str) -> QrPayload {
    let rest = &text[7..];
    let (addr_raw, query) = rest.split_once('?').unwrap_or((rest, ""));
    let address = percent_decode(addr_raw).trim().to_string();
    let mut params: HashMap<String, String> = HashMap::new();
    for pair in query.split('&') {
        if let Some((k, v)) = pair.split_once('=') {
            params.insert(k.to_ascii_lowercase(), percent_decode(v));
        }
    }
    if address.is_empty() && params.is_empty() {
        return QrPayload::Text {
            raw: raw.to_string(),
        };
    }
    QrPayload::Email {
        raw: raw.to_string(),
        address,
        subject: params.remove("subject").unwrap_or_default(),
        body: params.remove("body").unwrap_or_default(),
    }
}

fn parse_matmsg(raw: &str, text: &str) -> QrPayload {
    let f = fields(&text[7..]);
    let to = first_field(&f, "TO");
    if to.is_empty() {
        QrPayload::Text {
            raw: raw.to_string(),
        }
    } else {
        QrPayload::Email {
            raw: raw.to_string(),
            address: to.trim().to_string(),
            subject: first_field(&f, "SUB").to_string(),
            body: first_field(&f, "BODY").to_string(),
        }
    }
}

fn parse_sms(raw: &str, text: &str) -> QrPayload {
    let rest = text.split_once(':').map_or("", |(_, a)| a);
    let before_colon = rest.split_once(':').map_or(rest, |(b, _)| b);
    let number = before_colon
        .split_once('?')
        .map_or(before_colon, |(b, _)| b)
        .trim();
    if number.is_empty() {
        return QrPayload::Text {
            raw: raw.to_string(),
        };
    }
    let message = if let Some((_, after)) = rest.split_once(':') {
        after.to_string()
    } else if let Some((_, body)) = rest.split_once("body=") {
        percent_decode(body)
    } else {
        String::new()
    };
    QrPayload::Sms {
        raw: raw.to_string(),
        number: number.to_string(),
        message,
    }
}

fn parse_geo(raw: &str, text: &str) -> QrPayload {
    let body = &text[4..];
    let body = body.split_once('?').map_or(body, |(b, _)| b);
    let body = body.split_once(';').map_or(body, |(b, _)| b);
    let mut coords = body.split(',');
    let lat = coords.next().and_then(|s| s.trim().parse::<f64>().ok());
    let lon = coords.next().and_then(|s| s.trim().parse::<f64>().ok());
    match (lat, lon) {
        (Some(lat), Some(lon))
            if (-90.0..=90.0).contains(&lat) && (-180.0..=180.0).contains(&lon) =>
        {
            QrPayload::Geo {
                raw: raw.to_string(),
                latitude: lat,
                longitude: lon,
            }
        }
        _ => QrPayload::Text {
            raw: raw.to_string(),
        },
    }
}

/// Decodes `%XX` UTF-8 escapes while keeping `+` and invalid `%` sequences intact.
pub fn percent_decode(s: &str) -> String {
    if !s.contains('%') {
        return s.to_string();
    }
    let bytes = s.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let (Some(hi), Some(lo)) = (hex_val(bytes[i + 1]), hex_val(bytes[i + 2])) {
                out.push((hi << 4) | lo);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

const fn hex_val(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}

// MARK: - Creating a code

/// Kind of QR code that can be authored in Gulp's "Créer" tab.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
pub enum QrKind {
    #[default]
    Link,
    Text,
    Wifi,
    Contact,
}

impl QrKind {
    /// French tab label matching `QrKind.label`.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Link => "Lien",
            Self::Text => "Texte",
            Self::Wifi => "Wi-Fi",
            Self::Contact => "Contact",
        }
    }
}

/// Form state for authoring a QR code payload.
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
pub struct QrDraft {
    pub kind: QrKind,
    pub link: String,
    pub text: String,
    pub ssid: String,
    pub password: String,
    pub security: WifiSecurity,
    pub name: String,
    pub phone: String,
    pub email: String,
}

impl QrDraft {
    /// Encodes the draft into QR payload text, or `None` when not filled enough.
    pub fn encoded(&self) -> Option<String> {
        match self.kind {
            QrKind::Link => {
                let url = self.link.trim();
                if url.is_empty() {
                    None
                } else if url.contains("://") || starts_with_ignore_ascii_case(url, "mailto:") {
                    Some(url.to_string())
                } else {
                    Some(format!("https://{url}"))
                }
            }
            QrKind::Text => {
                if self.text.trim().is_empty() {
                    None
                } else {
                    Some(self.text.clone())
                }
            }
            QrKind::Wifi => {
                if self.ssid.is_empty() {
                    return None;
                }
                let sec = if self.password.is_empty() {
                    WifiSecurity::Open
                } else {
                    self.security
                };
                let mut out = String::new();
                out.push_str("WIFI:T:");
                out.push_str(sec.code());
                out.push_str(";S:");
                out.push_str(&wifi_escape(&self.ssid));
                if sec != WifiSecurity::Open {
                    out.push_str(";P:");
                    out.push_str(&wifi_escape(&self.password));
                }
                out.push_str(";;");
                Some(out)
            }
            QrKind::Contact => {
                if self.name.trim().is_empty()
                    && self.phone.trim().is_empty()
                    && self.email.trim().is_empty()
                {
                    return None;
                }
                let n = self.name.trim();
                let (first, last) = match n.rsplit_once(' ') {
                    Some((f, l)) => (f, l),
                    None => ("", n),
                };
                let mut out = String::from("BEGIN:VCARD\nVERSION:3.0\nN:");
                out.push_str(&vcard_escape(last));
                out.push(';');
                out.push_str(&vcard_escape(first));
                out.push_str(";;;\nFN:");
                out.push_str(&vcard_escape(n));
                out.push('\n');
                if !self.phone.trim().is_empty() {
                    out.push_str("TEL;TYPE=CELL:");
                    out.push_str(&vcard_escape(self.phone.trim()));
                    out.push('\n');
                }
                if !self.email.trim().is_empty() {
                    out.push_str("EMAIL:");
                    out.push_str(&vcard_escape(self.email.trim()));
                    out.push('\n');
                }
                out.push_str("END:VCARD");
                Some(out)
            }
        }
    }

    /// French explanation shown under the previewed QR code.
    pub const fn effect(&self) -> &'static str {
        match self.kind {
            QrKind::Link => "Un scan ouvre le site, sans rien taper.",
            QrKind::Text => "Un scan affiche ce texte, prêt à copier.",
            QrKind::Wifi => {
                "Tes invités le scannent pour se connecter, sans taper le mot de passe."
            }
            QrKind::Contact => "Un scan propose d'ajouter le contact au carnet d'adresses.",
        }
    }

    /// Suggested PNG file name (`"QR Wi-Fi Maison-5G.png"`).
    pub fn file_name(&self) -> String {
        let what = match self.kind {
            QrKind::Link => {
                let t = self.link.trim();
                let after = t.split_once("://").map_or(t, |(_, a)| a);
                let host = after.split_once('/').map_or(after, |(b, _)| b);
                if host.is_empty() {
                    "lien".to_string()
                } else {
                    host.to_string()
                }
            }
            QrKind::Text => {
                let s: String = self.text.trim().chars().take(24).collect();
                if s.is_empty() {
                    "texte".to_string()
                } else {
                    s
                }
            }
            QrKind::Wifi => format!("Wi-Fi {}", self.ssid.trim()),
            QrKind::Contact => {
                let n = self.name.trim();
                if n.is_empty() {
                    "contact".to_string()
                } else {
                    n.to_string()
                }
            }
        };
        let replaced: String = what
            .chars()
            .map(|c| {
                if matches!(
                    c,
                    '\\' | '/' | ':' | '*' | '?' | '"' | '<' | '>' | '|' | '\u{0000}'..='\u{001F}'
                ) {
                    '_'
                } else {
                    c
                }
            })
            .collect();
        let safe: String = replaced.trim().chars().take(40).collect();
        format!("QR {safe}.png")
    }
}

fn wifi_escape(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for c in s.chars() {
        if matches!(c, '\\' | ';' | ',' | ':' | '"') {
            out.push('\\');
        }
        out.push(c);
    }
    out
}

fn vcard_escape(s: &str) -> String {
    s.replace('\\', "\\\\")
        .replace('\n', "\\n")
        .replace(',', "\\,")
        .replace(';', "\\;")
}

// MARK: - Scan History

/// One scan history record (epoch milliseconds).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QrHistoryEntry {
    pub text: String,
    pub format: String,
    pub time: i64,
}

impl QrHistoryEntry {
    pub fn new(text: impl Into<String>, format: impl Into<String>, time: i64) -> Self {
        Self {
            text: text.into(),
            format: format.into(),
            time,
        }
    }

    /// Parses this history entry into its structured [`QrPayload`].
    pub fn payload(&self) -> QrPayload {
        QrPayload::parse(&self.text, Some(&self.format))
    }
}

/// Inserts `entry` at the top of `entries`, deduplicating by exact `text` and capping at [`HISTORY_MAX`].
pub fn history_add(entries: &[QrHistoryEntry], entry: QrHistoryEntry) -> Vec<QrHistoryEntry> {
    let mut out = Vec::with_capacity(HISTORY_MAX);
    out.push(entry);
    for existing in entries {
        if out.len() >= HISTORY_MAX {
            break;
        }
        if existing.text != out[0].text {
            out.push(existing.clone());
        }
    }
    out
}

/// Encodes history entries using ASCII record (`\x1E`) and unit (`\x1F`) separators.
pub fn history_encode(entries: &[QrHistoryEntry]) -> String {
    entries
        .iter()
        .filter(|e| e.text.encode_utf16().count() <= HISTORY_MAX_TEXT)
        .map(|e| {
            let safe_text = e.text.replace([RECORD_SEP, FIELD_SEP], " ");
            format!("{}{FIELD_SEP}{}{FIELD_SEP}{safe_text}", e.time, e.format)
        })
        .collect::<Vec<_>>()
        .join(&RECORD_SEP.to_string())
}

/// Decodes history entries produced by [`history_encode`], ignoring broken records.
pub fn history_decode(stored: Option<&str>) -> Vec<QrHistoryEntry> {
    let Some(stored) = stored else {
        return Vec::new();
    };
    if stored.is_empty() {
        return Vec::new();
    }
    stored
        .split(RECORD_SEP)
        .filter_map(|record| {
            let parts: Vec<&str> = record.splitn(3, FIELD_SEP).collect();
            if parts.len() != 3 {
                return None;
            }
            let time = parts[0].parse::<i64>().ok()?;
            if parts[2].is_empty() {
                return None;
            }
            Some(QrHistoryEntry {
                text: parts[2].to_string(),
                format: parts[1].to_string(),
                time,
            })
        })
        .take(HISTORY_MAX)
        .collect()
}

/// French relative time (`"à l'instant"`, `"il y a 5 min"`, `"il y a 3 h"`, `"hier"`, `"il y a 4 j"`, `"dd/MM"` in UTC).
pub fn history_ago(time: i64, now: i64) -> String {
    history_ago_with_offset(time, now, 0)
}

/// Like [`history_ago`], formatting fallback dates (`>= 7` days) in the given UTC offset in seconds.
pub fn history_ago_with_offset(time: i64, now: i64, offset_secs: i32) -> String {
    let minutes = ((now - time) / 60_000).max(0);
    if minutes < 1 {
        "à l'instant".to_string()
    } else if minutes < 60 {
        format!("il y a {minutes} min")
    } else if minutes < 24 * 60 {
        format!("il y a {} h", minutes / 60)
    } else if minutes < 48 * 60 {
        "hier".to_string()
    } else if minutes < 7 * 24 * 60 {
        format!("il y a {} j", minutes / (24 * 60))
    } else {
        let dt_utc = DateTime::<Utc>::from_timestamp_millis(time).unwrap_or(DateTime::UNIX_EPOCH);
        if let Some(offset) = FixedOffset::east_opt(offset_secs) {
            dt_utc.with_timezone(&offset).format("%d/%m").to_string()
        } else {
            dt_utc.format("%d/%m").to_string()
        }
    }
}

// MARK: - Pure QR Matrix Generation (`qrcode 0.15.0`)

/// Pure QR code module grid without quiet zone (`size × size`, row-major, `true` = dark module).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QrMatrix {
    pub size: usize,
    pub cells: Vec<bool>,
    /// `true` when encoded with `EcLevel::H` (short enough to embed the centered Gulp logo).
    pub strong: bool,
}

impl QrMatrix {
    /// Returns whether module `(x, y)` is dark (`false` if out of bounds).
    pub fn get(&self, x: usize, y: usize) -> bool {
        if x >= self.size || y >= self.size {
            return false;
        }
        self.cells[y * self.size + x]
    }

    /// Returns `true` for the three 7×7 corner finder patterns (drawn as rounded eyes, never hidden by the logo).
    pub const fn is_finder(&self, x: usize, y: usize) -> bool {
        if self.size < 7 {
            return false;
        }
        let in_tl = x < 7 && y < 7;
        let in_tr = x >= self.size - 7 && x < self.size && y < 7;
        let in_bl = x < 7 && y >= self.size - 7 && y < self.size;
        in_tl || in_tr || in_bl
    }

    /// Centered square span hidden under the Gulp logo (only on [`Self::strong`] codes).
    pub fn logo_span(&self) -> Option<Range<usize>> {
        if !self.strong {
            return None;
        }
        let raw = (self.size as f32 * 0.22) as usize;
        let side = (if raw % 2 == self.size % 2 {
            raw
        } else {
            raw + 1
        })
        .max(5);
        if side > self.size {
            return None;
        }
        let start = (self.size - side) / 2;
        Some(start..(start + side))
    }
}

/// Encodes `text` into a pure [`QrMatrix`] using `qrcode 0.15.0`.
///
/// Uses error correction level `H` (30% recovery, allowing a centered logo) when UTF-8 length
/// is `<= 400` bytes, and `M` otherwise. Emits ECI 26 (UTF-8) for non-ASCII inputs so French
/// accents and emojis decode unambiguously on every scanner.
///
/// Returns `None` when `text` is empty or exceeds [`MAX_QR_CHARS`] UTF-16 code units.
pub fn encode_qr(text: &str) -> Option<QrMatrix> {
    if text.is_empty() || text.encode_utf16().count() > MAX_QR_CHARS {
        return None;
    }
    let bytes = text.as_bytes();
    let strong = bytes.len() <= STRONG_MAX_UTF8_BYTES;
    let ec_level = if strong { EcLevel::H } else { EcLevel::M };

    let code = if text.is_ascii() {
        QrCode::with_error_correction_level(bytes, ec_level).ok()?
    } else {
        encode_utf8_with_eci(bytes, ec_level)?
    };

    let size = code.width();
    let cells = code
        .into_colors()
        .into_iter()
        .map(|c| c == Color::Dark)
        .collect();
    Some(QrMatrix {
        size,
        cells,
        strong,
    })
}

fn encode_utf8_with_eci(bytes: &[u8], ec_level: EcLevel) -> Option<QrCode> {
    for v in 1..=40_i16 {
        let mut bits = Bits::new(Version::Normal(v));
        if bits.push_eci_designator(ECI_UTF8).is_ok()
            && bits.push_byte_data(bytes).is_ok()
            && bits.push_terminator(ec_level).is_ok()
        {
            if let Ok(code) = QrCode::with_bits(bits, ec_level) {
                return Some(code);
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    // --- QrPayloadTest ---

    #[test]
    fn links() {
        assert_eq!(
            QrPayload::Link {
                raw: "https://gulp.app/menu".into(),
                url: "https://gulp.app/menu".into(),
            },
            QrPayload::parse("https://gulp.app/menu", None)
        );
        let QrPayload::Link { url, .. } = QrPayload::parse("www.exemple.fr", None) else {
            panic!("expected Link");
        };
        assert_eq!("https://www.exemple.fr", url);
        assert_eq!(
            "gulp.app/menu",
            QrPayload::parse("https://gulp.app/menu/", None).title()
        );
        // Other schemes and sentences are never treated as links to open.
        assert!(matches!(
            QrPayload::parse("javascript:alert(1)", None),
            QrPayload::Text { .. }
        ));
        assert!(matches!(
            QrPayload::parse("intent://scan/#Intent;scheme=zxing;end", None),
            QrPayload::Text { .. }
        ));
        assert!(matches!(
            QrPayload::parse("https://exemple.fr et la suite", None),
            QrPayload::Text { .. }
        ));
        assert!(matches!(
            QrPayload::parse("http://localhost", None),
            QrPayload::Text { .. }
        ));
    }

    #[test]
    fn wifi() {
        let QrPayload::Wifi {
            ssid,
            password,
            security,
            ..
        } = QrPayload::parse("WIFI:T:WPA;S:Maison-5G;P:soleil-2024;;", None)
        else {
            panic!("expected Wifi");
        };
        assert_eq!("Maison-5G", ssid);
        assert_eq!("soleil-2024", password);
        assert_eq!(WifiSecurity::Wpa, security);

        let QrPayload::Wifi {
            ssid,
            password,
            security,
            hidden,
            ..
        } = QrPayload::parse(r"WIFI:S:Chez\;moi\:2;H:true;P:a\\b\,c;T:WEP;;", None)
        else {
            panic!("expected Wifi");
        };
        assert_eq!("Chez;moi:2", ssid);
        assert_eq!(r"a\b,c", password);
        assert_eq!(WifiSecurity::Wep, security);
        assert!(hidden);

        let open = QrPayload::parse("WIFI:T:nopass;S:Gare;;", None);
        assert_eq!("Réseau Wi-Fi", open.kind_label());
        let QrPayload::Wifi {
            security, password, ..
        } = open
        else {
            panic!("expected Wifi");
        };
        assert_eq!(WifiSecurity::Open, security);
        assert_eq!("", password);
    }

    #[test]
    fn contacts() {
        let QrPayload::Contact {
            name,
            phones,
            emails,
            organization,
            ..
        } = QrPayload::parse(
            "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Martin;Camille;;;\r\nFN:Camille Martin\r\nTEL;TYPE=CELL:+33 6 12 34 56 78\r\nEMAIL:camille@exemple.fr\r\nORG:Atelier\\, Paris\r\nEND:VCARD",
            None,
        )
        else {
            panic!("expected Contact");
        };
        assert_eq!("Camille Martin", name);
        assert_eq!(vec!["+33 6 12 34 56 78"], phones);
        assert_eq!(vec!["camille@exemple.fr"], emails);
        assert_eq!("Atelier, Paris", organization);

        let QrPayload::Contact { name, .. } =
            QrPayload::parse("BEGIN:VCARD\nN:Durand;Léa\nEND:VCARD", None)
        else {
            panic!("expected Contact");
        };
        assert_eq!("Léa Durand", name);

        let QrPayload::Contact { name, phones, .. } =
            QrPayload::parse("MECARD:N:Durand,Léa;TEL:0612345678;EMAIL:lea@ex.fr;;", None)
        else {
            panic!("expected Contact");
        };
        assert_eq!("Léa Durand", name);
        assert_eq!(vec!["0612345678"], phones);
    }

    #[test]
    fn messages_phones_places() {
        let QrPayload::Email {
            address,
            subject,
            body,
            ..
        } = QrPayload::parse(
            "mailto:hello@gulp.app?subject=Bonjour%20toi&body=%C3%A7a%20va",
            None,
        )
        else {
            panic!("expected Email");
        };
        assert_eq!("hello@gulp.app", address);
        assert_eq!("Bonjour toi", subject);
        assert_eq!("ça va", body);

        let QrPayload::Email { address, .. } =
            QrPayload::parse("MATMSG:TO:hello@gulp.app;SUB:Salut;BODY:Coucou;;", None)
        else {
            panic!("expected Email");
        };
        assert_eq!("hello@gulp.app", address);

        assert_eq!(
            QrPayload::Phone {
                raw: "tel:+33612345678".into(),
                number: "+33612345678".into(),
            },
            QrPayload::parse("tel:+33612345678", None)
        );

        let QrPayload::Sms {
            number, message, ..
        } = QrPayload::parse("SMSTO:0612345678:On arrive", None)
        else {
            panic!("expected Sms");
        };
        assert_eq!("0612345678", number);
        assert_eq!("On arrive", message);

        let geo = QrPayload::parse("geo:48.8584,2.2945", None);
        assert_eq!("48.85840, 2.29450", geo.title());
        let QrPayload::Geo { latitude, .. } = geo else {
            panic!("expected Geo");
        };
        assert!((48.8584 - latitude).abs() <= 1e-9);

        assert!(matches!(
            QrPayload::parse("geo:200,5", None),
            QrPayload::Text { .. }
        ));
    }

    #[test]
    fn products_and_text() {
        let QrPayload::Product { format, .. } = QrPayload::parse("3017620422003", Some("EAN_13"))
        else {
            panic!("expected Product");
        };
        assert_eq!("EAN-13", format);
        assert!(matches!(
            QrPayload::parse("3017620422003", Some("QR_CODE")),
            QrPayload::Text { .. }
        ));
        let text = QrPayload::parse("\n  Code promo : GULP10\nValable jusqu'à dimanche", None);
        assert!(matches!(text, QrPayload::Text { .. }));
        assert_eq!("Code promo : GULP10", text.title());
    }

    #[test]
    fn percent_decode_keeps_broken_sequences() {
        assert_eq!("100%", percent_decode("100%"));
        assert_eq!("%+1", percent_decode("%+1"));
        assert_eq!("é", percent_decode("%C3%A9"));
    }

    #[test]
    fn drafts_encode_and_read_back() {
        assert!(QrDraft::default().encoded().is_none());
        assert_eq!(
            Some("https://gulp.app".to_string()),
            QrDraft {
                link: "gulp.app".into(),
                ..Default::default()
            }
            .encoded()
        );
        assert_eq!(
            Some("https://gulp.app".to_string()),
            QrDraft {
                link: " https://gulp.app ".into(),
                ..Default::default()
            }
            .encoded()
        );

        let wifi = QrDraft {
            kind: QrKind::Wifi,
            ssid: "Chez;moi".into(),
            password: "p:a\"ss".into(),
            ..Default::default()
        };
        let encoded = wifi.encoded().unwrap();
        assert_eq!(r#"WIFI:T:WPA;S:Chez\;moi;P:p\:a\"ss;;"#, encoded);
        let QrPayload::Wifi { ssid, password, .. } = QrPayload::parse(&encoded, None) else {
            panic!("expected Wifi");
        };
        assert_eq!("Chez;moi", ssid);
        assert_eq!("p:a\"ss", password);
        assert_eq!(
            Some("WIFI:T:nopass;S:Gare;;".to_string()),
            QrDraft {
                kind: QrKind::Wifi,
                ssid: "Gare".into(),
                ..Default::default()
            }
            .encoded()
        );
        assert!(QrDraft {
            kind: QrKind::Wifi,
            password: "x".into(),
            ..Default::default()
        }
        .encoded()
        .is_none());

        let contact = QrDraft {
            kind: QrKind::Contact,
            name: "Camille Martin".into(),
            phone: "06 12".into(),
            email: "c@ex.fr".into(),
            ..Default::default()
        }
        .encoded()
        .unwrap();
        let QrPayload::Contact {
            name,
            phones,
            emails,
            ..
        } = QrPayload::parse(&contact, None)
        else {
            panic!("expected Contact");
        };
        assert_eq!("Camille Martin", name);
        assert_eq!(vec!["06 12"], phones);
        assert_eq!(vec!["c@ex.fr"], emails);
        assert!(contact.contains("N:Martin;Camille;;;"));

        assert!(QrDraft {
            kind: QrKind::Text,
            text: "   ".into(),
            ..Default::default()
        }
        .encoded()
        .is_none());
        assert_eq!("QR Wi-Fi Chez;moi.png", wifi.file_name());
        assert_eq!(
            "QR a_b.png",
            QrDraft {
                kind: QrKind::Text,
                text: "a/b".into(),
                ..Default::default()
            }
            .file_name()
        );
    }

    // --- QrHistoryTest ---

    #[test]
    fn history_round_trip_and_deduplication() {
        let a = QrHistoryEntry::new("https://gulp.app", "QR_CODE", 1_000);
        let b = QrHistoryEntry::new("WIFI:T:WPA;S:Maison;P:x;;", "QR_CODE", 2_000);
        let list = history_add(&[], a.clone());
        let list = history_add(&list, b);
        let list = history_add(&list, QrHistoryEntry::new(a.text, a.format, 3_000));
        assert_eq!(
            vec!["https://gulp.app", "WIFI:T:WPA;S:Maison;P:x;;"],
            list.iter().map(|e| e.text.as_str()).collect::<Vec<_>>()
        );
        assert_eq!(list, history_decode(Some(&history_encode(&list))));
        // Texts with line breaks survive; the separators themselves are replaced.
        let multi = vec![QrHistoryEntry::new(
            "ligne 1\nligne 2\u{001E}x",
            "QR_CODE",
            5,
        )];
        assert_eq!(
            "ligne 1\nligne 2 x",
            history_decode(Some(&history_encode(&multi)))[0].text
        );
    }

    #[test]
    fn history_keeps_the_last_eight() {
        let mut list = Vec::new();
        for i in 0..12_i64 {
            list = history_add(
                &list,
                QrHistoryEntry::new(format!("code {i}"), "QR_CODE", i),
            );
        }
        assert_eq!(HISTORY_MAX, list.len());
        assert_eq!("code 11", list[0].text);
    }

    #[test]
    fn history_broken_storage_is_ignored() {
        assert!(history_decode(None).is_empty());
        assert!(history_decode(Some("n'importe quoi")).is_empty());
    }

    #[test]
    fn history_ago_formats() {
        let now = 10_i64 * 24 * 3_600_000;
        assert_eq!("à l'instant", history_ago(now - 10_000, now));
        assert_eq!("il y a 5 min", history_ago(now - 5 * 60_000, now));
        assert_eq!("il y a 3 h", history_ago(now - 3 * 3_600_000, now));
        assert_eq!("hier", history_ago(now - 30 * 3_600_000, now));
        assert_eq!("il y a 4 j", history_ago(now - 4 * 24 * 3_600_000, now));
        // 1970-01-01 in UTC -> "01/01"
        assert_eq!("01/01", history_ago(0, now));
    }

    // --- QrCodecTest (pure matrix generation & ISO-18004 structural invariants) ---

    fn assert_valid_finder_eyes(m: &QrMatrix) {
        assert!(m.size >= 21 && (m.size - 17).is_multiple_of(4));
        assert_eq!(m.size * m.size, m.cells.len());
        for (fx, fy) in [(0, 0), (m.size - 7, 0), (0, m.size - 7)] {
            for dy in 0..7 {
                for dx in 0..7 {
                    let expected_dark = dx == 0
                        || dx == 6
                        || dy == 0
                        || dy == 6
                        || ((2..=4).contains(&dx) && (2..=4).contains(&dy));
                    assert_eq!(
                        expected_dark,
                        m.get(fx + dx, fy + dy),
                        "finder mismatch at ({}, {}) for size {}",
                        fx + dx,
                        fy + dy,
                        m.size
                    );
                }
            }
        }
        // ISO 18004 dark module at (8, size - 8).
        assert!(m.get(8, m.size - 8));
    }

    #[test]
    fn created_codes_encode_with_strong_ec_and_logo_span() {
        let contact = QrDraft {
            kind: QrKind::Contact,
            name: "Camille Martin".into(),
            phone: "+33 6 12 34 56 78".into(),
            email: "camille@exemple.fr".into(),
            ..Default::default()
        }
        .encoded()
        .unwrap();

        for text in [
            "https://gulp.app",
            "WIFI:T:WPA;S:Maison-5G;P:soleil-2024;;",
            contact.as_str(),
            "Été 2026 : on se retrouve à 18 h ! 🎉",
        ] {
            let matrix = encode_qr(text).expect(text);
            assert!(matrix.strong, "{text}");
            let span = matrix.logo_span().expect(text);
            assert!(span.start > 7 && span.end - 1 < matrix.size - 8, "{text}");
            assert_valid_finder_eyes(&matrix);
        }
    }

    #[test]
    fn long_text_gets_no_logo_and_still_encodes() {
        let text = "Gulp ".repeat(120);
        let matrix = encode_qr(&text).unwrap();
        assert!(!matrix.strong);
        assert!(matrix.logo_span().is_none());
        assert_valid_finder_eyes(&matrix);
    }

    #[test]
    fn encode_limits() {
        assert!(encode_qr("").is_none());
        assert!(encode_qr(&"x".repeat(MAX_QR_CHARS + 1)).is_none());
        let max_matrix = encode_qr(&"x".repeat(MAX_QR_CHARS)).unwrap();
        assert!(!max_matrix.strong);
        assert_valid_finder_eyes(&max_matrix);
    }

    #[test]
    fn finder_patterns_are_in_the_corners() {
        let m = encode_qr("abc").unwrap();
        assert!(m.is_finder(0, 0));
        assert!(m.is_finder(m.size - 1, 6));
        assert!(m.is_finder(3, m.size - 4));
        assert!(!m.is_finder(m.size - 1, m.size - 1));
        let span = m.logo_span().unwrap();
        assert!(span.start > 7 && span.end - 1 < m.size - 8);
        assert_valid_finder_eyes(&m);
    }
}
