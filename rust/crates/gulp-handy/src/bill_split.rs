//! Restaurant bill splitting with exact integer-cent arithmetic, tips, personal orders,
//! rounding, paybacks, and French group recap formatting.
//!
//! Mirrors `core/bill/BillSplit.kt`.

use std::fmt;

use gulp_foundation::fmt::french_thousands;
use serde::{Deserialize, Serialize};

/// Maximum number of diners supported in a bill split.
pub const MAX_DINERS: usize = 20;

/// Maximum shared weight per diner, expressed in half-parts (2 = 1 part, 20 = 10 parts).
pub const MAX_HALVES: i32 = 20;

/// Maximum amount supported in cents (1 000 000 in the currency).
pub const MAX_CENTS: i64 = 100_000_000;

/// Tip percentage presets offered in the UI.
pub const TIP_PERCENTS: &[i32] = &[0, 5, 10, 15, 20];

/// Currency offered by the bill splitter (`suffix() == true` formats `"12,50 €"`, `false` `"$12,50"`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
pub enum BillCurrency {
    #[default]
    Euro,
    Dollar,
    Pound,
    Franc,
}

impl BillCurrency {
    /// Currency symbol or code.
    pub const fn symbol(self) -> &'static str {
        match self {
            Self::Euro => "€",
            Self::Dollar => "$",
            Self::Pound => "£",
            Self::Franc => "CHF",
        }
    }

    /// Whether the symbol is placed after the formatted number with a separating space.
    pub const fn suffix(self) -> bool {
        match self {
            Self::Euro | Self::Franc => true,
            Self::Dollar | Self::Pound => false,
        }
    }
}

/// How the tip is specified: none, a percentage of the bill, or a fixed cent amount.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
pub enum Tip {
    #[default]
    None,
    Percent(i32),
    Amount(i64),
}

/// One person at the table.
///
/// `halves` is their weight in the shared remainder (`2` = 1 part, `1` = ½ part, `4` = 2 parts, `0` = shares nothing).
/// `own_cents` is what they ordered alone and pay exclusively.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Diner {
    pub name: String,
    pub halves: i32,
    pub own_cents: i64,
}

impl Diner {
    /// Creates a diner with one standard share (`halves = 2`) and no personal order (`own_cents = 0`).
    pub fn new(name: impl Into<String>) -> Self {
        Self {
            name: name.into(),
            halves: 2,
            own_cents: 0,
        }
    }
}

/// Complete bill specification: receipt subtotal (tip excluded), diners, tip, rounding, payer, currency.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Bill {
    pub total_cents: i64,
    pub diners: Vec<Diner>,
    pub tip: Tip,
    /// Round each share up to the next whole unit (1 €); extra cents go into the tip.
    pub round_up: bool,
    /// Index in `diners` of the person who paid the whole bill.
    pub payer: Option<usize>,
    pub currency: BillCurrency,
}

impl Bill {
    /// Creates a bill with default options (no tip, no round-up, no payer, Euro).
    pub fn new(total_cents: i64, diners: Vec<Diner>) -> Self {
        Self {
            total_cents,
            diners,
            tip: Tip::None,
            round_up: false,
            payer: None,
            currency: BillCurrency::Euro,
        }
    }
}

/// What one person pays: `base_cents` of the bill, `tip_cents` of tip (rounding included), and `cents` total.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Share {
    pub name: String,
    pub base_cents: i64,
    pub tip_cents: i64,
    pub cents: i64,
}

/// Reason why a [`Bill`] cannot be split yet.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum BillProblem {
    NoTotal,
    NoDiners,
    OwnTooBig,
    NobodyShares,
}

impl BillProblem {
    /// French user-facing error message matching `BillProblem.message`.
    pub const fn message(self) -> &'static str {
        match self {
            Self::NoTotal => "Écris le montant de l'addition.",
            Self::NoDiners => "Ajoute au moins une personne.",
            Self::OwnTooBig => "Les commandes perso dépassent l'addition.",
            Self::NobodyShares => {
                "Le reste n'est partagé par personne : donne au moins une part à quelqu'un."
            }
        }
    }
}

