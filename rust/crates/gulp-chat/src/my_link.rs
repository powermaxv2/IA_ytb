//! Pure `wa.me` personal link and QR payload builder mirroring `core/mylink/MyLink.kt`.

use serde::{Deserialize, Serialize};

use crate::direct_number::{self, Country, DirectNumber};

/// Longest prefilled message kept in UTF-16 code units (matches `MyLinks.MAX_MESSAGE`).
pub const MAX_MESSAGE: usize = 250;

/// Maximum QR code payload length in characters (matches `QrCodec.MAX_CHARS`).
pub const QR_MAX_CHARS: usize = 900;

/// Maximum UTF-8 byte length that keeps the Gulp logo in the middle of the QR code.
pub const LOGO_BYTES: usize = 400;

/// Ready-made prefilled messages matching `MyLinks.QUICK`.
pub const QUICK_MESSAGES: &[&str] = &[
    "Bonjour ! 👋",
    "Bonjour, je vous écris de la part de votre carte.",
    "Bonjour, je voudrais prendre rendez-vous.",
    "Bonjour, je suis intéressé par votre annonce.",
];

/// What the typed number and message produce.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[allow(clippy::large_enum_variant)]
pub enum MyLink {
    /// No number entered yet.
    Empty,
    /// Not a usable number; `reason` is shown under the field.
    Bad { reason: String },
    /// Ready-to-share `wa.me` link and QR fit metadata.
    Ready {
        digits: String,
        pretty: String,
        country: Option<Country>,
        link: String,
        qr_fits: bool,
        with_logo: bool,
        maybe_landline: bool,
    },
}

/// Picture format saved or shared: printable card or standalone QR code.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum MyImageFormat {
    Card,
    Qr,
}

/// Builds a [`MyLink`] from a phone number, chosen country, and optional prefilled message.
pub fn build(number: &str, country: &Country, message: &str) -> MyLink {
    match direct_number::parse(number, country) {
        DirectNumber::Empty => MyLink::Empty,
        DirectNumber::Bad { reason } => MyLink::Bad { reason },
        DirectNumber::Ok {
            digits,
            pretty,
            country,
            maybe_landline,
        } => {
            let cleaned = clean_message(message);
            let url = direct_number::link(&digits, &cleaned);
            let qr_fits = url.encode_utf16().count() <= QR_MAX_CHARS;
            let with_logo = url.len() <= LOGO_BYTES;
            MyLink::Ready {
                digits,
                pretty,
                country,
                link: url,
                qr_fits,
                with_logo,
                maybe_landline,
            }
        }
    }
}

/// Trims and caps `message` at [`MAX_MESSAGE`] UTF-16 code units without splitting surrogate pairs.
pub fn clean_message(message: &str) -> String {
    direct_number::take_utf16_prefix(message.trim(), MAX_MESSAGE)
}

/// Share text sent by `"Partager le lien"`.
pub fn share_text(link: &str) -> String {
    format!("Écris-moi sur WhatsApp :\n{link}")
}

/// Short link printed under the QR code (`"wa.me/33612345678"`).
pub fn short_link(digits: &str) -> String {
    format!("wa.me/{digits}")
}

/// Output image file name incorporating the last 4 digits of the phone number.
pub fn file_name(digits: &str, format: MyImageFormat) -> String {
    let chars: Vec<char> = digits.chars().collect();
    let start = chars.len().saturating_sub(4);
    let end: String = chars[start..].iter().collect();
    match format {
        MyImageFormat::Card => format!("gulp-mon-whatsapp-{end}.png"),
        MyImageFormat::Qr => format!("gulp-qr-whatsapp-{end}.png"),
    }
}

