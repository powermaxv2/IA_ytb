//! WhatsApp conversation statistics, reply times, podium, pair rankings,
//! hours/weekdays/periods evolution, refrains, emojis, top words, and records
//! mirroring `core/chat/ChatStats.kt`.

use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

use chrono::{DateTime, Datelike, NaiveDate};
use gulp_foundation::{fmt, GulpError};
use regex::Regex;
use serde::{Deserialize, Serialize};

use crate::chat_media::{MediaScan, MediaStats};
use crate::whatsapp_parser::{self, ChatMessage, Kind};

/// Abbreviated French month names (`0..=11`).
pub const MONTH_NAMES: [&str; 12] = [
    "janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.",
    "déc.",
];

/// French weekday names, Monday first (`0..=6`).
pub const WEEKDAY_NAMES: [&str; 7] = [
    "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche",
];

/// Below this many calendar months, the evolution chart goes week by week.
pub const MONTHS_MIN: i32 = 3;

/// Average delay attributed to two messages in the same minute of a minute-precision export.
pub const SAME_MINUTE: i64 = 20;

/// Night window omitted when [`ReplyOptions::nights`] is enabled (`00:00` to `07:00`).
pub const NIGHT_END: i64 = 7;

/// Minimum measured answers required to stand on the podium.
pub const PODIUM_MIN: usize = 3;

/// Per-person statistics across the discussion.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Person {
    pub name: String,
    pub messages: usize,
    pub words: usize,
    pub media: usize,
    pub color_index: usize,
    pub kinds: [usize; Kind::COUNT],
    pub edited: usize,
    pub emojis: usize,
    pub links: usize,
    /// Messages sent between midnight and 5 a.m.
    pub night: usize,
    /// Most messages sent in a row before someone else writes.
    pub longest_burst: usize,
    /// Distinct calendar days on which this person wrote.
    pub active_days: usize,
    pub favorite_emoji: Option<String>,
    /// Most-used non-stop-words (frequency > 1), most frequent first (up to 5).
    pub top_words: Vec<(String, usize)>,
}

impl Person {
    pub fn count(&self, kind: Kind) -> usize {
        self.kinds[kind.as_index()]
    }

    pub fn stickers(&self) -> usize {
        self.count(Kind::Sticker)
    }

    pub fn deleted(&self) -> usize {
        self.count(Kind::Deleted)
    }

    pub fn texts(&self) -> usize {
        self.count(Kind::Text)
    }

    /// Words per written message (media omitted); `None` when no text messages were sent.
    pub fn words_per_message(&self) -> Option<f64> {
        let t = self.texts();
        if t == 0 {
            None
        } else {
            Some((self.words as f64) / (t as f64))
        }
    }
}

/// A message written multiple times, preserving its first spelling (`label`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Refrain {
    pub label: String,
    pub count: usize,
}

/// One calendar day (`epoch_day` since `1970-01-01`) and its message count.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct DayCount {
    pub epoch_day: i64,
    pub messages: usize,
}

/// A month (`year * 12 + month - 1`) or week (Monday `epoch_day`) bucket for the evolution chart.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct Period {
    pub key: i64,
    pub messages: usize,
    pub weekly: bool,
}

impl Period {
    /// `"sept."` for monthly periods, `"15/09"` for weekly periods.
    pub fn label(&self) -> String {
        if self.weekly {
            let d = date_from_epoch_day(self.key);
            format!("{:02}/{:02}", d.day(), d.month())
        } else {
            MONTH_NAMES[self.key.rem_euclid(12) as usize].to_string()
        }
    }
}

/// A record held by `person` (word count, monologue length…) with timestamp and optional excerpt.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TextRecord {
    pub person: String,
    pub value: usize,
    pub clock: i64,
    pub excerpt: Option<String>,
}

/// Complete statistics for a parsed WhatsApp discussion.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ChatStats {
    pub messages: Vec<ChatMessage>,
    /// Most talkative first (stable on ties: first to speak first).
    pub people: Vec<Person>,
    /// Messages per hour of the day (`0..=23`).
    pub hours: [usize; 24],
    pub refrains: Vec<Refrain>,
    pub emojis: Vec<(String, usize)>,
    /// Inclusive calendar days from first to last message.
    pub days: usize,
    pub first: i64,
    pub last: i64,
    /// Messages per weekday, Monday first (`0..=6`).
    pub weekdays: [usize; 7],
    pub active_days: usize,
    pub busiest_day: Option<DayCount>,
    pub longest_day_streak: usize,
    pub longest_silence: i64,
    pub longest_silence_from: i64,
    /// `true` when the export gives minutes only (Android).
    pub to_the_minute: bool,
    pub daily: Vec<DayCount>,
    pub periods: Vec<Period>,
    pub longest_message: Option<TextRecord>,
    pub longest_monologue: Option<TextRecord>,
    pub sites: Vec<(String, usize)>,
    pub timed_calls: usize,
    pub call_seconds: i64,
    pub media: Option<MediaStats>,
}

impl ChatStats {
    /// Computes statistics for a non-empty slice of messages without media scan data.
    pub fn of(messages: &[ChatMessage]) -> Result<Self, GulpError> {
        let empty = HashMap::new();
        Self::of_with_media(messages, None, &empty)
    }

