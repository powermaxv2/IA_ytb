//! Quick reply `{variable}` template engine and persistence mirroring `core/quickreply/QuickReplies.kt`.

use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

use regex::Regex;
use serde::{Deserialize, Serialize};

use crate::unicode_util::{civil_from_days, days_from_civil, strip_accents, weekday_mon0};

pub const MAX_COUNT: usize = 60;
pub const MAX_TEXT: usize = 1_000;
pub const MAX_TITLE: usize = 40;

/// Suggested automatic variables shown as chips in the editor.
pub const AUTO_VARS: &[&str] = &["heure", "heure+15", "jour", "date", "bonjour"];

/// Suggested user-prompted variables shown as chips in the editor.
pub const SUGGESTED_VARS: &[&str] = &["prénom", "lieu"];

const WEEKDAYS_FR: [&str; 7] = [
    "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche",
];

const MONTHS_FR: [&str; 12] = [
    "janvier",
    "février",
    "mars",
    "avril",
    "mai",
    "juin",
    "juillet",
    "août",
    "septembre",
    "octobre",
    "novembre",
    "décembre",
];

/// Local calendar date and time used for expanding `{heure}`, `{jour}`, `{date}`, `{bonjour}`, `{demain}`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct SimpleDateTime {
    pub year: i32,
    pub month: u8,
    pub day: u8,
    pub hour: u8,
    pub minute: u8,
}

impl SimpleDateTime {
    pub fn new(year: i32, month: u8, day: u8, hour: u8, minute: u8) -> Self {
        Self {
            year,
            month,
            day,
            hour,
            minute,
        }
    }

    pub fn add_minutes(self, delta_minutes: i64) -> Self {
        let total_minutes = days_from_civil(self.year, self.month, self.day) * 1440
            + i64::from(self.hour) * 60
            + i64::from(self.minute)
            + delta_minutes;
        let days = total_minutes.div_euclid(1440);
        let rem = total_minutes.rem_euclid(1440) as u32;
        let (year, month, day) = civil_from_days(days);
        Self {
            year,
            month,
            day,
            hour: (rem / 60) as u8,
            minute: (rem % 60) as u8,
        }
    }

    pub fn add_days(self, delta_days: i64) -> Self {
        let days = days_from_civil(self.year, self.month, self.day) + delta_days;
        let (year, month, day) = civil_from_days(days);
        Self {
            year,
            month,
            day,
            hour: self.hour,
            minute: self.minute,
        }
    }

    fn weekday_fr(self) -> &'static str {
        WEEKDAYS_FR[weekday_mon0(days_from_civil(self.year, self.month, self.day))]
    }

    fn month_fr(self) -> &'static str {
        MONTHS_FR[(self.month.clamp(1, 12) - 1) as usize]
    }
}

/// One saved quick reply message.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QuickReply {
    pub id: i64,
    pub title: String,
    pub text: String,
}

/// One `{variable}` placeholder found in a template.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QuickVar {
    pub name: String,
    pub key: String,
    pub auto: bool,
}

/// One highlighted span returned by [`pieces`].
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QuickPiece {
    pub text: String,
    pub variable: Option<QuickVar>,
    pub filled: bool,
}

fn token_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"\{([^{}\n]{1,24})\}").expect("valid token regex"))
}

fn time_shift_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^heure\s*([+-])\s*(\d{1,3})$").expect("valid shift regex"))
}

/// Folds accents, lowercases, and trims whitespace (`"Prénom "` -> `"prenom"`).
pub fn fold(text: &str) -> String {
    strip_accents(text).to_lowercase().trim().to_string()
}

fn format_hour(dt: SimpleDateTime) -> String {
    format!("{}h{:02}", dt.hour, dt.minute)
}

