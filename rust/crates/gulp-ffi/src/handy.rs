//! UniFFI bindings for `gulp-handy`: bill splitting, unit conversion, and QR parsing/encoding.

use gulp_handy::{
    bill_split::{self, Bill, BillCurrency, BillProblem, Diner, Tip},
    qr_payload::{self, QrPayload, WifiSecurity},
    units::{self, Ingredient},
};

use crate::FfiError;

/// Currency for bill splitting.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiBillCurrency {
    Euro,
    Dollar,
    Pound,
    Franc,
}

impl From<FfiBillCurrency> for BillCurrency {
    fn from(c: FfiBillCurrency) -> Self {
        match c {
            FfiBillCurrency::Euro => Self::Euro,
            FfiBillCurrency::Dollar => Self::Dollar,
            FfiBillCurrency::Pound => Self::Pound,
            FfiBillCurrency::Franc => Self::Franc,
        }
    }
}

/// Tip specification for a restaurant bill.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiTip {
    None,
    Percent { percent: i32 },
    Amount { cents: i64 },
}

impl From<FfiTip> for Tip {
    fn from(t: FfiTip) -> Self {
        match t {
            FfiTip::None => Self::None,
            FfiTip::Percent { percent } => Self::Percent(percent),
            FfiTip::Amount { cents } => Self::Amount(cents),
        }
    }
}

/// One person at the table.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiDiner {
    pub name: String,
    pub halves: i32,
    pub own_cents: i64,
}

/// Input bill specification.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiBill {
    pub total_cents: i64,
    pub diners: Vec<FfiDiner>,
    pub tip: FfiTip,
    pub round_up: bool,
    pub payer: Option<u32>,
    pub currency: FfiBillCurrency,
}

/// One diner's computed share.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiShare {
    pub name: String,
    pub base_cents: i64,
    pub tip_cents: i64,
    pub cents: i64,
}

/// Reason a bill could not be split yet.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiBillProblem {
    NoTotal,
    NoDiners,
    OwnTooBig,
    NobodyShares,
}

impl From<BillProblem> for FfiBillProblem {
    fn from(p: BillProblem) -> Self {
        match p {
            BillProblem::NoTotal => Self::NoTotal,
            BillProblem::NoDiners => Self::NoDiners,
            BillProblem::OwnTooBig => Self::OwnTooBig,
            BillProblem::NobodyShares => Self::NobodyShares,
        }
    }
}

/// Result of [`bill_split_compute`].
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSplit {
    pub shares: Vec<FfiShare>,
    pub total_cents: i64,
    pub tip_cents: i64,
    pub problem: Option<FfiBillProblem>,
}

/// Cooking ingredient density selector for mass ↔ volume unit conversions.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiIngredient {
    Water,
    Milk,
    Flour,
    Sugar,
    IcingSugar,
    Butter,
    Oil,
    Rice,
    Honey,
    Oats,
    Cocoa,
}

impl From<FfiIngredient> for Ingredient {
    fn from(i: FfiIngredient) -> Self {
        match i {
            FfiIngredient::Water => Self::Water,
            FfiIngredient::Milk => Self::Milk,
            FfiIngredient::Flour => Self::Flour,
            FfiIngredient::Sugar => Self::Sugar,
            FfiIngredient::IcingSugar => Self::IcingSugar,
            FfiIngredient::Butter => Self::Butter,
            FfiIngredient::Oil => Self::Oil,
            FfiIngredient::Rice => Self::Rice,
            FfiIngredient::Honey => Self::Honey,
            FfiIngredient::Oats => Self::Oats,
            FfiIngredient::Cocoa => Self::Cocoa,
        }
    }
}

/// Wi-Fi encryption type parsed from a QR code.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiWifiSecurity {
    Wpa,
    Wep,
    Open,
}

impl From<WifiSecurity> for FfiWifiSecurity {
    fn from(s: WifiSecurity) -> Self {
        match s {
            WifiSecurity::Wpa => Self::Wpa,
            WifiSecurity::Wep => Self::Wep,
            WifiSecurity::Open => Self::Open,
        }
    }
}