    /// Computes statistics for `messages` joined with optional `.zip` media scan and sticker emojis.
    pub fn of_with_media(
        messages: &[ChatMessage],
        media: Option<&MediaScan>,
        sticker_emojis: &HashMap<String, String>,
    ) -> Result<Self, GulpError> {
        if messages.is_empty() {
            return Err(GulpError::InvalidInput(
                "La discussion ne contient aucun message.".to_string(),
            ));
        }

        struct Acc {
            name: String,
            msgs: usize,
            words: usize,
            media: usize,
            kinds: [usize; Kind::COUNT],
            edited: usize,
            emojis: usize,
            links: usize,
            night: usize,
            burst: usize,
            longest_burst: usize,
            days: HashSet<i64>,
            emoji_order: Vec<String>,
            emoji_counts: HashMap<String, usize>,
            vocab_order: Vec<String>,
            vocabulary: HashMap<String, usize>,
        }

        impl Acc {
            fn new(name: String) -> Self {
                Self {
                    name,
                    msgs: 0,
                    words: 0,
                    media: 0,
                    kinds: [0; Kind::COUNT],
                    edited: 0,
                    emojis: 0,
                    links: 0,
                    night: 0,
                    burst: 0,
                    longest_burst: 0,
                    days: HashSet::new(),
                    emoji_order: Vec::new(),
                    emoji_counts: HashMap::new(),
                    vocab_order: Vec::new(),
                    vocabulary: HashMap::new(),
                }
            }
        }

        let mut accs: Vec<Acc> = Vec::new();
        let mut acc_idx: HashMap<String, usize> = HashMap::new();
        let mut hours = [0usize; 24];
        let mut weekdays = [0usize; 7];
        let mut day_order: Vec<i64> = Vec::new();
        let mut per_day: HashMap<i64, usize> = HashMap::new();
        let mut refrain_order: Vec<String> = Vec::new();
        let mut refrain_counts: HashMap<String, usize> = HashMap::new();
        let mut refrain_labels: HashMap<String, String> = HashMap::new();
        let mut emoji_order: Vec<String> = Vec::new();
        let mut emojis: HashMap<String, usize> = HashMap::new();
        let mut site_order: Vec<String> = Vec::new();
        let mut sites: HashMap<String, usize> = HashMap::new();

        let mut previous: Option<&str> = None;
        let mut longest_message: Option<TextRecord> = None;
        let mut monologue: Option<TextRecord> = None;
        let mut timed_calls = 0usize;
        let mut call_seconds = 0_i64;

        let ws_re = whitespace_regex();
        let trailing_re = trailing_regex();
        let link_re = link_regex();
        let stop_words = stop_words_set();

        for m in messages {
            let idx = match acc_idx.get(&m.author) {
                Some(&i) => i,
                None => {
                    let i = accs.len();
                    acc_idx.insert(m.author.clone(), i);
                    accs.push(Acc::new(m.author.clone()));
                    i
                }
            };
            let p = &mut accs[idx];
            p.msgs += 1;
            p.kinds[m.kind.as_index()] += 1;
            if m.edited {
                p.edited += 1;
            }
            if previous != Some(m.author.as_str()) {
                p.burst = 0;
            }
            p.burst += 1;
            if p.burst > p.longest_burst {
                p.longest_burst = p.burst;
            }
            if p.burst > monologue.as_ref().map_or(1, |r| r.value) {
                monologue = Some(TextRecord {
                    person: m.author.clone(),
                    value: p.burst,
                    clock: m.clock,
                    excerpt: None,
                });
            }
            previous = Some(m.author.as_str());

            let hour = m.hour.clamp(0, 23) as usize;
            hours[hour] += 1;
            if hour < 5 {
                p.night += 1;
            }
            let epoch_day = m.clock.div_euclid(86_400);
            let date = date_from_epoch_day(epoch_day);
            weekdays[date.weekday().num_days_from_monday() as usize] += 1;
            if !per_day.contains_key(&epoch_day) {
                day_order.push(epoch_day);
            }
            *per_day.entry(epoch_day).or_insert(0) += 1;
            p.days.insert(epoch_day);

            if m.kind == Kind::Call {
                if let Some(secs) = whatsapp_parser::call_seconds(&m.text) {
                    timed_calls += 1;
                    call_seconds += secs;
                }
            }
            if m.kind != Kind::Text {
                if m.kind.is_media() {
                    p.media += 1;
                }
                continue;
            }

            let tokens: Vec<&str> = ws_re.split(&m.text).collect();
            let word_count = tokens
                .iter()
                .filter(|w| w.chars().any(char::is_alphanumeric))
                .count();
            p.words += word_count;
            if word_count > longest_message.as_ref().map_or(0, |r| r.value) {
                let excerpt: String = ws_re.replace_all(&m.text, " ").chars().take(90).collect();
                longest_message = Some(TextRecord {
                    person: m.author.clone(),
                    value: word_count,
                    clock: m.clock,
                    excerpt: Some(excerpt),
                });
            }

            for link in link_re.find_iter(&m.text) {
                p.links += 1;
                let site = Self::site_of(link.as_str());
                if !sites.contains_key(&site) {
                    site_order.push(site.clone());
                }
                *sites.entry(site).or_insert(0) += 1;
            }

            for t in tokens {
                let lower_prefix = t.len() >= 4 && t.as_bytes()[..4].eq_ignore_ascii_case(b"http")
                    || t.len() >= 4 && t.as_bytes()[..4].eq_ignore_ascii_case(b"www.");
                if lower_prefix {
                    continue;
                }
                let lower = t.to_lowercase();
                let w = lower.trim_matches(|c: char| !c.is_alphabetic());
                if w.chars().count() < 3
                    || w.chars()
                        .any(|c| !c.is_alphabetic() && c != '\'' && c != '-')
                    || stop_words.contains(w)
                {
                    continue;
                }
                if !p.vocabulary.contains_key(w) {
                    p.vocab_order.push(w.to_string());
                }
                *p.vocabulary.entry(w.to_string()).or_insert(0) += 1;
            }

            let lower_text = m.text.to_lowercase();
            let collapsed = ws_re.replace_all(&lower_text, " ");
            let stripped = trailing_re.replace(&collapsed, "");
            let key = stripped.trim().to_string();
            if !key.is_empty() {
                let count = refrain_counts.entry(key.clone()).or_insert_with(|| {
                    refrain_order.push(key.clone());
                    let lbl = trailing_re.replace(&m.text, "");
                    let label = if lbl.is_empty() {
                        m.text.clone()
                    } else {
                        lbl.into_owned()
                    };
                    refrain_labels.insert(key.clone(), label);
                    0
                });
                *count += 1;
            }

            for e in Self::emojis_of(&m.text) {
                if !emojis.contains_key(&e) {
                    emoji_order.push(e.clone());
                }
                *emojis.entry(e.clone()).or_insert(0) += 1;
                if !p.emoji_counts.contains_key(&e) {
                    p.emoji_order.push(e.clone());
                }
                *p.emoji_counts.entry(e).or_insert(0) += 1;
                p.emojis += 1;
            }
        }

        // Stable sort descending by message count (first speaker wins ties).
        accs.sort_by_key(|a| std::cmp::Reverse(a.msgs));
        let people: Vec<Person> = accs
            .into_iter()
            .enumerate()
            .map(|(i, a)| {
                let mut fav_emoji: Option<String> = None;
                let mut fav_count = 0usize;
                for e in &a.emoji_order {
                    let c = a.emoji_counts[e];
                    if c > fav_count {
                        fav_count = c;
                        fav_emoji = Some(e.clone());
                    }
                }
                let mut top_words: Vec<(String, usize)> = a
                    .vocab_order
                    .into_iter()
                    .filter_map(|w| {
                        let c = a.vocabulary[&w];
                        (c > 1).then_some((w, c))
                    })
                    .collect();
                top_words.sort_by_key(|x| std::cmp::Reverse(x.1));
                top_words.truncate(5);

                Person {
                    name: a.name,
                    messages: a.msgs,
                    words: a.words,
                    media: a.media,
                    color_index: i,
                    kinds: a.kinds,
                    edited: a.edited,
                    emojis: a.emojis,
                    links: a.links,
                    night: a.night,
                    longest_burst: a.longest_burst,
                    active_days: a.days.len(),
                    favorite_emoji: fav_emoji,
                    top_words,
                }
            })
            .collect();

        let mut refrains: Vec<Refrain> = refrain_order
            .into_iter()
            .filter_map(|k| {
                let c = refrain_counts[&k];
                (c > 1).then(|| Refrain {
                    label: refrain_labels[&k].clone(),
                    count: c,
                })
            })
            .collect();
        refrains.sort_by_key(|a| std::cmp::Reverse(a.count));
        refrains.truncate(8);

        let mut top_emojis: Vec<(String, usize)> = emoji_order
            .into_iter()
            .map(|e| {
                let c = emojis[&e];
                (e, c)
            })
            .collect();
        top_emojis.sort_by_key(|a| std::cmp::Reverse(a.1));
        top_emojis.truncate(12);

        let first = messages.first().expect("non-empty").clock;
        let last = messages.last().expect("non-empty").clock;
        let first_day = first.div_euclid(86_400);
        let last_day = last.div_euclid(86_400);
        let days = (last_day - first_day + 1).max(1) as usize;

        let mut sorted_days: Vec<i64> = per_day.keys().copied().collect();
        sorted_days.sort_unstable();

        let mut streak = 0usize;
        let mut best_streak = 0usize;
        let mut prev_day = i64::MIN;
        for &d in &sorted_days {
            streak = if prev_day != i64::MIN && d == prev_day + 1 {
                streak + 1
            } else {
                1
            };
            if streak > best_streak {
                best_streak = streak;
            }
            prev_day = d;
        }

        let mut silence = 0_i64;
        let mut silence_from = first;
        for i in 1..messages.len() {
            let dt = messages[i].time - messages[i - 1].time;
            if dt > silence {
                silence = dt;
                silence_from = messages[i - 1].clock;
            }
        }

        let mut busiest: Option<DayCount> = None;
        for &d in &day_order {
            let count = per_day[&d];
            if busiest.is_none_or(|best| count > best.messages) {
                busiest = Some(DayCount {
                    epoch_day: d,
                    messages: count,
                });
            }
        }

        let first_date = date_from_epoch_day(first_day);
        let last_date = date_from_epoch_day(last_day);
        let month_span = (last_date.year() * 12 + last_date.month() as i32)
            - (first_date.year() * 12 + first_date.month() as i32)
            + 1;
        let weekly = month_span < MONTHS_MIN;

        let mut per_period: HashMap<i64, usize> = HashMap::new();
        for (&d, &n) in &per_day {
            let pk = period_key(date_from_epoch_day(d), weekly);
            *per_period.entry(pk).or_insert(0) += n;
        }

        let mut periods = Vec::new();
        let mut k = period_key(first_date, weekly);
        let last_key = period_key(last_date, weekly);
        let step = if weekly { 7 } else { 1 };
        while k <= last_key {
            periods.push(Period {
                key: k,
                messages: per_period.get(&k).copied().unwrap_or(0),
                weekly,
            });
            k += step;
        }

        let daily: Vec<DayCount> = sorted_days
            .into_iter()
            .map(|d| DayCount {
                epoch_day: d,
                messages: per_day[&d],
            })
            .collect();

        let mut top_sites: Vec<(String, usize)> = site_order
            .into_iter()
            .map(|s| {
                let c = sites[&s];
                (s, c)
            })
            .collect();
        top_sites.sort_by_key(|a| std::cmp::Reverse(a.1));
        top_sites.truncate(6);

        let person_names: Vec<String> = people.iter().map(|p| p.name.clone()).collect();
        let media_stats =
            media.and_then(|scan| MediaStats::of(messages, &person_names, scan, sticker_emojis));

        Ok(Self {
            messages: messages.to_vec(),
            people,
            hours,
            refrains,
            emojis: top_emojis,
            days,
            first,
            last,
            weekdays,
            active_days: per_day.len(),
            busiest_day: busiest,
            longest_day_streak: best_streak,
            longest_silence: silence,
            longest_silence_from: silence_from,
            to_the_minute: messages.iter().all(|m| !m.with_seconds),
            daily,
            periods,
            longest_message,
            longest_monologue: monologue,
            sites: top_sites,
            timed_calls,
            call_seconds,
            media: media_stats,
        })
    }