/// Evaluates an automatic variable key at `now`, returning `None` if not an auto variable.
pub fn auto_value(key: &str, now: SimpleDateTime) -> Option<String> {
    match key {
        "heure" => Some(format_hour(now)),
        "jour" => Some(now.weekday_fr().to_string()),
        "date" => Some(format!("{} {}", now.day, now.month_fr())),
        "bonjour" => Some(if (5..=17).contains(&now.hour) {
            "Bonjour".to_string()
        } else {
            "Bonsoir".to_string()
        }),
        "demain" => Some(now.add_days(1).weekday_fr().to_string()),
        _ => time_shift_regex().captures(key).and_then(|caps| {
            let mins: i64 = caps.get(2)?.as_str().parse().ok()?;
            let delta = if caps.get(1)?.as_str() == "+" {
                mins
            } else {
                -mins
            };
            Some(format_hour(now.add_minutes(delta)))
        }),
    }
}

fn is_auto(key: &str) -> bool {
    auto_value(key, SimpleDateTime::new(2000, 1, 1, 12, 0)).is_some()
}

/// Lists all unique `{variables}` of `text` in reading order (deduplicated by folded key).
pub fn vars_of(text: &str) -> Vec<QuickVar> {
    let mut seen = HashSet::new();
    let mut out = Vec::new();
    for caps in token_regex().captures_iter(text) {
        let name = caps[1].trim();
        if name.is_empty() {
            continue;
        }
        let key = fold(name);
        if seen.insert(key.clone()) {
            let auto = is_auto(&key);
            out.push(QuickVar {
                name: name.to_string(),
                key,
                auto,
            });
        }
    }
    out
}

/// Variables in `text` that must be supplied by the user.
pub fn asked_vars(text: &str) -> Vec<QuickVar> {
    vars_of(text).into_iter().filter(|v| !v.auto).collect()
}

/// Asked variables in `text` missing a non-blank value in `values` (folded keys).
pub fn missing_vars(text: &str, values: &HashMap<String, String>) -> Vec<QuickVar> {
    asked_vars(text)
        .into_iter()
        .filter(|v| {
            values
                .get(&v.key)
                .map(|s| s.trim().is_empty())
                .unwrap_or(true)
        })
        .collect()
}

/// Replaces automatic and supplied variables in `text`, leaving missing variables untouched.
pub fn fill(text: &str, values: &HashMap<String, String>, now: SimpleDateTime) -> String {
    token_regex()
        .replace_all(text, |caps: &regex::Captures<'_>| {
            let key = fold(caps[1].trim());
            if let Some(auto) = auto_value(&key, now) {
                return auto;
            }
            if let Some(given) = values.get(&key).map(|v| v.trim()).filter(|v| !v.is_empty()) {
                return given.to_string();
            }
            caps[0].to_string()
        })
        .into_owned()
}

/// Splits `text` into plain and variable [`QuickPiece`] segments for highlighted rendering.
pub fn pieces(
    text: &str,
    values: &HashMap<String, String>,
    now: SimpleDateTime,
) -> Vec<QuickPiece> {
    let mut out = Vec::new();
    let mut last = 0;
    for caps in token_regex().captures_iter(text) {
        let m = caps.get(0).unwrap();
        if m.start() > last {
            out.push(QuickPiece {
                text: text[last..m.start()].to_string(),
                variable: None,
                filled: false,
            });
        }
        let name = caps[1].trim();
        let key = fold(name);
        let auto = auto_value(&key, now);
        let given = values
            .get(&key)
            .map(|v| v.trim())
            .filter(|v| !v.is_empty())
            .map(str::to_string);
        let is_auto_var = auto.is_some();
        let is_filled = auto.is_some() || given.is_some();
        let rendered = auto.or(given).unwrap_or_else(|| m.as_str().to_string());
        out.push(QuickPiece {
            text: rendered,
            variable: Some(QuickVar {
                name: name.to_string(),
                key,
                auto: is_auto_var,
            }),
            filled: is_filled,
        });
        last = m.end();
    }
    if last < text.len() {
        out.push(QuickPiece {
            text: text[last..].to_string(),
            variable: None,
            filled: false,
        });
    }
    out
}

