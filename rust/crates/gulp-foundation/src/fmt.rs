//! Locale-independent French number, byte-size, duration, and view count formatters.
//!
//! These mirror `core/Models.kt` (`Fmt`), `core/preview/Bytes.kt` (`HumanSize`),
//! `core/recorder/Memos.kt` (`duration`), and shared French typography rules across Gulp tools.

/// Narrow no-break space (U+202F) used as French thousands separator.
pub const FRENCH_THOUSANDS_SEP: char = '\u{202F}';

const SI_UNITS: [&str; 5] = ["o", "Ko", "Mo", "Go", "To"];

/// Formats `value` with `decimals` digits after a French comma separator (`,`).
pub fn french_decimal(value: f64, decimals: usize) -> String {
    let normalized = if value == 0.0 { 0.0 } else { value };
    format!("{normalized:.decimals$}").replace('.', ",")
}

/// Formats an integer grouped by thousands using narrow no-break space (`1\u{202F}234\u{202F}567`).
pub fn french_thousands(n: i64) -> String {
    let negative = n < 0;
    let digits = n.unsigned_abs().to_string();
    let bytes = digits.as_bytes();
    let len = bytes.len();
    let mut out = String::with_capacity(len + len / 3 + usize::from(negative));
    if negative {
        out.push('-');
    }
    for (idx, &b) in bytes.iter().enumerate() {
        if idx > 0 && (len - idx).is_multiple_of(3) {
            out.push(FRENCH_THOUSANDS_SEP);
        }
        out.push(b as char);
    }
    out
}

/// French pluralization helper (`0` and `1` take the singular form: `"0 mot"`, `"1 fichier"`, `"2 fichiers"`).
pub fn plural_fr(n: i64, singular: &str, plural: &str) -> String {
    let word = if n <= 1 { singular } else { plural };
    format!("{} {word}", french_thousands(n))
}

/// Formats a byte size in SI powers of 1000 matching `core/Models.kt` (`Fmt.bytes`).
///
/// Examples: `980.0` -> `"980 o"`, `1500.0` -> `"1,5 Ko"`, `12_300_000.0` -> `"12,3 Mo"`.
pub fn bytes_si(value: f64) -> String {
    let mut v = value;
    let mut i = 0;
    while v >= 1000.0 && i < SI_UNITS.len() - 1 {
        v /= 1000.0;
        i += 1;
    }
    if i == 0 {
        format!("{} {}", v as i64, SI_UNITS[i])
    } else {
        format!("{} {}", french_decimal(v, 1), SI_UNITS[i])
    }
}

/// Formats a byte size in SI powers of 1000 matching `core/preview/Bytes.kt` (`HumanSize.format`).
///
/// Clamps negative values to `0 o` and carries `>= 999.95` up to the next unit so `999_990`
/// displays as `"1,0 Mo"` rather than `"1000,0 Ko"`.
pub fn human_size_si(bytes: i64) -> String {
    if bytes < 1000 {
        return format!("{} o", bytes.max(0));
    }
    let mut v = bytes as f64;
    let mut i = 0;
    while v >= 1000.0 && i < SI_UNITS.len() - 1 {
        v /= 1000.0;
        i += 1;
    }
    if v >= 999.95 && i < SI_UNITS.len() - 1 {
        v /= 1000.0;
        i += 1;
    }
    format!("{} {}", french_decimal(v, 1), SI_UNITS[i])
}

/// Exact byte count grouped by thousands matching `HumanSize.exact`:
/// `"1 octet"`, `"999 octets"`, `"1\u{202F}234\u{202F}567 octets"`.
pub fn human_size_exact(bytes: i64) -> String {
    if bytes == 1 {
        "1 octet".to_string()
    } else {
        format!("{} octets", french_thousands(bytes.max(0)))
    }
}

/// Clock-style duration (`m:ss` or `h:mm:ss`) matching `Fmt.duration` (rounds seconds).
pub fn duration_clock(seconds: f64) -> String {
    let t = seconds.round() as i64;
    format_clock_seconds(t)
}

/// Clock-style duration (`m:ss` or `h:mm:ss`) from milliseconds matching `Memos.duration`
/// (clamps `< 0` to `0` and truncates whole seconds).
pub fn duration_clock_ms(ms: i64) -> String {
    format_clock_seconds(ms.max(0) / 1000)
}