    pub fn count(&self, kind: Kind) -> usize {
        self.people.iter().map(|p| p.count(kind)).sum()
    }

    pub fn media_count(&self) -> usize {
        self.people.iter().map(|p| p.media).sum()
    }

    pub fn stickers(&self) -> usize {
        self.count(Kind::Sticker)
    }

    pub fn words(&self) -> usize {
        self.people.iter().map(|p| p.words).sum()
    }

    pub fn edited(&self) -> usize {
        self.people.iter().map(|p| p.edited).sum()
    }

    pub fn per_day(&self) -> usize {
        ((self.messages.len() as f64) / (self.days as f64)).round() as usize
    }

    pub fn per_active_day(&self) -> usize {
        ((self.messages.len() as f64) / (self.active_days.max(1) as f64)).round() as usize
    }

    pub fn peak_hour(&self) -> usize {
        let mut best_idx = 0usize;
        let mut best_val = 0usize;
        for (i, &val) in self.hours.iter().enumerate() {
            if i == 0 || val > best_val {
                best_idx = i;
                best_val = val;
            }
        }
        best_idx
    }

    pub fn peak_weekday(&self) -> usize {
        let mut best_idx = 0usize;
        let mut best_val = 0usize;
        for (i, &val) in self.weekdays.iter().enumerate() {
            if i == 0 || val > best_val {
                best_idx = i;
                best_val = val;
            }
        }
        best_idx
    }

    /// `true` when stickers can be told apart from generic omitted media.
    pub fn stickers_known(&self) -> bool {
        self.people.iter().any(|p| {
            Kind::ALL
                .iter()
                .any(|&k| k.is_media() && k != Kind::Media && p.count(k) > 0)
        })
    }

    pub fn weekly(&self) -> bool {
        self.periods.first().is_some_and(|p| p.weekly)
    }

    /// Computes the [`Period::key`] for a clock timestamp.
    pub fn period_of(&self, clock: i64) -> i64 {
        period_key(date_from_epoch_day(clock.div_euclid(86_400)), self.weekly())
    }

    /// Computes reply time statistics using a [`Gap`] and default options.
    pub fn replies(&self, gap: Gap) -> ReplyStats {
        self.replies_with_options(ReplyOptions {
            gap,
            nights: false,
            real_wait: false,
        })
    }