impl fmt::Display for BillProblem {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.message())
    }
}

/// Result of splitting a [`Bill`]: ordered per-diner shares or the [`BillProblem`] preventing the split.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Split {
    pub shares: Vec<Share>,
    pub total_cents: i64,
    pub tip_cents: i64,
    pub problem: Option<BillProblem>,
}

impl Split {
    /// Total paid across all diners (bill + tip, including any round-up extra).
    pub const fn grand_cents(&self) -> i64 {
        self.total_cents + self.tip_cents
    }

    /// Returns `true` when the bill split succeeded without a [`BillProblem`].
    pub const fn ok(&self) -> bool {
        self.problem.is_none()
    }
}

/// Reimbursement transfer: `from` owes `cents` to `to`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Payback {
    pub from: String,
    pub to: String,
    pub cents: i64,
}

/// Splits `bill` down to the exact cent using largest-remainder allocation.
pub fn split(bill: &Bill) -> Split {
    let total = bill.total_cents;
    let diners = &bill.diners;

    let own_sum: i128 = diners.iter().map(|d| i128::from(d.own_cents.max(0))).sum();
    let halves_sum: i128 = diners.iter().map(|d| i128::from(d.halves.max(0))).sum();

    let problem = if total <= 0 {
        Some(BillProblem::NoTotal)
    } else if diners.is_empty() {
        Some(BillProblem::NoDiners)
    } else if own_sum > i128::from(total) {
        Some(BillProblem::OwnTooBig)
    } else if halves_sum == 0 && i128::from(total) > own_sum {
        Some(BillProblem::NobodyShares)
    } else {
        None
    };

    if let Some(problem) = problem {
        return Split {
            shares: Vec::new(),
            total_cents: total.max(0),
            tip_cents: 0,
            problem: Some(problem),
        };
    }

    let own: Vec<i128> = diners
        .iter()
        .map(|d| i128::from(d.own_cents.max(0)))
        .collect();
    let halves: Vec<i128> = diners.iter().map(|d| i128::from(d.halves.max(0))).collect();
    let shared = i128::from(total) - own_sum;
    // Halves only matter when something is shared; nobody sharing an empty rest is fine.
    let weight = halves_sum.max(1);

    // Exact part of the bill for each diner: (own * W + shared * halves) / W.
    let base_numerators: Vec<i128> = diners
        .iter()
        .enumerate()
        .map(|(i, _)| own[i] * weight + shared * halves[i])
        .collect();
    let base = allocate(&base_numerators, weight, total);

    let tip = tip_cents(bill.tip, total);
    let paid = if tip == 0 {
        base.clone()
    } else {
        let grand = i128::from(total) + i128::from(tip);
        let paid_numerators: Vec<i128> = base_numerators.iter().map(|&n| n * grand).collect();
        allocate(&paid_numerators, weight * i128::from(total), total + tip)
    };
    let rounded: Vec<i64> = if bill.round_up {
        paid.iter().map(|&c| round_up_to_unit(c)).collect()
    } else {
        paid
    };
    let shares: Vec<Share> = diners
        .iter()
        .enumerate()
        .map(|(i, d)| Share {
            name: d.name.clone(),
            base_cents: base[i],
            tip_cents: rounded[i] - base[i],
            cents: rounded[i],
        })
        .collect();
    let rounded_sum: i64 = rounded.iter().sum();

    Split {
        shares,
        total_cents: total,
        tip_cents: rounded_sum - total,
        problem: None,
    }
}

/// Computes the tip in cents for a bill of `total` cents.
pub fn tip_cents(tip: Tip, total: i64) -> i64 {
    match tip {
        Tip::None => 0,
        Tip::Percent(p) => ((i128::from(total) * i128::from(p.clamp(0, 100)) + 50) / 100) as i64,
        Tip::Amount(c) => c.clamp(0, MAX_CENTS),
    }
}