/// Default starter replies shown on first launch.
pub fn starters() -> Vec<QuickReply> {
    vec![
        QuickReply {
            id: 1,
            title: "En route".to_string(),
            text: "J'arrive vers {heure+15} 🚗".to_string(),
        },
        QuickReply {
            id: 2,
            title: "Bien arrivé".to_string(),
            text: "Bien arrivé ✅ ({heure})".to_string(),
        },
        QuickReply {
            id: 3,
            title: "Occupé".to_string(),
            text: "Je ne peux pas répondre pour l'instant, je te rappelle dès que possible."
                .to_string(),
        },
        QuickReply {
            id: 4,
            title: "Salut".to_string(),
            text: "{bonjour} {prénom} ! 👋".to_string(),
        },
        QuickReply {
            id: 5,
            title: "Merci".to_string(),
            text: "Merci beaucoup {prénom}, c'est adorable 🙏".to_string(),
        },
        QuickReply {
            id: 6,
            title: "On se voit ?".to_string(),
            text: "On se retrouve à {lieu} ce {jour} ?".to_string(),
        },
    ]
}

/// Computes the display title for a quick reply when the user leaves `title` blank.
pub fn title_of(title: &str, text: &str) -> String {
    let trimmed = title.trim();
    if !trimmed.is_empty() {
        return trimmed.chars().take(MAX_TITLE).collect();
    }
    let first_line = text.trim().lines().next().unwrap_or("");
    if first_line.chars().count() <= 24 {
        first_line.to_string()
    } else {
        let cut: String = first_line.chars().take(24).collect();
        let prefix = match cut.rfind(' ') {
            Some(idx) if !cut[..idx].trim().is_empty() => &cut[..idx],
            _ => &cut,
        };
        format!("{prefix}…")
    }
}

/// Prepends a new reply with a fresh ID if `text` is non-blank and `list.len() < MAX_COUNT`.
pub fn add(list: &[QuickReply], title: &str, text: &str) -> Vec<QuickReply> {
    let body: String = text.trim().chars().take(MAX_TEXT).collect();
    if body.is_empty() || list.len() >= MAX_COUNT {
        return list.to_vec();
    }
    let id = list.iter().map(|r| r.id).max().unwrap_or(0) + 1;
    let mut out = Vec::with_capacity(list.len() + 1);
    out.push(QuickReply {
        id,
        title: title_of(title, &body),
        text: body,
    });
    out.extend_from_slice(list);
    out
}

/// Updates reply `id` in place; blank `text` leaves `list` unchanged.
pub fn update(list: &[QuickReply], id: i64, title: &str, text: &str) -> Vec<QuickReply> {
    let body: String = text.trim().chars().take(MAX_TEXT).collect();
    if body.is_empty() {
        return list.to_vec();
    }
    list.iter()
        .map(|r| {
            if r.id == id {
                QuickReply {
                    id: r.id,
                    title: title_of(title, &body),
                    text: body.clone(),
                }
            } else {
                r.clone()
            }
        })
        .collect()
}

/// Removes reply `id`.
pub fn remove(list: &[QuickReply], id: i64) -> Vec<QuickReply> {
    list.iter().filter(|r| r.id != id).cloned().collect()
}

/// Moves reply `id` by `by` slots (clamped to valid bounds).
pub fn move_reply(list: &[QuickReply], id: i64, by: i32) -> Vec<QuickReply> {
    let Some(from) = list.iter().position(|r| r.id == id) else {
        return list.to_vec();
    };
    let last = list.len().saturating_sub(1) as i32;
    let to = (from as i32 + by).clamp(0, last) as usize;
    if to == from {
        return list.to_vec();
    }
    let mut out = list.to_vec();
    let item = out.remove(from);
    out.insert(to, item);
    out
}