    /// Computes reply time statistics for custom [`ReplyOptions`].
    pub fn replies_with_options(&self, options: ReplyOptions) -> ReplyStats {
        let gap_seconds = options.gap.seconds();
        let mut by_name: HashMap<&str, Vec<i64>> = self
            .people
            .iter()
            .map(|p| (p.name.as_str(), Vec::new()))
            .collect();
        let mut starts: HashMap<&str, usize> =
            self.people.iter().map(|p| (p.name.as_str(), 0)).collect();
        let mut last_words: HashMap<&str, usize> =
            self.people.iter().map(|p| (p.name.as_str(), 0)).collect();
        let mut unanswered: HashMap<&str, usize> =
            self.people.iter().map(|p| (p.name.as_str(), 0)).collect();

        let mut pair_order: Vec<(&str, &str)> = Vec::new();
        let mut pairs: HashMap<(&str, &str), Vec<i64>> = HashMap::new();
        let mut per_period: HashMap<i64, Vec<i64>> = HashMap::new();
        let mut all: Vec<i64> = Vec::new();
        let mut fastest: Option<ReplyRecord> = None;
        let mut slowest: Option<ReplyRecord> = None;

        let ms = &self.messages;
        let mut conversations = 1usize;
        if let Some(c) = starts.get_mut(ms[0].author.as_str()) {
            *c += 1;
        }
        let mut run_start = 0usize;

        for i in 1..ms.len() {
            let dt = ms[i].time - ms[i - 1].time;
            if dt > gap_seconds {
                conversations += 1;
                let ended_msg = &ms[i - 1];
                if let Some(c) = last_words.get_mut(ended_msg.author.as_str()) {
                    *c += 1;
                }
                if ended_msg.kind == Kind::Text && ended_msg.text.contains('?') {
                    if let Some(c) = unanswered.get_mut(ended_msg.author.as_str()) {
                        *c += 1;
                    }
                }
                if let Some(c) = starts.get_mut(ms[i].author.as_str()) {
                    *c += 1;
                }
                run_start = i;
                continue;
            }
            if ms[i].author == ms[i - 1].author || dt < 0 {
                continue;
            }
            let from = if options.real_wait {
                &ms[run_start]
            } else {
                &ms[i - 1]
            };
            run_start = i;
            let mut wait = ms[i].time - from.time;
            if wait < 0 {
                continue;
            }
            if options.nights {
                let same_night = from.clock.div_euclid(86_400) == ms[i].clock.div_euclid(86_400)
                    && i64::from(ms[i].hour) < NIGHT_END
                    && i64::from(from.hour) < NIGHT_END;
                if !same_night {
                    wait = (wait - night_overlap(from.clock, ms[i].clock)).max(0);
                }
            }
            let answer = if wait == 0 && self.to_the_minute {
                SAME_MINUTE
            } else {
                wait
            };
            if let Some(v) = by_name.get_mut(ms[i].author.as_str()) {
                v.push(answer);
            }
            all.push(answer);
            let pair_key = (from.author.as_str(), ms[i].author.as_str());
            if !pairs.contains_key(&pair_key) {
                pair_order.push(pair_key);
            }
            pairs.entry(pair_key).or_default().push(answer);
            per_period
                .entry(self.period_of(ms[i].clock))
                .or_default()
                .push(answer);
            if answer < fastest.as_ref().map_or(i64::MAX, |r| r.seconds) {
                fastest = Some(ReplyRecord {
                    person: ms[i].author.clone(),
                    to: from.author.clone(),
                    seconds: answer,
                    clock: ms[i].clock,
                });
            }
            if answer > slowest.as_ref().map_or(-1, |r| r.seconds) {
                slowest = Some(ReplyRecord {
                    person: ms[i].author.clone(),
                    to: from.author.clone(),
                    seconds: answer,
                    clock: ms[i].clock,
                });
            }
        }
        if let Some(c) = last_words.get_mut(ms.last().expect("non-empty").author.as_str()) {
            *c += 1;
        }

        let people_by_name: HashMap<&str, &Person> =
            self.people.iter().map(|p| (p.name.as_str(), p)).collect();

        let mut rows: Vec<ReplyRow> = self
            .people
            .iter()
            .map(|p| {
                let a = &by_name[p.name.as_str()];
                ReplyRow {
                    person: p.clone(),
                    count: a.len(),
                    median: Self::median(a),
                    average: Self::mean(a),
                    slowest: a.iter().copied().max(),
                    under_1min: share(a, 60),
                    under_5min: share(a, 300),
                    starts: starts[p.name.as_str()],
                    last_words: last_words[p.name.as_str()],
                    trimmed: Self::trimmed_mean(a),
                    unanswered: unanswered[p.name.as_str()],
                    fastest: a.iter().copied().min(),
                }
            })
            .collect();

        rows.sort_by(|a, b| {
            let a_no_avg = u8::from(a.average.is_none());
            let b_no_avg = u8::from(b.average.is_none());
            let a_short = u8::from(a.count < PODIUM_MIN);
            let b_short = u8::from(b.count < PODIUM_MIN);
            a_no_avg
                .cmp(&b_no_avg)
                .then_with(|| a_short.cmp(&b_short))
                .then_with(|| {
                    a.average
                        .unwrap_or(f64::MAX)
                        .total_cmp(&b.average.unwrap_or(f64::MAX))
                })
                .then_with(|| {
                    a.median
                        .unwrap_or(f64::MAX)
                        .total_cmp(&b.median.unwrap_or(f64::MAX))
                })
        });

        let pair_rows: Vec<PairRow> = pair_order
            .into_iter()
            .filter_map(|k| {
                let from = (*people_by_name.get(k.0)?).clone();
                let to = (*people_by_name.get(k.1)?).clone();
                let a = &pairs[&k];
                Some(PairRow {
                    from,
                    to,
                    count: a.len(),
                    average: Self::mean(a),
                    median: Self::median(a),
                })
            })
            .collect();

        let period_means: Vec<Option<f64>> = self
            .periods
            .iter()
            .map(|p| per_period.get(&p.key).and_then(|v| Self::mean(v)))
            .collect();

        ReplyStats {
            rows,
            average: Self::mean(&all),
            median: Self::median(&all),
            trimmed: Self::trimmed_mean(&all),
            all,
            conversations,
            message_count: self.messages.len(),
            pairs: pair_rows,
            per_period: period_means,
            fastest,
            slowest,
            options,
        }
    }

    /// Serializes this [`ChatStats`] to JSON.
    pub fn to_json(&self) -> Result<String, GulpError> {
        serde_json::to_string(self).map_err(|e| GulpError::ParseError(e.to_string()))
    }

    /// Site label (`"YouTube"`, `"TikTok"`…) for a link, or its bare domain.
    pub fn site_of(link: &str) -> String {
        let lower = link.to_lowercase();
        let after_proto = lower
            .strip_prefix("https://")
            .or_else(|| lower.strip_prefix("http://"))
            .unwrap_or(&lower);
        let after_www = after_proto.strip_prefix("www.").unwrap_or(after_proto);
        let host = after_www
            .split('/')
            .next()
            .unwrap_or(after_www)
            .split('?')
            .next()
            .unwrap_or(after_www);

        if host == "youtu.be" || host.ends_with("youtube.com") {
            "YouTube".to_string()
        } else if host.ends_with("tiktok.com") {
            "TikTok".to_string()
        } else if host.ends_with("instagram.com") {
            "Instagram".to_string()
        } else if host == "x.com" || host.ends_with("twitter.com") {
            "X".to_string()
        } else if host.ends_with("facebook.com") || host == "fb.watch" {
            "Facebook".to_string()
        } else if host.ends_with("snapchat.com") {
            "Snapchat".to_string()
        } else if host.ends_with("spotify.com") {
            "Spotify".to_string()
        } else if host.starts_with("maps.") || host == "goo.gl" || link.contains("google.com/maps")
        {
            "Maps".to_string()
        } else if host.ends_with("reddit.com") {
            "Reddit".to_string()
        } else if host.ends_with("whatsapp.com") || host == "wa.me" {
            "WhatsApp".to_string()
        } else if host.ends_with("amazon.fr") || host.ends_with("amazon.com") || host == "amzn.to" {
            "Amazon".to_string()
        } else {
            let bare = host.strip_prefix("m.").unwrap_or(host);
            if bare.is_empty() {
                "lien".to_string()
            } else {
                bare.to_string()
            }
        }
    }

    /// Pictographic emojis in `text`, one per symbol (skin tones, joiners, and flag letters omitted).
    pub fn emojis_of(text: &str) -> Vec<String> {
        text.chars()
            .filter(|&c| is_pictographic(c as u32))
            .map(|c| c.to_string())
            .collect()
    }

    /// Mean without the fastest and slowest 10% (applied once `a.len() >= 10`).
    pub fn trimmed_mean(a: &[i64]) -> Option<f64> {
        if a.len() < 10 {
            return Self::mean(a);
        }
        let mut s = a.to_vec();
        s.sort_unstable();
        let cut = s.len() / 10;
        Self::mean(&s[cut..s.len() - cut])
    }

    pub fn median(a: &[i64]) -> Option<f64> {
        if a.is_empty() {
            return None;
        }
        let mut s = a.to_vec();
        s.sort_unstable();
        let k = s.len() / 2;
        if s.len() % 2 == 1 {
            Some(s[k] as f64)
        } else {
            Some((s[k - 1] + s[k]) as f64 / 2.0)
        }
    }

    pub fn mean(a: &[i64]) -> Option<f64> {
        if a.is_empty() {
            return None;
        }
        let sum: i64 = a.iter().sum();
        Some((sum as f64) / (a.len() as f64))
    }
}