/// Restores saved international digits as `"+digits"` (or `""` if invalid).
pub fn restore(saved_digits: Option<&str>) -> String {
    let digits = saved_digits.unwrap_or("").trim();
    if (8..=15).contains(&digits.len()) && digits.bytes().all(|b| b.is_ascii_digit()) {
        format!("+{digits}")
    } else {
        String::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::direct_number::{country_by_iso, france};

    fn ready(
        number: &str,
        message: &str,
        country: &Country,
    ) -> (String, String, Option<Country>, String, bool, bool, bool) {
        match build(number, country, message) {
            MyLink::Ready {
                digits,
                pretty,
                country,
                link,
                qr_fits,
                with_logo,
                maybe_landline,
            } => (
                digits,
                pretty,
                country,
                link,
                qr_fits,
                with_logo,
                maybe_landline,
            ),
            other => panic!("expected Ready, got {other:?}"),
        }
    }

    #[test]
    fn a_number_gives_its_wa_me_link() {
        let fr = france();
        let (digits, pretty, country, link, qr_fits, with_logo, _) =
            ready("06 12 34 56 78", "", &fr);
        assert_eq!("33612345678", digits);
        assert_eq!("+33 6 12 34 56 78", pretty);
        assert_eq!("https://wa.me/33612345678", link);
        assert_eq!(Some("France"), country.as_ref().map(|c| c.name.as_str()));
        assert!(qr_fits);
        assert!(with_logo);
    }

    #[test]
    fn the_message_is_in_the_link() {
        let fr = france();
        let (_, _, _, link, qr_fits, _, _) = ready(
            "+32 470 12 34 56",
            "  Bonjour, je voudrais prendre rendez-vous.  ",
            &fr,
        );
        assert_eq!(
            "https://wa.me/32470123456?text=Bonjour%2C%20je%20voudrais%20prendre%20rendez-vous.",
            link
        );
        assert!(qr_fits);
    }

    #[test]
    fn empty_and_bad_numbers() {
        let fr = france();
        assert_eq!(MyLink::Empty, build("  ", &fr, "Bonjour"));
        match build("06 12", &fr, "") {
            MyLink::Bad { reason } => assert!(reason.contains("10 chiffres"), "{reason}"),
            other => panic!("expected Bad, got {other:?}"),
        }
    }

    #[test]
    fn messages_are_cut_and_always_fit_the_code() {
        let fr = france();
        assert_eq!(
            MAX_MESSAGE,
            clean_message(&"a".repeat(1_000)).encode_utf16().count()
        );
        // An emoji is never cut in half (UTF-16 surrogate pair stays intact).
        let odd_input = format!("a{}", "😀".repeat(200));
        let odd = clean_message(&odd_input);
        assert_eq!(MAX_MESSAGE - 1, odd.encode_utf16().count());
        assert_eq!(Some('😀'), odd.chars().last());
        // Emoji-only (12 encoded chars each): link works but is too long for a QR code.
        let (_, _, _, _, qr_fits, with_logo, _) = ready("0612345678", &"😀".repeat(400), &fr);
        assert!(!with_logo);
        assert!(!qr_fits);
        // Every quick message keeps the logo.
        for msg in QUICK_MESSAGES {
            assert!(
                ready("0612345678", msg, &fr).5,
                "quick message should fit with logo: {msg}"
            );
        }
    }

    #[test]
    fn long_plain_messages_still_make_a_code() {
        let fr = france();
        let (_, _, _, link, qr_fits, _, _) = ready("0612345678", &"Bonjour ".repeat(40), &fr);
        assert!(qr_fits);
        assert!(link.len() <= QR_MAX_CHARS);
    }

    #[test]
    fn saved_number_comes_back_whatever_the_country() {
        let fr = france();
        let be = country_by_iso(Some("BE")).unwrap();
        let saved = ready("06 12 34 56 78", "", &fr).0;
        let again = restore(Some(&saved));
        assert_eq!("+33612345678", again);
        assert_eq!(saved, ready(&again, "", &be).0);
        assert_eq!("", restore(None));
        assert_eq!("", restore(Some("abc")));
        assert_eq!("", restore(Some("123")));
    }

    #[test]
    fn share_text_and_names() {
        assert_eq!(
            "Écris-moi sur WhatsApp :\nhttps://wa.me/33612345678",
            share_text("https://wa.me/33612345678")
        );
        assert_eq!("wa.me/33612345678", short_link("33612345678"));
        assert_eq!(
            "gulp-mon-whatsapp-5678.png",
            file_name("33612345678", MyImageFormat::Card)
        );
        assert_eq!(
            "gulp-qr-whatsapp-5678.png",
            file_name("33612345678", MyImageFormat::Qr)
        );
    }

    #[test]
    fn landlines_are_flagged() {
        let fr = france();
        assert!(ready("01 23 45 67 89", "", &fr).6);
        assert!(!ready("07 12 34 56 78", "", &fr).6);
    }
}