/// Accent- and case-insensitive multi-word search across reply titles and texts.
pub fn search(list: &[QuickReply], query: &str) -> Vec<QuickReply> {
    let folded_query = fold(query);
    let words: Vec<&str> = folded_query
        .split(' ')
        .filter(|w| !w.trim().is_empty())
        .collect();
    if words.is_empty() {
        return list.to_vec();
    }
    list.iter()
        .filter(|reply| {
            let haystack = fold(&format!("{} {}", reply.title, reply.text));
            words.iter().all(|w| haystack.contains(w))
        })
        .cloned()
        .collect()
}

fn escape_field(text: &str) -> String {
    text.replace('\\', "\\\\")
        .replace('\t', "\\t")
        .replace('\n', "\\n")
}

fn unescape_field(text: &str) -> String {
    let chars: Vec<char> = text.chars().collect();
    let mut out = String::with_capacity(text.len());
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '\\' && i + 1 < chars.len() {
            match chars[i + 1] {
                'n' => out.push('\n'),
                't' => out.push('\t'),
                other => out.push(other),
            }
            i += 2;
        } else {
            out.push(chars[i]);
            i += 1;
        }
    }
    out
}

/// Serializes quick replies to TSV lines (`id\ttitle\ttext`).
pub fn encode(list: &[QuickReply]) -> String {
    list.iter()
        .map(|r| {
            format!(
                "{}\t{}\t{}",
                r.id,
                escape_field(&r.title),
                escape_field(&r.text)
            )
        })
        .collect::<Vec<_>>()
        .join("\n")
}