/// Structured meaning of a scanned QR code or barcode.
#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum FfiQrPayload {
    Link {
        raw: String,
        url: String,
    },
    Wifi {
        raw: String,
        ssid: String,
        password: String,
        security: FfiWifiSecurity,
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

/// Rendered QR matrix (`size × size` row-major booleans, `true` = dark module).
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiQrMatrix {
    pub size: u32,
    pub cells: Vec<bool>,
    pub strong: bool,
}

#[uniffi::export]
pub fn bill_split_compute(bill: FfiBill) -> FfiSplit {
    let b = Bill {
        total_cents: bill.total_cents,
        diners: bill
            .diners
            .into_iter()
            .map(|d| Diner {
                name: d.name,
                halves: d.halves,
                own_cents: d.own_cents,
            })
            .collect(),
        tip: bill.tip.into(),
        round_up: bill.round_up,
        payer: bill.payer.map(|p| p as usize),
        currency: bill.currency.into(),
    };
    let s = bill_split::split(&b);
    FfiSplit {
        shares: s
            .shares
            .into_iter()
            .map(|sh| FfiShare {
                name: sh.name,
                base_cents: sh.base_cents,
                tip_cents: sh.tip_cents,
                cents: sh.cents,
            })
            .collect(),
        total_cents: s.total_cents,
        tip_cents: s.tip_cents,
        problem: s.problem.map(Into::into),
    }
}

#[uniffi::export]
pub fn units_convert(
    value: f64,
    from_id: String,
    to_id: String,
    ingredient: FfiIngredient,
) -> Result<f64, FfiError> {
    let from = units::unit(&from_id).ok_or_else(|| FfiError::InvalidInput {
        message: format!("unknown source unit: {from_id}"),
    })?;
    let to = units::unit(&to_id).ok_or_else(|| FfiError::InvalidInput {
        message: format!("unknown target unit: {to_id}"),
    })?;
    Ok(units::convert(value, from, to, ingredient.into()))
}

#[uniffi::export]
pub fn qr_parse_payload(raw: String, format: Option<String>) -> FfiQrPayload {
    match QrPayload::parse(&raw, format.as_deref()) {
        QrPayload::Link { raw, url } => FfiQrPayload::Link { raw, url },
        QrPayload::Wifi {
            raw,
            ssid,
            password,
            security,
            hidden,
        } => FfiQrPayload::Wifi {
            raw,
            ssid,
            password,
            security: security.into(),
            hidden,
        },
        QrPayload::Contact {
            raw,
            name,
            phones,
            emails,
            organization,
            url,
        } => FfiQrPayload::Contact {
            raw,
            name,
            phones,
            emails,
            organization,
            url,
        },
        QrPayload::Email {
            raw,
            address,
            subject,
            body,
        } => FfiQrPayload::Email {
            raw,
            address,
            subject,
            body,
        },
        QrPayload::Phone { raw, number } => FfiQrPayload::Phone { raw, number },
        QrPayload::Sms {
            raw,
            number,
            message,
        } => FfiQrPayload::Sms {
            raw,
            number,
            message,
        },
        QrPayload::Geo {
            raw,
            latitude,
            longitude,
        } => FfiQrPayload::Geo {
            raw,
            latitude,
            longitude,
        },
        QrPayload::Product { raw, code, format } => FfiQrPayload::Product { raw, code, format },
        QrPayload::Text { raw } => FfiQrPayload::Text { raw },
    }
}

#[uniffi::export]
pub fn qr_encode_matrix(text: String) -> Option<FfiQrMatrix> {
    qr_payload::encode_qr(&text).map(|m| FfiQrMatrix {
        size: m.size as u32,
        cells: m.cells,
        strong: m.strong,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bill_units_and_qr_work() {
        let s = bill_split_compute(FfiBill {
            total_cents: 6000,
            diners: vec![
                FfiDiner {
                    name: "Alice".into(),
                    halves: 2,
                    own_cents: 0,
                },
                FfiDiner {
                    name: "Bob".into(),
                    halves: 2,
                    own_cents: 0,
                },
            ],
            tip: FfiTip::Percent { percent: 10 },
            round_up: false,
            payer: None,
            currency: FfiBillCurrency::Euro,
        });
        assert!(s.problem.is_none());
        assert_eq!(600, s.tip_cents);
        assert_eq!(3300, s.shares[0].cents);

        let km = units_convert(1500.0, "m".into(), "km".into(), FfiIngredient::Water).unwrap();
        assert!((km - 1.5).abs() < 1e-9);

        let payload = qr_parse_payload("https://example.com".into(), None);
        assert!(matches!(payload, FfiQrPayload::Link { .. }));

        let matrix = qr_encode_matrix("https://gulp.app".into()).unwrap();
        assert!(matrix.size >= 21);
        assert_eq!((matrix.size * matrix.size) as usize, matrix.cells.len());
    }
}
