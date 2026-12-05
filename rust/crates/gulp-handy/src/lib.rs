//! Everyday utility engines for Gulp:
//! - [`bill_split`]: exact integer-cent restaurant bill splitting, tips, rounding, paybacks, and recaps.
//! - [`units`]: 9 unit categories (75 units), cooking ingredient densities, query parsing, and French formatting.
//! - [`level_math`]: bubble-level tilt projection, screen rotation, mode hysteresis, calibration, and smoothing.
//! - [`timers`]: named countdown timers, stopwatch with laps, French duration formatting, and persistence.
//! - [`qr_payload`]: QR payload parsing & draft encoding, scan history, and pure-Rust QR matrix generation.
//! - [`memos`]: voice memo naming, deduplication, sorting, French date/size/duration formatting, and `.wave` metadata.

pub mod bill_split;
pub mod level_math;
pub mod memos;
pub mod qr_payload;
pub mod timers;
pub mod units;

pub use bill_split::{Bill, BillCurrency, BillProblem, Diner, Payback, Share, Split, Tip};
pub use level_math::{Calibration, Gravity, LevelMode, LevelReading, LowPass};
pub use memos::MemoInfo;
pub use qr_payload::{QrDraft, QrHistoryEntry, QrKind, QrMatrix, QrPayload, WifiSecurity};
pub use timers::{Lap, Stopwatch, TimerItem};
pub use units::{Converted, Ingredient, MeasureUnit, Quantity, Query};