fn format_clock_seconds(total: i64) -> String {
    let h = total / 3600;
    let m = (total % 3600) / 60;
    let s = total % 60;
    if h > 0 {
        format!("{h}:{m:02}:{s:02}")
    } else {
        format!("{m}:{s:02}")
    }
}

/// Transfer speed in SI units matching `Fmt.speed` (`"1,5 Mo/s"`).
pub fn speed_si(bytes_per_sec: f64) -> String {
    format!("{}/s", bytes_si(bytes_per_sec))
}

/// Remaining time formatted as clock duration matching `Fmt.eta`.
pub fn eta(seconds: f64) -> String {
    duration_clock(seconds)
}

/// French view count formatting matching `Fmt.views`.
pub fn views_fr(n: f64) -> String {
    if n >= 1_000_000_000.0 {
        format!("{} Md de vues", french_decimal(n / 1_000_000_000.0, 1))
    } else if n >= 1_000_000.0 {
        format!("{} M de vues", french_decimal(n / 1_000_000.0, 1))
    } else if n >= 1_000.0 {
        format!("{:.0} k vues", n / 1_000.0)
    } else {
        format!("{} vues", n as i64)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn human_sizes_match_bytes_test() {
        assert_eq!("0 o", human_size_si(0));
        assert_eq!("999 o", human_size_si(999));
        assert_eq!("1,0 Ko", human_size_si(1000));
        assert_eq!("1,5 Ko", human_size_si(1500));
        assert_eq!("12,3 Mo", human_size_si(12_300_000));
        assert_eq!("2,1 Go", human_size_si(2_147_483_648));
        assert_eq!("1,0 Mo", human_size_si(999_990));
        assert_eq!("0 o", human_size_si(-5));
    }

    #[test]
    fn exact_sizes_match_bytes_test() {
        assert_eq!("1 octet", human_size_exact(1));
        assert_eq!("999 octets", human_size_exact(999));
        assert_eq!(
            "1\u{202F}234\u{202F}567 octets",
            human_size_exact(1_234_567)
        );
        assert_eq!("0 octets", human_size_exact(0));
        assert_eq!("0 octets", human_size_exact(-42));
    }

    #[test]
    fn bytes_si_and_speed_match_fmt() {
        assert_eq!("0 o", bytes_si(0.0));
        assert_eq!("512 o", bytes_si(512.0));
        assert_eq!("1,5 Ko", bytes_si(1500.0));
        assert_eq!("2,5 Mo/s", speed_si(2_500_000.0));
        assert_eq!("1,0 To", bytes_si(1_000_000_000_000.0));
    }

    #[test]
    fn durations_and_eta() {
        assert_eq!("0:00", duration_clock(0.0));
        assert_eq!("0:07", duration_clock(7.4));
        assert_eq!("0:08", duration_clock(7.6));
        assert_eq!("12:03", duration_clock(723.0));
        assert_eq!("1:02:03", duration_clock(3723.0));
        assert_eq!("0:07", duration_clock_ms(7_400));
        assert_eq!("0:07", duration_clock_ms(7_999));
        assert_eq!("12:03", duration_clock_ms(723_000));
        assert_eq!("1:02:03", duration_clock_ms(3_723_000));
        assert_eq!("0:00", duration_clock_ms(-500));
        assert_eq!("2:05", eta(125.0));
    }

    #[test]
    fn views_and_french_numbers() {
        assert_eq!("42 vues", views_fr(42.0));
        assert_eq!("12 k vues", views_fr(12_400.0));
        assert_eq!("3,4 M de vues", views_fr(3_420_000.0));
        assert_eq!("1,2 Md de vues", views_fr(1_230_000_000.0));
        assert_eq!("1\u{202F}234", french_thousands(1234));
        assert_eq!("-1\u{202F}234", french_thousands(-1234));
        assert_eq!("0 mot", plural_fr(0, "mot", "mots"));
        assert_eq!("1 mot", plural_fr(1, "mot", "mots"));
        assert_eq!("1\u{202F}200 mots", plural_fr(1200, "mot", "mots"));
    }
}
