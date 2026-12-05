//! WhatsApp export parsing, reply/media statistics, chat reader models,
//! direct links, personal link builder, cleaner facts, and status facts for Gulp.

#![allow(clippy::chunks_exact_to_as_chunks)]

pub mod chat_media;
pub mod chat_reader;
pub mod chat_sample;
pub mod chat_stats;
pub mod cleaner_facts;
pub mod direct_number;
pub mod my_link;
pub mod status_facts;
pub mod whatsapp_parser;

pub use chat_media::{
    ChatExportData, ChatPhase, ExportError, MediaFile, MediaRecord, MediaScan, MediaScanner,
    MediaStats, PersonMedia, StickerUse,
};
pub use chat_reader::{ReaderMonth, ReaderRow};
pub use chat_stats::{
    Bucket, ChatStats, DayCount, Gap, PairRow, Period, Person, Refrain, ReplyOptions, ReplyRecord,
    ReplyRow, ReplyStats, TextRecord,
};
pub use cleaner_facts::{
    CleanerReport, DuplicateGroup, MediaFile as CleanerMediaFile, MediaType, TypeShare,
};
pub use direct_number::{Country, CountrySpec, DirectNumber, DirectRecents};
pub use my_link::{MyImageFormat, MyLink};
pub use status_facts::{StatusApp, StatusFilter, StatusKind};
pub use whatsapp_parser::{ChatMessage, Kind, TimeZone};