/// Computes who reimburses `bill.payer`; empty without a valid payer or when the split failed.
pub fn paybacks(bill: &Bill, split: &Split) -> Vec<Payback> {
    let Some(payer) = bill.payer else {
        return Vec::new();
    };
    if !split.ok() || payer >= split.shares.len() || payer >= bill.diners.len() {
        return Vec::new();
    }
    let to = display_name(&bill.diners[payer].name, payer);
    split
        .shares
        .iter()
        .enumerate()
        .filter_map(|(i, share)| {
            if i == payer || share.cents <= 0 {
                None
            } else {
                Some(Payback {
                    from: display_name(&share.name, i),
                    to: to.clone(),
                    cents: share.cents,
                })
            }
        })
        .collect()
}

/// Largest-remainder allocation of `numerators / denominator` summing exactly to `sum`.
///
/// Ties on remainder are broken by earlier index.
pub(crate) fn allocate(numerators: &[i128], denominator: i128, sum: i64) -> Vec<i64> {
    let mut result: Vec<i64> = numerators
        .iter()
        .map(|&n| (n / denominator) as i64)
        .collect();
    let mut left = sum - result.iter().sum::<i64>();
    let mut order: Vec<usize> = (0..numerators.len()).collect();
    order.sort_by(|&a, &b| {
        let rem_a = numerators[a] % denominator;
        let rem_b = numerators[b] % denominator;
        rem_b.cmp(&rem_a).then_with(|| a.cmp(&b))
    });
    for i in order {
        if left <= 0 {
            break;
        }
        result[i] += 1;
        left -= 1;
    }
    result
}

const fn round_up_to_unit(cents: i64) -> i64 {
    (cents + 99) / 100 * 100
}

/// Returns the trimmed diner name, or `"Personne {index + 1}"` when blank.
pub fn display_name(name: &str, index: usize) -> String {
    let trimmed = name.trim();
    if trimmed.is_empty() {
        format!("Personne {}", index + 1)
    } else {
        trimmed.to_string()
    }
}

/// Parses `"86"`, `"86,5"`, `"86.50"`, `"1 234,90 €"` into cents, or `None` if invalid or `> MAX_CENTS`.
pub fn parse_amount(text: &str) -> Option<i64> {
    let filtered: String = text
        .chars()
        .filter(|&c| {
            !(c.is_whitespace()
                || c == '\u{00A0}'
                || c == '\u{202F}'
                || matches!(c, '€' | '$' | '£'))
        })
        .collect();
    let clean = filtered.strip_suffix("CHF").unwrap_or(&filtered);
    let clean = clean.strip_prefix("CHF").unwrap_or(clean);
    if clean.is_empty() {
        return None;
    }

    let (units_str, dec_str) = match clean.find(['.', ',']) {
        Some(sep) => (&clean[..sep], Some(&clean[sep + 1..])),
        None => (clean, None),
    };

    if units_str.is_empty() || units_str.len() > 7 || !units_str.bytes().all(|b| b.is_ascii_digit())
    {
        return None;
    }

    let dec_cents: i64 = match dec_str {
        None => 0,
        Some(d) => {
            if d.len() > 2 || !d.bytes().all(|b| b.is_ascii_digit()) {
                return None;
            }
            match d.len() {
                0 => 0,
                1 => d.parse::<i64>().ok()? * 10,
                2 => d.parse::<i64>().ok()?,
                _ => return None,
            }
        }
    };

    let units: i64 = units_str.parse().ok()?;
    let cents = units * 100 + dec_cents;
    (cents <= MAX_CENTS).then_some(cents)
}