fn is_pictographic(cp: u32) -> bool {
    match cp {
        0x1F3FB..=0x1F3FF => false, // skin tones
        0x1F1E6..=0x1F1FF => false, // regional indicator flag letters
        0x1F000..=0x1FAFF => true,
        0x2600..=0x27BF => true,
        0x2300..=0x23FF => matches!(cp, 0x231A | 0x231B | 0x2328 | 0x23CF | 0x23E9..=0x23FA),
        0x2B50 | 0x2B55 | 0x2B1B | 0x2B1C | 0x2B05 | 0x2B06 | 0x2B07 | 0x2934 | 0x2935 | 0x3030
        | 0x303D | 0x3297 | 0x3299 | 0x00A9 | 0x00AE | 0x203C | 0x2049 | 0x2122 | 0x2139 => true,
        _ => false,
    }
}

pub(crate) fn date_from_epoch_day(epoch_day: i64) -> NaiveDate {
    DateTime::from_timestamp(epoch_day * 86_400, 0)
        .expect("valid epoch day")
        .date_naive()
}

pub(crate) fn epoch_day_of(date: NaiveDate) -> i64 {
    date.and_hms_opt(0, 0, 0)
        .expect("midnight")
        .and_utc()
        .timestamp()
        .div_euclid(86_400)
}

pub(crate) fn period_key(date: NaiveDate, weekly: bool) -> i64 {
    if weekly {
        epoch_day_of(date) - i64::from(date.weekday().num_days_from_monday())
    } else {
        i64::from(date.year()) * 12 + i64::from(date.month()) - 1
    }
}

/// Seconds of `[from, to]` (clock seconds) overlapping `[00:00, NIGHT_END)` each day.
pub(crate) fn night_overlap(from: i64, to: i64) -> i64 {
    if to <= from {
        return 0;
    }
    let mut total = 0_i64;
    let mut day = from.div_euclid(86_400);
    let last_day = to.div_euclid(86_400);
    while day <= last_day {
        let a = from.max(day * 86_400);
        let b = to.min(day * 86_400 + NIGHT_END * 3_600);
        if b > a {
            total += b - a;
        }
        day += 1;
    }
    total
}

fn share(a: &[i64], under: i64) -> Option<f64> {
    if a.is_empty() {
        None
    } else {
        let n = a.iter().filter(|&&x| x < under).count();
        Some((n as f64) / (a.len() as f64))
    }
}

fn whitespace_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"\s+").expect("valid WHITESPACE regex"))
}

fn trailing_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[\s.!?…,;:]+$").expect("valid TRAILING regex"))
}

fn link_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)https?://\S+|www\.\S+").expect("valid LINK regex"))
}

fn stop_words_set() -> &'static HashSet<&'static str> {
    static SET: OnceLock<HashSet<&'static str>> = OnceLock::new();
    SET.get_or_init(|| {
        const RAW: &str = "les des une est pas que qui dans pour sur avec mais par plus tout fait comme bien ont son ses aux été elle \
ils nous vous leur cette ces sont ait mes tes nos vos moi toi lui eux ça cela ceci ici là oui non très peu \
aussi alors donc car quand où quoi comment avoir être faire dit tous toute toutes rien sans sous chez entre \
avant après encore déjà juste jamais toujours trop vers était avait étais avais suis es sommes êtes sera \
ont fais faut peut veux vais va vas vont estce c'est j'ai t'as t'es j'suis qu'il qu'elle d'un d'une l'on \
the and you that was for are with this have not but what all your can just they she him her his them \
will would there their about from out get got like its it's i'm don't que los las por para una con del \
esto eso pero muy más como";
        RAW.split(' ').collect()
    })
}

/// Response times and conversation open/close counters for one participant.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ReplyRow {
    pub person: Person,
    pub count: usize,
    pub median: Option<f64>,
    pub average: Option<f64>,
    pub slowest: Option<i64>,
    pub under_1min: Option<f64>,
    pub under_5min: Option<f64>,
    pub starts: usize,
    pub last_words: usize,
    pub trimmed: Option<f64>,
    pub unanswered: usize,
    pub fastest: Option<i64>,
}

/// Directed reply statistics from `from` to `to`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PairRow {
    pub from: Person,
    pub to: Person,
    pub count: usize,
    pub average: Option<f64>,
    pub median: Option<f64>,
}

/// One fastest/slowest answer record.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ReplyRecord {
    pub person: String,
    pub to: String,
    pub seconds: i64,
    pub clock: i64,
}

/// Options controlling how response times are measured.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct ReplyOptions {
    pub gap: Gap,
    pub nights: bool,
    pub real_wait: bool,
}

impl Default for ReplyOptions {
    fn default() -> Self {
        Self {
            gap: Gap::DEFAULT,
            nights: false,
            real_wait: false,
        }
    }
}

/// Response time statistics computed for a [`ChatStats`] and [`ReplyOptions`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ReplyStats {
    pub rows: Vec<ReplyRow>,
    pub all: Vec<i64>,
    pub average: Option<f64>,
    pub median: Option<f64>,
    pub conversations: usize,
    message_count: usize,
    pub trimmed: Option<f64>,
    pub pairs: Vec<PairRow>,
    pub per_period: Vec<Option<f64>>,
    pub fastest: Option<ReplyRecord>,
    pub slowest: Option<ReplyRecord>,
    pub options: ReplyOptions,
}

impl ReplyStats {
    /// Pairs with at least [`PODIUM_MIN`] answers, fastest average first.
    pub fn fastest_pairs(&self) -> Vec<&PairRow> {
        let mut out: Vec<&PairRow> = self
            .pairs
            .iter()
            .filter(|p| p.count >= PODIUM_MIN && p.average.is_some())
            .collect();
        out.sort_by(|a, b| {
            a.average
                .unwrap_or(f64::MAX)
                .total_cmp(&b.average.unwrap_or(f64::MAX))
        });
        out
    }

    /// Undirected pairs answering each other most (both directions summed), most first.
    pub fn talkative_pairs(&self) -> Vec<((Person, Person), usize)> {
        let mut order: Vec<(String, String)> = Vec::new();
        let mut grouped: HashMap<(String, String), (Person, Person, usize)> = HashMap::new();
        for p in &self.pairs {
            let key = if p.from.name <= p.to.name {
                (p.from.name.clone(), p.to.name.clone())
            } else {
                (p.to.name.clone(), p.from.name.clone())
            };
            let entry = grouped.entry(key.clone()).or_insert_with(|| {
                order.push(key);
                (p.from.clone(), p.to.clone(), 0)
            });
            entry.2 += p.count;
        }
        let mut out: Vec<((Person, Person), usize)> = order
            .into_iter()
            .map(|k| {
                let (a, b, count) = grouped.remove(&k).expect("present");
                ((a, b), count)
            })
            .collect();
        out.sort_by_key(|a| std::cmp::Reverse(a.1));
        out
    }

    pub fn unanswered(&self) -> usize {
        self.rows.iter().map(|r| r.unanswered).sum()
    }

    /// Top 3 fastest averages with at least [`PODIUM_MIN`] answers.
    pub fn podium(&self) -> Vec<&ReplyRow> {
        self.rows
            .iter()
            .filter(|r| r.count >= PODIUM_MIN && r.average.is_some())
            .take(3)
            .collect()
    }

    pub fn under_5min(&self) -> Option<f64> {
        share(&self.all, 300)
    }

    /// Person opening the most conversations (first on ties).
    pub fn starter(&self) -> Option<&ReplyRow> {
        let mut best: Option<&ReplyRow> = None;
        for r in &self.rows {
            if r.starts > 0 && best.is_none_or(|b| r.starts > b.starts) {
                best = Some(r);
            }
        }
        best
    }