/// Deserializes quick replies; `None` returns [`starters`], damaged/duplicate lines are skipped.
pub fn decode(saved: Option<&str>) -> Vec<QuickReply> {
    let Some(raw) = saved else {
        return starters();
    };
    let mut seen = HashSet::new();
    let mut out = Vec::new();
    for line in raw.split('\n') {
        let parts: Vec<&str> = line.split('\t').collect();
        if parts.len() != 3 {
            continue;
        }
        let Ok(id) = parts[0].parse::<i64>() else {
            continue;
        };
        let text: String = unescape_field(parts[2]).chars().take(MAX_TEXT).collect();
        if text.trim().is_empty() {
            continue;
        }
        if seen.insert(id) {
            let title = title_of(&unescape_field(parts[1]), &text);
            out.push(QuickReply { id, title, text });
            if out.len() >= MAX_COUNT {
                break;
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn now() -> SimpleDateTime {
        // Tuesday 13 October 2026, 14:05.
        SimpleDateTime::new(2026, 10, 13, 14, 5)
    }

    #[test]
    fn clock_variables_are_filled() {
        let empty = HashMap::new();
        assert_eq!(
            "J'arrive vers 14h20",
            fill("J'arrive vers {heure+15}", &empty, now())
        );
        assert_eq!("Parti à 13h55", fill("Parti à {heure-10}", &empty, now()));
        assert_eq!(
            "Bien arrivé (14h05)",
            fill("Bien arrivé ({heure})", &empty, now())
        );
        assert_eq!(
            "ce mardi 13 octobre",
            fill("ce {jour} {date}", &empty, now())
        );
        let evening = SimpleDateTime::new(2026, 10, 13, 20, 5);
        assert_eq!(
            "Bonjour / Bonsoir",
            format!(
                "{} / {}",
                fill("{bonjour}", &empty, now()),
                fill("{Bonjour}", &empty, evening)
            )
        );
        let midnight = SimpleDateTime::new(2026, 10, 13, 0, 0);
        assert_eq!("1h00", fill("{heure+60}", &empty, midnight));
    }

    #[test]
    fn asked_and_auto_variables_and_pieces() {
        let text = "Merci {Prénom}, à {lieu} ! Encore merci {prenom}";
        let asked = asked_vars(text);
        assert_eq!(
            vec!["prenom", "lieu"],
            asked.iter().map(|v| v.key.as_str()).collect::<Vec<_>>()
        );
        assert_eq!("Prénom", asked[0].name);

        let vals = HashMap::from([
            ("prenom".to_string(), " Léa ".to_string()),
            ("lieu".to_string(), "la gare".to_string()),
        ]);
        assert_eq!(
            "Merci Léa, à la gare ! Encore merci Léa",
            fill(text, &vals, now())
        );

        let partial = HashMap::from([
            ("prenom".to_string(), "Léa".to_string()),
            ("lieu".to_string(), "  ".to_string()),
        ]);
        assert_eq!(
            "Merci Léa, à {lieu} ! Encore merci Léa",
            fill(text, &partial, now())
        );
        assert_eq!(
            vec!["lieu"],
            missing_vars(
                text,
                &HashMap::from([("prenom".to_string(), "Léa".to_string())])
            )
            .iter()
            .map(|v| v.key.as_str())
            .collect::<Vec<_>>()
        );

        let vars = vars_of("{heure} {heure+15} {jour} {date} {bonjour} {demain} {prénom}");
        assert_eq!(
            vec![true, true, true, true, true, true, false],
            vars.iter().map(|v| v.auto).collect::<Vec<_>>()
        );
        assert!(asked_vars("Rien à remplir ({heure})").is_empty());

        let empty = HashMap::new();
        assert_eq!(
            "{} et { } et {\n}",
            fill("{} et { } et {\n}", &empty, now())
        );
        assert!(vars_of("{}").is_empty());

        let pcs = pieces("Salut {prénom}, il est {heure}.", &empty, now());
        assert_eq!(
            vec!["Salut ", "{prénom}", ", il est ", "14h05", "."],
            pcs.iter().map(|p| p.text.as_str()).collect::<Vec<_>>()
        );
        assert!(!pcs[1].filled);
        assert!(pcs[3].filled);
    }

    #[test]
    fn crud_search_and_persistence() {
        let s = starters();
        let list = add(&s, "", "  Je suis en réunion, je te réponds après.  ");
        assert_eq!(s.len() + 1, list.len());
        assert_eq!("Je suis en réunion, je te réponds après.", list[0].text);
        assert_eq!("Je suis en réunion, je…", list[0].title);
        assert_eq!(s.iter().map(|r| r.id).max().unwrap() + 1, list[0].id);
        assert_eq!(list, add(&list, "Vide", "   "));

        let edited = update(&s, 3, "Pas dispo", "Je te rappelle ce soir.");
        assert_eq!("Pas dispo", edited[2].title);
        assert_eq!(s, update(&s, 3, "x", " "));
        assert_eq!(s.len() - 1, remove(&s, 3).len());
        assert_eq!(
            vec![2, 1, 3],
            move_reply(&s, 2, -1)
                .iter()
                .take(3)
                .map(|r| r.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec![2, 3, 1],
            move_reply(&s, 1, 2)
                .iter()
                .take(3)
                .map(|r| r.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(1, move_reply(&s, 1, 99).last().unwrap().id);

        assert_eq!(
            vec![2],
            search(&s, "ARRIVE bien")
                .iter()
                .map(|r| r.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec![5],
            search(&s, "merci").iter().map(|r| r.id).collect::<Vec<_>>()
        );
        assert_eq!(s, search(&s, "  "));
        assert!(search(&s, "karaoké").is_empty());

        let custom = vec![
            QuickReply {
                id: 7,
                title: "Adresse".to_string(),
                text: "12 rue des Lilas\n75000 Paris\tbât. B \\ code 1234".to_string(),
            },
            QuickReply {
                id: 2,
                title: "Ok".to_string(),
                text: "Ok 👍".to_string(),
            },
        ];
        assert_eq!(custom, decode(Some(&encode(&custom))));
        assert_eq!(s, decode(None));
        assert!(decode(Some(&encode(&[]))).is_empty());
        assert_eq!(
            vec![4],
            decode(Some(
                "abc\tx\ty\n4\tSalut\tSalut !\n4\tDouble\tDouble\n5\tVide\t "
            ))
            .iter()
            .map(|r| r.id)
            .collect::<Vec<_>>()
        );
    }
}