/// Formats cents in French style (`2340` -> `"23,40 €"` or `"$23,40"`), grouping thousands with `\u{202F}`.
pub fn format(cents: i64, currency: BillCurrency) -> String {
    let sign = if cents < 0 { "-" } else { "" };
    let abs = cents.unsigned_abs();
    let units = french_thousands((abs / 100) as i64);
    let number = format!("{units},{:02}", abs % 100);
    if currency.suffix() {
        format!("{sign}{number} {}", currency.symbol())
    } else {
        format!("{sign}{}{number}", currency.symbol())
    }
}

/// Formats a half-part weight as `"½"`, `"1"`, `"1½"`, `"2"`, etc.
pub fn parts_text(halves: i32) -> String {
    let whole = halves / 2;
    let half = halves % 2 == 1;
    if half && whole == 0 {
        "½".to_string()
    } else if half {
        format!("{whole}½")
    } else {
        whole.to_string()
    }
}

/// Produces the French group chat recap for `bill` and `split` (empty string when `!split.ok()`).
pub fn recap(bill: &Bill, split: &Split) -> String {
    if !split.ok() {
        return String::new();
    }
    let c = bill.currency;
    let mut lines: Vec<String> = Vec::new();
    let tip = split.tip_cents;
    if tip > 0 {
        let label = match bill.tip {
            Tip::Percent(p) if !bill.round_up => format!(" {p} %"),
            _ => String::new(),
        };
        lines.push(format!(
            "🧾 Addition : {} + pourboire{label} {} = {}",
            format(split.total_cents, c),
            format(tip, c),
            format(split.grand_cents(), c),
        ));
    } else {
        lines.push(format!("🧾 Addition : {}", format(split.total_cents, c)));
    }
    lines.push(String::new());

    for (i, share) in split.shares.iter().enumerate() {
        let d = &bill.diners[i];
        let mut notes: Vec<String> = Vec::new();
        if d.halves != 2 {
            let pt = parts_text(d.halves);
            if d.halves <= 2 {
                notes.push(format!("{pt} part"));
            } else {
                notes.push(format!("{pt} parts"));
            }
        }
        if d.own_cents > 0 {
            notes.push(format!("dont {} perso", format(d.own_cents, c)));
        }
        let note = if notes.is_empty() {
            String::new()
        } else {
            format!(" ({})", notes.join(", "))
        };
        lines.push(format!(
            "• {} : {}{note}",
            display_name(&share.name, i),
            format(share.cents, c),
        ));
    }

    let back = paybacks(bill, split);
    if !back.is_empty() {
        lines.push(String::new());
        lines.push(format!("💸 {} a tout payé :", back[0].to));
        for p in back {
            lines.push(format!("{} → {} : {}", p.from, p.to, format(p.cents, c)));
        }
    }

    lines.join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn people(names: &[&str]) -> Vec<Diner> {
        names.iter().map(|&n| Diner::new(n)).collect()
    }

    #[test]
    fn equal_split_adds_up_to_the_cent() {
        let s = split(&Bill::new(10_000, people(&["Léa", "Tom", "Inès"])));
        assert!(s.ok());
        assert_eq!(
            vec![3334, 3333, 3333],
            s.shares.iter().map(|sh| sh.cents).collect::<Vec<_>>()
        );
        assert_eq!(10_000, s.shares.iter().map(|sh| sh.cents).sum::<i64>());
        assert_eq!(0, s.tip_cents);
    }

    #[test]
    fn percent_tip_is_shared_like_the_bill() {
        let mut bill = Bill::new(8_600, people(&["A", "B"]));
        bill.tip = Tip::Percent(10);
        let s = split(&bill);
        assert_eq!(860, s.tip_cents);
        assert_eq!(9_460, s.grand_cents());
        assert_eq!(
            vec![4730, 4730],
            s.shares.iter().map(|sh| sh.cents).collect::<Vec<_>>()
        );
        assert_eq!(
            vec![430, 430],
            s.shares.iter().map(|sh| sh.tip_cents).collect::<Vec<_>>()
        );
    }

    #[test]
    fn amount_tip() {
        let mut bill = Bill::new(5_000, people(&["A", "B", "C"]));
        bill.tip = Tip::Amount(500);
        let s = split(&bill);
        assert_eq!(5_500, s.grand_cents());
        assert_eq!(5_500, s.shares.iter().map(|sh| sh.cents).sum::<i64>());
        assert_eq!(
            vec![1834, 1833, 1833],
            s.shares.iter().map(|sh| sh.cents).collect::<Vec<_>>()
        );
    }

    #[test]
    fn different_parts() {
        let diners = vec![
            Diner {
                name: "Ogre".into(),
                halves: 4,
                own_cents: 0,
            },
            Diner::new("Moi"),
            Diner {
                name: "Petit".into(),
                halves: 1,
                own_cents: 0,
            },
        ];
        let s = split(&Bill::new(7_000, diners));
        assert_eq!(
            vec![4000, 2000, 1000],
            s.shares.iter().map(|sh| sh.cents).collect::<Vec<_>>()
        );
    }

    #[test]
    fn own_orders_are_paid_by_their_owner_only() {
        let diners = vec![
            Diner::new("Léa"),
            Diner {
                name: "Tom".into(),
                halves: 2,
                own_cents: 3_000,
            },
            Diner::new("Inès"),
        ];
        let mut bill = Bill::new(9_000, diners);
        bill.tip = Tip::Percent(10);
        let s = split(&bill);
        assert_eq!(
            vec![2000, 5000, 2000],
            s.shares.iter().map(|sh| sh.base_cents).collect::<Vec<_>>()
        );
        assert_eq!(
            vec![2200, 5500, 2200],
            s.shares.iter().map(|sh| sh.cents).collect::<Vec<_>>()
        );
    }

    #[test]
    fn someone_who_only_had_their_own_order() {
        let diners = vec![
            Diner {
                name: "Café".into(),
                halves: 0,
                own_cents: 250,
            },
            Diner::new("A"),
            Diner::new("B"),
        ];
        let s = split(&Bill::new(4_250, diners));
        assert_eq!(
            vec![250, 2000, 2000],
            s.shares.iter().map(|sh| sh.cents).collect::<Vec<_>>()
        );
    }

    #[test]
    fn rounding_up_puts_the_extra_in_the_tip() {
        let mut bill = Bill::new(10_000, people(&["A", "B", "C"]));
        bill.round_up = true;
        let s = split(&bill);
        assert_eq!(
            vec![3400, 3400, 3400],
            s.shares.iter().map(|sh| sh.cents).collect::<Vec<_>>()
        );
        assert_eq!(200, s.tip_cents);
        assert_eq!(10_200, s.grand_cents());
    }

    #[test]
    fn problems() {
        assert_eq!(
            Some(BillProblem::NoTotal),
            split(&Bill::new(0, people(&["A"]))).problem
        );
        assert_eq!(
            Some(BillProblem::NoDiners),
            split(&Bill::new(1_000, Vec::new())).problem
        );
        assert_eq!(
            Some(BillProblem::OwnTooBig),
            split(&Bill::new(
                1_000,
                vec![Diner {
                    name: "A".into(),
                    halves: 2,
                    own_cents: 1_500,
                }]
            ))
            .problem
        );
        assert_eq!(
            Some(BillProblem::NobodyShares),
            split(&Bill::new(
                1_000,
                vec![Diner {
                    name: "A".into(),
                    halves: 0,
                    own_cents: 0,
                }]
            ))
            .problem
        );
        // Everything ordered alone: nothing left to share, no part needed.
        assert_eq!(
            None,
            split(&Bill::new(
                1_000,
                vec![Diner {
                    name: "A".into(),
                    halves: 0,
                    own_cents: 1_000,
                }]
            ))
            .problem
        );
    }

    #[test]
    fn paybacks_to_the_payer() {
        let mut bill = Bill::new(9_000, people(&["Léa", "Tom", ""]));
        bill.payer = Some(0);
        let s = split(&bill);
        let back = paybacks(&bill, &s);
        assert_eq!(
            vec![
                Payback {
                    from: "Tom".into(),
                    to: "Léa".into(),
                    cents: 3000,
                },
                Payback {
                    from: "Personne 3".into(),
                    to: "Léa".into(),
                    cents: 3000,
                },
            ],
            back
        );
        bill.payer = None;
        assert!(paybacks(&bill, &s).is_empty());
    }

    #[test]
    fn parse_amounts() {
        assert_eq!(Some(8_600), parse_amount("86"));
        assert_eq!(Some(8_650), parse_amount("86,5"));
        assert_eq!(Some(8_650), parse_amount("86.50"));
        assert_eq!(Some(123_490), parse_amount("1 234,90 €"));
        assert_eq!(Some(1_000), parse_amount("10,"));
        assert_eq!(Some(1_250), parse_amount("CHF 12.50"));
        assert_eq!(Some(1_250), parse_amount("12,50 CHF"));
        assert_eq!(None, parse_amount(""));
        assert_eq!(None, parse_amount("12,345"));
        assert_eq!(None, parse_amount("abc"));
        assert_eq!(None, parse_amount("9999999"));
    }

    #[test]
    fn formats() {
        assert_eq!("23,40 €", format(2_340, BillCurrency::Euro));
        assert_eq!("0,05 €", format(5, BillCurrency::Euro));
        assert_eq!("1\u{202F}234,00 €", format(123_400, BillCurrency::Euro));
        assert_eq!("$23,40", format(2_340, BillCurrency::Dollar));
        assert_eq!("£23,40", format(2_340, BillCurrency::Pound));
        assert_eq!("12,00 CHF", format(1_200, BillCurrency::Franc));
        assert_eq!(
            vec!["½", "1", "1½", "2"],
            [1, 2, 3, 4].into_iter().map(parts_text).collect::<Vec<_>>()
        );
    }

    #[test]
    fn recap_for_the_group() {
        let mut bill = Bill::new(
            9_000,
            vec![
                Diner::new("Léa"),
                Diner {
                    name: "Tom".into(),
                    halves: 2,
                    own_cents: 3_000,
                },
                Diner {
                    name: "Inès".into(),
                    halves: 1,
                    own_cents: 0,
                },
            ],
        );
        bill.tip = Tip::Percent(10);
        bill.payer = Some(0);
        let text = recap(&bill, &split(&bill));
        assert!(
            text.starts_with("🧾 Addition : 90,00 € + pourboire 10 % 9,00 € = 99,00 €"),
            "{text}"
        );
        assert!(
            text.contains("• Tom : ") && text.contains("dont 30,00 € perso"),
            "{text}"
        );
        assert!(
            text.contains("• Inès : ") && text.contains("(½ part)"),
            "{text}"
        );
        assert!(text.contains("Tom → Léa : "), "{text}");
    }

    #[test]
    fn many_people_and_odd_amounts_never_lose_a_cent() {
        for n in 1..=MAX_DINERS {
            for total in [1_i64, 99, 10_001, 123_457, MAX_CENTS] {
                let diners: Vec<Diner> = (0..n)
                    .map(|i| Diner {
                        name: format!("P{i}"),
                        halves: 1 + (i % 4) as i32,
                        own_cents: if i == 0 { total / 5 } else { 0 },
                    })
                    .collect();
                for tip in [Tip::None, Tip::Percent(15), Tip::Amount(333)] {
                    let mut bill = Bill::new(total, diners.clone());
                    bill.tip = tip;
                    let s = split(&bill);
                    assert_eq!(
                        s.grand_cents(),
                        s.shares.iter().map(|sh| sh.cents).sum::<i64>()
                    );
                    assert_eq!(total, s.shares.iter().map(|sh| sh.base_cents).sum::<i64>());
                    // Two separate roundings: a tip share can only be off by the one cent left over.
                    assert!(s.shares.iter().all(|sh| sh.tip_cents >= -1));
                }
            }
        }
    }
}