    /// Person having the last word most often (first on ties).
    pub fn closer(&self) -> Option<&ReplyRow> {
        let mut best: Option<&ReplyRow> = None;
        for r in &self.rows {
            if r.last_words > 0 && best.is_none_or(|b| r.last_words > b.last_words) {
                best = Some(r);
            }
        }
        best
    }

    pub fn messages_per_conversation(&self) -> f64 {
        (self.message_count as f64) / (self.conversations.max(1) as f64)
    }

    /// Counts answers per delay bucket of [`BUCKETS`].
    pub fn histogram(&self) -> [usize; 6] {
        let mut out = [0usize; 6];
        for (slot, bucket) in out.iter_mut().zip(BUCKETS.iter()) {
            *slot = self
                .all
                .iter()
                .filter(|&&s| s >= bucket.from && s < bucket.until)
                .count();
        }
        out
    }

    /// Serializes this [`ReplyStats`] to JSON.
    pub fn to_json(&self) -> Result<String, GulpError> {
        serde_json::to_string(self).map_err(|e| GulpError::ParseError(e.to_string()))
    }
}

/// Delay histogram bucket `[from, until)`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Bucket {
    pub from: i64,
    pub until: i64,
    pub label: &'static str,
}

/// Standard answer-delay histogram buckets.
pub const BUCKETS: [Bucket; 6] = [
    Bucket {
        from: 0,
        until: 60,
        label: "< 1 min",
    },
    Bucket {
        from: 60,
        until: 300,
        label: "1–5 min",
    },
    Bucket {
        from: 300,
        until: 900,
        label: "5–15 min",
    },
    Bucket {
        from: 900,
        until: 3_600,
        label: "15–60 min",
    },
    Bucket {
        from: 3_600,
        until: 10_800,
        label: "1–3 h",
    },
    Bucket {
        from: 10_800,
        until: i64::MAX,
        label: "3 h +",
    },
];

/// Silence duration after which a new conversation begins.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Gap {
    H1,
    H2,
    H3,
    H6,
    H12,
    H24,
    Never,
}

impl Gap {
    pub const DEFAULT: Self = Self::H6;

    pub const fn seconds(self) -> i64 {
        match self {
            Self::H1 => 3_600,
            Self::H2 => 7_200,
            Self::H3 => 10_800,
            Self::H6 => 21_600,
            Self::H12 => 43_200,
            Self::H24 => 86_400,
            Self::Never => i64::MAX,
        }
    }

    pub const fn label(self) -> &'static str {
        match self {
            Self::H1 => "1 h",
            Self::H2 => "2 h",
            Self::H3 => "3 h",
            Self::H6 => "6 h",
            Self::H12 => "12 h",
            Self::H24 => "24 h",
            Self::Never => "jamais",
        }
    }
}

/// Formats a duration in seconds (`"18 s"`, `"4 min 05"`, `"2 h 30"`, `"1,5 j"`, or `"—"`).
pub fn duration(seconds: Option<f64>) -> String {
    let Some(secs) = seconds else {
        return "—".to_string();
    };
    if secs.is_nan() {
        return "—".to_string();
    }
    let s = secs.round() as i64;
    if s < 60 {
        format!("{s} s")
    } else if s < 3_600 {
        let m = s / 60;
        let r = s % 60;
        if r != 0 {
            format!("{m} min {r:02}")
        } else {
            format!("{m} min")
        }
    } else if s < 86_400 {
        let minutes = ((s as f64) / 60.0).round() as i64;
        let h = minutes / 60;
        let m = minutes % 60;
        if m != 0 {
            format!("{h} h {m:02}")
        } else {
            format!("{h} h")
        }
    } else {
        format!("{} j", fmt::french_decimal((s as f64) / 86_400.0, 1))
    }
}

/// Formats an integer duration in seconds matching Kotlin's `duration(Long?)`.
pub fn duration_secs(seconds: Option<i64>) -> String {
    duration(seconds.map(|s| s as f64))
}

