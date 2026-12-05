//! UniFFI bindings for `gulp-chat`: direct phone parsing, `wa.me` link builder, and WhatsApp
//! chat parsing & summary statistics.

use gulp_chat::{
    chat_stats::ChatStats,
    direct_number::{self, DirectNumber},
    my_link::{self, MyLink},
    whatsapp_parser,
};

use crate::FfiError;

/// Result of parsing a phone number for WhatsApp direct chat.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum FfiDirectNumber {
    Empty,
    Bad {
        reason: String,
    },
    Ok {
        digits: String,
        pretty: String,
        country_iso: Option<String>,
        maybe_landline: bool,
    },
}

/// Result of building a personal `wa.me` link.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum FfiMyLink {
    Empty,
    Bad {
        reason: String,
    },
    Ready {
        digits: String,
        pretty: String,
        country_iso: Option<String>,
        link: String,
        qr_fits: bool,
        with_logo: bool,
        maybe_landline: bool,
    },
}

/// Participant message count inside [`FfiChatSummary`].
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiChatPersonSummary {
    pub name: String,
    pub messages: u64,
    pub words: u64,
}

/// High-level summary of an analyzed WhatsApp chat export.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiChatSummary {
    pub message_count: u64,
    pub word_count: u64,
    pub media_count: u64,
    pub days: u32,
    pub active_days: u32,
    pub first_ms: i64,
    pub last_ms: i64,
    pub people: Vec<FfiChatPersonSummary>,
    pub stats_json: String,
}

#[uniffi::export]
pub fn direct_number_parse(input: String, country_iso: Option<String>) -> FfiDirectNumber {
    let country = direct_number::default_country(country_iso.as_deref());
    match direct_number::parse(&input, &country) {
        DirectNumber::Empty => FfiDirectNumber::Empty,
        DirectNumber::Bad { reason } => FfiDirectNumber::Bad { reason },
        DirectNumber::Ok {
            digits,
            pretty,
            country,
            maybe_landline,
        } => FfiDirectNumber::Ok {
            digits,
            pretty,
            country_iso: country.map(|c| c.iso),
            maybe_landline,
        },
    }
}

#[uniffi::export]
pub fn my_link_build(number: String, country_iso: Option<String>, message: String) -> FfiMyLink {
    let country = direct_number::default_country(country_iso.as_deref());
    match my_link::build(&number, &country, &message) {
        MyLink::Empty => FfiMyLink::Empty,
        MyLink::Bad { reason } => FfiMyLink::Bad { reason },
        MyLink::Ready {
            digits,
            pretty,
            country,
            link,
            qr_fits,
            with_logo,
            maybe_landline,
        } => FfiMyLink::Ready {
            digits,
            pretty,
            country_iso: country.map(|c| c.iso),
            link,
            qr_fits,
            with_logo,
            maybe_landline,
        },
    }
}

/// Parses a WhatsApp export text and returns the number of messages, or `None` if not recognized.
#[uniffi::export]
pub fn whatsapp_parse_message_count(text: String) -> Option<u64> {
    whatsapp_parser::parse(&text).map(|msgs| msgs.len() as u64)
}

/// Parses a WhatsApp export text and computes full summary statistics + JSON payload.
#[uniffi::export]
pub fn whatsapp_analyze_text(text: String) -> Result<FfiChatSummary, FfiError> {
    let messages = whatsapp_parser::parse(&text).ok_or_else(|| FfiError::ParseError {
        message: "Impossible de reconnaître cet export WhatsApp.".to_string(),
    })?;
    let stats = ChatStats::of(&messages)?;
    let stats_json = stats.to_json()?;
    Ok(FfiChatSummary {
        message_count: stats.messages.len() as u64,
        word_count: stats.words() as u64,
        media_count: stats.media_count() as u64,
        days: stats.days as u32,
        active_days: stats.active_days as u32,
        first_ms: stats.first,
        last_ms: stats.last,
        people: stats
            .people
            .iter()
            .map(|p| FfiChatPersonSummary {
                name: p.name.clone(),
                messages: p.messages as u64,
                words: p.words as u64,
            })
            .collect(),
        stats_json,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn direct_number_and_my_link_work() {
        let parsed = direct_number_parse("06 12 34 56 78".into(), Some("FR".into()));
        assert!(matches!(
            parsed,
            FfiDirectNumber::Ok { ref digits, .. } if digits == "33612345678"
        ));

        let built = my_link_build("06 12 34 56 78".into(), Some("FR".into()), "Bonjour".into());
        assert!(matches!(
            built,
            FfiMyLink::Ready { ref link, .. } if link.starts_with("https://wa.me/33612345678")
        ));
    }

    #[test]
    fn whatsapp_text_analysis_works() {
        let sample = "12/04/2025, 09:10 - Alice: Salut Bob !\n12/04/2025, 09:12 - Bob: Salut Alice, ça va ?\n";
        assert_eq!(Some(2), whatsapp_parse_message_count(sample.into()));
        let summary = whatsapp_analyze_text(sample.into()).unwrap();
        assert_eq!(2, summary.message_count);
        assert_eq!(2, summary.people.len());
        assert!(!summary.stats_json.is_empty());
    }
}