/// Formats a ratio `0.0..=1.0` as `"42 %"` or `"—"`.
pub fn percent(x: Option<f64>) -> String {
    match x {
        Some(v) if !v.is_nan() => format!("{} %", (v * 100.0).round() as i64),
        _ => "—".to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::whatsapp_parser;

    fn stats(text: &str) -> ChatStats {
        let messages = whatsapp_parser::parse(text).expect("valid export");
        ChatStats::of(&messages).expect("non-empty")
    }

    #[test]
    fn replies_skip_same_author_and_long_gaps() {
        let text = "\
01/01/2026 10:00 - A: 1
01/01/2026 10:01 - B: 2
01/01/2026 10:02 - B: 3
01/01/2026 10:05 - A: 4
01/01/2026 20:05 - B: 5";
        let s = stats(text);
        let r6 = s.replies(Gap::H6);
        assert_eq!(vec![60, 180], r6.all);
        let never = s.replies(Gap::Never);
        assert_eq!(3, never.all.len());
        let mut names: Vec<&str> = s.people.iter().map(|p| p.name.as_str()).collect();
        names.sort_unstable();
        assert_eq!(vec!["A", "B"], names);
    }

    #[test]
    fn refrains_ignore_case_and_final_punctuation() {
        let text = "01/01/2026 10:00 - A: Ok !\n01/01/2026 10:01 - B: ok\n01/01/2026 10:02 - A: <Médias omis>\n01/01/2026 10:03 - B: <Médias omis>";
        let s = stats(text);
        assert_eq!(
            vec![Refrain {
                label: "Ok".to_string(),
                count: 2
            }],
            s.refrains
        );
        assert_eq!(2, s.media_count());
    }

    #[test]
    fn emojis_extraction() {
        assert_eq!(
            vec!["😂", "😂", "👍", "❤"],
            ChatStats::emojis_of("😂😂 top 👍🏽 ❤️")
        );
    }

    #[test]
    fn durations_and_percent() {
        assert_eq!("18 s", duration(Some(18.0)));
        assert_eq!("4 min 05", duration(Some(245.0)));
        assert_eq!("4 min", duration(Some(240.0)));
        assert_eq!("1 h", duration(Some(3_599.6)));
        assert_eq!("2 h 30", duration(Some(9_000.0)));
        assert_eq!("2 h", duration(Some(7_199.0)));
        assert_eq!("1,5 j", duration(Some(129_600.0)));
        assert_eq!("—", duration(None));
        assert_eq!("42 %", percent(Some(0.42)));
    }

    #[test]
    fn same_minute_answers_are_twenty_seconds_not_zero() {
        let s = stats(
            "\
01/01/2026 10:00 - A: salut
01/01/2026 10:00 - B: yo
01/01/2026 10:00 - A: ça va ?
01/01/2026 10:02 - B: oui",
        );
        assert!(s.to_the_minute);
        let r = s.replies(Gap::H6);
        assert_eq!(vec![20, 20, 120], r.all);
        let a = r.rows.iter().find(|row| row.person.name == "A").unwrap();
        let b = r.rows.iter().find(|row| row.person.name == "B").unwrap();
        assert!((a.average.unwrap() - 20.0).abs() < 1e-9);
        assert!((b.average.unwrap() - 70.0).abs() < 1e-9);
        assert!((b.median.unwrap() - 70.0).abs() < 1e-9);
        assert_eq!(Some(120), b.slowest);
        assert!((b.under_1min.unwrap() - 0.5).abs() < 1e-9);
    }

    #[test]
    fn seconds_of_an_iphone_export_are_kept() {
        let s = stats("[01/01/2026 10:00:00] A: salut\n[01/01/2026 10:00:00] B: yo\n[01/01/2026 10:00:42] A: ok");
        assert!(!s.to_the_minute);
        assert_eq!(vec![0, 42], s.replies(Gap::H6).all);
    }

    #[test]
    fn ranking_is_by_average() {
        let s = stats(
            "\
01/01/2026 10:00 - A: 1
01/01/2026 10:01 - B: 2
01/01/2026 10:02 - A: 3
01/01/2026 10:03 - B: 4
01/01/2026 10:04 - A: 5
01/01/2026 12:04 - B: 6
01/01/2026 12:05 - A: 7",
        );
        let r = s.replies(Gap::H6);
        let names: Vec<&str> = r.rows.iter().map(|row| row.person.name.as_str()).collect();
        assert_eq!(vec!["A", "B"], names);
        assert!((r.rows[0].average.unwrap() - 60.0).abs() < 1e-9);
        assert!((r.rows[1].average.unwrap() - ((60.0 + 60.0 + 7_200.0) / 3.0)).abs() < 0.001);
        let podium: Vec<&str> = r
            .podium()
            .into_iter()
            .map(|row| row.person.name.as_str())
            .collect();
        assert_eq!(vec!["A", "B"], podium);
    }

    #[test]
    fn conversations_starters_and_last_words() {
        let s = stats(
            "\
01/01/2026 10:00 - A: hello
01/01/2026 10:05 - B: hey
01/01/2026 20:00 - B: ce soir ?
01/01/2026 20:01 - A: ok
01/01/2026 20:02 - B: top
02/01/2026 09:00 - A: debout ?",
        );
        let r = s.replies(Gap::H6);
        assert_eq!(3, r.conversations);
        let a = r.rows.iter().find(|row| row.person.name == "A").unwrap();
        let b = r.rows.iter().find(|row| row.person.name == "B").unwrap();
        assert_eq!(2, a.starts);
        assert_eq!(1, b.starts);
        assert_eq!(1, a.last_words);
        assert_eq!(2, b.last_words);
        assert!((r.messages_per_conversation() - 2.0).abs() < 1e-9);
        assert_eq!(Some("A"), r.starter().map(|row| row.person.name.as_str()));
        assert_eq!(1, s.replies(Gap::Never).conversations);
    }

    #[test]
    fn android_export_with_media() {
        let s = stats(
            "\
15/09/2026 21:02 - Inès: STK-20260915-WA0001.webp (fichier joint)
15/09/2026 21:02 - Inès: \u{200E}STK-20260915-WA0002.webp (fichier joint)
15/09/2026 21:03 - Hugo: IMG-20260915-WA0003.jpg (fichier joint)
Regarde ça
15/09/2026 21:04 - Hugo: PTT-20260915-WA0004.opus (file attached)
15/09/2026 21:05 - Inès: VID-20260915-WA0005.mp4 (file attached)
15/09/2026 21:06 - Hugo: Inès.vcf (fichier joint)
15/09/2026 21:07 - Inès: Facture.pdf (fichier joint)",
        );
        let ines = s.people.iter().find(|p| p.name == "Inès").unwrap();
        let hugo = s.people.iter().find(|p| p.name == "Hugo").unwrap();
        assert_eq!(2, ines.stickers());
        assert_eq!(1, ines.count(Kind::Video));
        assert_eq!(1, ines.count(Kind::Document));
        assert_eq!(1, hugo.count(Kind::Photo));
        assert_eq!(1, hugo.count(Kind::Voice));
        assert_eq!(1, hugo.count(Kind::Contact));
        assert_eq!(0, ines.words + hugo.words);
        assert_eq!(7, s.media_count());
        assert!(s.stickers_known());
    }

    #[test]
    fn android_export_without_media_cannot_tell_stickers() {
        let s = stats("01/01/2026 10:00 - A: <Médias omis>\n01/01/2026 10:01 - B: <Media omitted>\n01/01/2026 10:02 - B: ok");
        assert_eq!(2, s.count(Kind::Media));
        assert_eq!(0, s.stickers());
        assert!(!s.stickers_known());
    }

    #[test]
    fn iphone_export_french_and_english() {
        let text = "\
[15/09/2026 18:02:41] Coloc: \u{200E}Les messages et les appels sont chiffrés de bout en bout. Aucun tiers, pas même WhatsApp, ne peut les lire ou les écouter.
\u{200E}[15/09/2026 18:02:50] Coloc: \u{200E}Inès a créé le groupe « Coloc »
\u{200E}[15/09/2026 18:03:00] Coloc: \u{200E}Inès a ajouté Hugo
[15/09/2026 21:02:10] Hugo: Salut
\u{200E}[15/09/2026 21:02:28] Inès: \u{200E}sticker omis
\u{200E}[15/09/2026 21:02:30] Inès: \u{200E}image absente
\u{200E}[15/09/2026 21:03:00] Hugo: \u{200E}audio omis
\u{200E}[15/09/2026 21:03:10] Hugo: \u{200E}GIF omis
\u{200E}[15/09/2026 21:04:00] Inès: \u{200E}Appel vocal manqué
\u{200E}[15/09/2026 21:05:00] Hugo: \u{200E}sticker omitted
\u{200E}[15/09/2026 21:05:30] Inès: \u{200E}<attached: 00000045-STICKER-2026-09-15-21-05-30.webp>
\u{200E}[15/09/2026 21:06:00] Hugo: \u{200E}Ce message a été supprimé.
\u{200E}[15/09/2026 21:07:00] Inès: \u{200E}Facture.pdf • 3 pages \u{200E}document omis
[15/09/2026 21:08:00] Hugo: Appel vidéo ce soir ?";
        let s = stats(text);
        let mut names: Vec<&str> = s.people.iter().map(|p| p.name.as_str()).collect();
        names.sort_unstable();
        assert_eq!(vec!["Hugo", "Inès"], names);
        let ines = s.people.iter().find(|p| p.name == "Inès").unwrap();
        let hugo = s.people.iter().find(|p| p.name == "Hugo").unwrap();
        assert_eq!(2, ines.stickers());
        assert_eq!(1, hugo.stickers());
        assert_eq!(1, ines.count(Kind::Photo));
        assert_eq!(1, ines.count(Kind::Call));
        assert_eq!(1, ines.count(Kind::Document));
        assert_eq!(1, hugo.count(Kind::Voice));
        assert_eq!(1, hugo.count(Kind::Gif));
        assert_eq!(1, hugo.deleted());
        assert_eq!(2, hugo.texts());
        assert_eq!(1 + 4, hugo.words);
        assert_eq!(11, s.messages.len());
    }

    #[test]
    fn android_notices_with_a_colon_are_not_people() {
        let s = stats(
            "\
15/09/2026 18:02 - Les messages et les appels sont chiffrés de bout en bout.
15/09/2026 18:03 - Inès a changé le sujet de « Coloc » en « Soirée : samedi »
15/09/2026 18:04 - Hugo changed the subject from \"a\" to \"b: c\"
15/09/2026 18:05 - Inès: on dit quoi : 21h ?
15/09/2026 18:06 - Hugo: ok",
        );
        let authors: Vec<&str> = s.messages.iter().map(|m| m.author.as_str()).collect();
        assert_eq!(vec!["Inès", "Hugo"], authors);
        assert_eq!("on dit quoi : 21h ?", s.messages[0].text);
    }

    #[test]
    fn edited_and_deleted() {
        let s = stats(
            "\
01/01/2026 10:00 - A: Salut à tous <Ce message a été modifié>
01/01/2026 10:01 - B: This message was deleted
01/01/2026 10:02 - B: Hello <This message was edited>
01/01/2026 10:03 - A: Vous avez supprimé ce message",
        );
        assert_eq!("Salut à tous", s.messages[0].text);
        assert!(s.messages[0].edited);
        assert_eq!(2, s.edited());
        assert_eq!(2, s.count(Kind::Deleted));
        assert_eq!(4, s.words());
        assert_eq!(0, s.media_count());
    }

    #[test]
    fn more_numbers_per_person() {
        let s = stats(
            "\
05/01/2026 01:30 - A: Tu dors ? 😴
05/01/2026 01:31 - A: allo
05/01/2026 01:32 - A: regarde https://example.com 😴😂
05/01/2026 09:00 - B: Non
07/01/2026 09:00 - B: Bon",
        );
        let a = s.people.iter().find(|p| p.name == "A").unwrap();
        let b = s.people.iter().find(|p| p.name == "B").unwrap();
        assert_eq!(3, a.longest_burst);
        assert_eq!(3, a.night);
        assert_eq!(1, a.links);
        assert_eq!(3, a.emojis);
        assert_eq!(Some("😴"), a.favorite_emoji.as_deref());
        assert!((a.words_per_message().unwrap() - (5.0 / 3.0)).abs() < 0.001);
        assert_eq!(2, b.active_days);
        assert_eq!(3, s.days);
        assert_eq!(2, s.active_days);
        assert_eq!(1, s.longest_day_streak);
        assert_eq!(
            Some(DayCount {
                epoch_day: epoch_day_of(NaiveDate::from_ymd_opt(2026, 1, 5).unwrap()),
                messages: 4
            }),
            s.busiest_day
        );
        assert_eq!(2 * 86_400, s.longest_silence);
        assert_eq!(4, s.weekdays[0]); // Monday 5 Jan 2026
        assert_eq!(1, s.weekdays[2]);
    }

    #[test]
    fn nights_left_out() {
        let s = stats(
            "\
01/01/2026 01:00 - A: dodo ?
01/01/2026 09:00 - B: oui",
        );
        assert_eq!(
            8 * 3_600,
            s.replies_with_options(ReplyOptions {
                gap: Gap::H24,
                nights: false,
                real_wait: false,
            })
            .all[0]
        );
        assert_eq!(
            2 * 3_600,
            s.replies_with_options(ReplyOptions {
                gap: Gap::H24,
                nights: true,
                real_wait: false,
            })
            .all[0]
        );
        let night = stats("01/01/2026 02:00 - A: t'es là ?\n01/01/2026 02:03 - B: oui");
        assert_eq!(
            180,
            night
                .replies_with_options(ReplyOptions {
                    gap: Gap::H24,
                    nights: true,
                    real_wait: false,
                })
                .all[0]
        );
    }

    #[test]
    fn real_wait_starts_at_the_first_message_of_the_run() {
        let s = stats(
            "\
01/01/2026 10:00 - A: hé
01/01/2026 10:20 - A: tu es là ?
01/01/2026 10:25 - B: oui",
        );
        assert_eq!(
            vec![300],
            s.replies_with_options(ReplyOptions::default()).all
        );
        assert_eq!(
            vec![1_500],
            s.replies_with_options(ReplyOptions {
                real_wait: true,
                ..ReplyOptions::default()
            })
            .all
        );
    }

    #[test]
    fn pairs_records_and_unanswered() {
        let s = stats(
            "\
01/01/2026 10:00 - A: a
01/01/2026 10:01 - B: b
01/01/2026 10:02 - A: c
01/01/2026 10:05 - B: d
01/01/2026 10:06 - C: e
01/01/2026 10:16 - A: on mange où ?
02/01/2026 18:00 - B: salut
02/01/2026 18:00 - B: ça va ? un très long message avec beaucoup de mots pour le record",
        );
        let r = s.replies_with_options(ReplyOptions {
            gap: Gap::H6,
            ..ReplyOptions::default()
        });
        let ab = r
            .pairs
            .iter()
            .find(|p| p.from.name == "A" && p.to.name == "B")
            .unwrap();
        assert_eq!(2, ab.count);
        assert!((ab.average.unwrap() - 120.0).abs() < 0.01);
        assert_eq!(
            1,
            r.rows
                .iter()
                .find(|row| row.person.name == "A")
                .unwrap()
                .unanswered
        );
        assert_eq!(
            0,
            r.rows
                .iter()
                .find(|row| row.person.name == "B")
                .unwrap()
                .unanswered
        );
        assert_eq!(60, r.fastest.as_ref().unwrap().seconds);
        assert_eq!("A", r.slowest.as_ref().unwrap().person);
        assert_eq!("B", s.longest_message.as_ref().unwrap().person);
        assert_eq!("B", s.longest_monologue.as_ref().unwrap().person);
        assert_eq!(2, s.longest_monologue.as_ref().unwrap().value);
        let talkative = r.talkative_pairs();
        let mut first_pair = vec![
            talkative[0].0 .0.name.as_str(),
            talkative[0].0 .1.name.as_str(),
        ];
        first_pair.sort_unstable();
        assert_eq!(vec!["A", "B"], first_pair);
    }

    #[test]
    fn trimmed_mean_leaves_extremes_out() {
        let mut a = vec![60_i64; 9];
        a.push(100_000);
        assert!((ChatStats::trimmed_mean(&a).unwrap() - 60.0).abs() < 0.01);
        assert!((ChatStats::mean(&a).unwrap() - 10_054.0).abs() < 0.01);
    }

    #[test]
    fn words_and_sites() {
        let s = stats(
            "\
01/01/2026 10:00 - A: grave mdr regarde https://youtu.be/abc
01/01/2026 10:01 - B: mdr
01/01/2026 10:02 - A: grave mdr les https://www.tiktok.com/@x et https://youtube.com/watch?v=1",
        );
        assert_eq!(
            vec![("YouTube".to_string(), 2), ("TikTok".to_string(), 1)],
            s.sites
        );
        let mut a_words = s
            .people
            .iter()
            .find(|p| p.name == "A")
            .unwrap()
            .top_words
            .clone();
        a_words.sort_by(|x, y| x.0.cmp(&y.0));
        assert_eq!(
            vec![("grave".to_string(), 2), ("mdr".to_string(), 2)],
            a_words
        );
    }

    #[test]
    fn periods_by_month_for_long_discussions() {
        let s = stats("15/01/2026 10:00 - A: a\n15/01/2026 10:01 - B: b\n02/04/2026 10:00 - A: c\n02/04/2026 10:05 - B: d");
        assert!(!s.weekly());
        let labels: Vec<String> = s.periods.iter().map(Period::label).collect();
        assert_eq!(vec!["janv.", "févr.", "mars", "avr."], labels);
        let counts: Vec<usize> = s.periods.iter().map(|p| p.messages).collect();
        assert_eq!(vec![2, 0, 0, 2], counts);
        let r = s.replies(Gap::DEFAULT);
        assert_eq!(4, r.per_period.len());
        assert!((r.per_period.last().unwrap().unwrap() - 300.0).abs() < 0.01);
        assert!(r.per_period[1].is_none());
    }
}
