//! Random password, French Diceware passphrase, and PIN generator + strength estimator
//! (`core/password/Passwords.kt` & `WordList.kt` mirror).

use crate::wordlist::WORD_LIST;
use rand::{Rng, RngExt};

/// Generator mode matching `PasswordMode`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum PasswordMode {
    Random,
    Passphrase,
    Pin,
    Check,
}

impl PasswordMode {
    pub fn label(self) -> &'static str {
        match self {
            Self::Random => "Solide",
            Self::Passphrase => "Facile à retenir",
            Self::Pin => "Code PIN",
            Self::Check => "Tester le mien",
        }
    }
}

/// Word separator for passphrases matching `Separator`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Separator {
    Dash,
    Dot,
    Underscore,
    Space,
}

impl Separator {
    pub fn label(self) -> &'static str {
        match self {
            Self::Dash => "-",
            Self::Dot => ".",
            Self::Underscore => "_",
            Self::Space => "Espace",
        }
    }

    pub fn text(self) -> &'static str {
        match self {
            Self::Dash => "-",
            Self::Dot => ".",
            Self::Underscore => "_",
            Self::Space => " ",
        }
    }
}

/// All generator settings matching `PasswordOptions`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PasswordOptions {
    pub length: usize,
    pub lower: bool,
    pub upper: bool,
    pub digits: bool,
    pub symbols: bool,
    pub avoid_ambiguous: bool,
    pub words: usize,
    pub separator: Separator,
    pub capitalize: bool,
    pub add_number: bool,
    pub pin_length: usize,
}

impl Default for PasswordOptions {
    fn default() -> Self {
        Self {
            length: 20,
            lower: true,
            upper: true,
            digits: true,
            symbols: true,
            avoid_ambiguous: false,
            words: 5,
            separator: Separator::Dash,
            capitalize: true,
            add_number: true,
            pin_length: 6,
        }
    }
}

impl PasswordOptions {
    /// Clamps numeric fields to valid bounds and ensures at least one character class is enabled.
    pub fn normalized(&self) -> Self {
        let any = self.lower || self.upper || self.digits || self.symbols;
        Self {
            length: self.length.clamp(MIN_LENGTH, MAX_LENGTH),
            lower: self.lower || !any,
            upper: self.upper,
            digits: self.digits,
            symbols: self.symbols,
            avoid_ambiguous: self.avoid_ambiguous,
            words: self.words.clamp(MIN_WORDS, MAX_WORDS),
            separator: self.separator,
            capitalize: self.capitalize,
            add_number: self.add_number,
            pin_length: self.pin_length.clamp(MIN_PIN, MAX_PIN),
        }
    }
}

/// Generated password with its estimated entropy bits and mode.
#[derive(Debug, Clone, PartialEq)]
pub struct GeneratedPassword {
    pub text: String,
    pub bits: f64,
    pub mode: PasswordMode,
}

/// Five-step strength gauge matching `Strength`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub enum Strength {
    VeryWeak = 1,
    Weak = 2,
    Fair = 3,
    Strong = 4,
    VeryStrong = 5,
}

impl Strength {
    pub fn label(self) -> &'static str {
        match self {
            Self::VeryWeak => "Très faible",
            Self::Weak => "Faible",
            Self::Fair => "Moyen",
            Self::Strong => "Fort",
            Self::VeryStrong => "Très fort",
        }
    }

    pub fn segments(self) -> u8 {
        self as u8
    }

    /// Maps entropy bits to one of the five strength levels matching `Strength.of`.
    pub fn of(bits: f64) -> Self {
        if bits < 28.0 {
            Self::VeryWeak
        } else if bits < 40.0 {
            Self::Weak
        } else if bits < 60.0 {
            Self::Fair
        } else if bits < 80.0 {
            Self::Strong
        } else {
            Self::VeryStrong
        }
    }
}

/// Strength analysis result for a user-supplied password matching `Checked`.
#[derive(Debug, Clone, PartialEq)]
pub struct Checked {
    pub bits: f64,
    pub tips: Vec<String>,
    pub common: bool,
}

impl Checked {
    pub fn strength(&self) -> Strength {
        Strength::of(self.bits)
    }
}

pub const MIN_LENGTH: usize = 8;
pub const MAX_LENGTH: usize = 64;
pub const MIN_WORDS: usize = 3;
pub const MAX_WORDS: usize = 8;
pub const MIN_PIN: usize = 4;
pub const MAX_PIN: usize = 12;

pub const LOWER: &str = "abcdefghijklmnopqrstuvwxyz";
pub const UPPER: &str = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
pub const DIGITS: &str = "0123456789";
pub const SYMBOLS: &str = "!#$%&*+-=?@^_~.,;:";
pub const AMBIGUOUS: &str = "Il1O0o";
pub const GUESSES_PER_SECOND: f64 = 1e10;

const EXTRA_SYMBOLS: &str = " \"'\\/()[]{}<>|`";

/// Most used passwords (French & worldwide lists), lowercase, in exact Kotlin insertion order.
const COMMON: [&str; 56] = [
    "123456",
    "1234567",
    "12345678",
    "123456789",
    "1234567890",
    "000000",
    "111111",
    "123123",
    "654321",
    "password",
    "motdepasse",
    "azerty",
    "azertyuiop",
    "qwerty",
    "qwertyuiop",
    "soleil",
    "doudou",
    "loulou",
    "chouchou",
    "bonjour",
    "marseille",
    "nicolas",
    "camille",
    "jetaime",
    "iloveyou",
    "princesse",
    "football",
    "coucou",
    "chocolat",
    "admin",
    "welcome",
    "dragon",
    "monkey",
    "sunshine",
    "superman",
    "batman",
    "pokemon",
    "liverpool",
    "abc123",
    "letmein",
    "master",
    "secret",
    "toto",
    "test",
    "minecraft",
    "naruto",
    "chelsea",
    "arsenal",
    "psg",
    "paris",
    "france",
    "julien",
    "thomas",
    "marie",
    "nathalie",
    "anniversaire",
];

/// Keyboard walks in exact Kotlin order.
const KEYBOARD: [&str; 9] = [
    "azerty", "qwerty", "qsdfgh", "asdfgh", "wxcvbn", "zxcvbn", "uiop", "1234", "abcd",
];

/// Number of words in the embedded French Diceware list (`1212`).
pub fn word_count() -> usize {
    WORD_LIST.len()
}

/// Generates a password using the OS-seeded CSPRNG (`rand::rng()`).
pub fn generate(mode: PasswordMode, options: &PasswordOptions) -> GeneratedPassword {
    generate_with_rng(mode, options, &mut rand::rng())
}

/// Generates a password using an explicit RNG (for deterministic tests).
pub fn generate_with_rng<R: Rng + ?Sized>(
    mode: PasswordMode,
    options: &PasswordOptions,
    rng: &mut R,
) -> GeneratedPassword {
    let o = options.normalized();
    match mode {
        PasswordMode::Passphrase => passphrase_with_rng(&o, rng),
        PasswordMode::Pin => pin_with_rng(o.pin_length, rng),
        PasswordMode::Random | PasswordMode::Check => random_password_with_rng(&o, rng),
    }
}

/// Active character pools for `options`, with ambiguous glyphs removed if requested.
pub fn classes(options: &PasswordOptions) -> Vec<String> {
    let o = options.normalized();
    let mut raw = Vec::with_capacity(4);
    if o.lower {
        raw.push(LOWER);
    }
    if o.upper {
        raw.push(UPPER);
    }
    if o.digits {
        raw.push(DIGITS);
    }
    if o.symbols {
        raw.push(SYMBOLS);
    }
    raw.into_iter()
        .map(|set| {
            if o.avoid_ambiguous {
                set.chars().filter(|&c| !AMBIGUOUS.contains(c)).collect()
            } else {
                set.to_string()
            }
        })
        .collect()
}

/// Generates a random password with at least one character from each enabled class, shuffled.
pub fn random_password(options: &PasswordOptions) -> GeneratedPassword {
    random_password_with_rng(options, &mut rand::rng())
}

pub fn random_password_with_rng<R: Rng + ?Sized>(
    options: &PasswordOptions,
    rng: &mut R,
) -> GeneratedPassword {
    let o = options.normalized();
    let cls = classes(&o);
    let pool: Vec<char> = cls.iter().flat_map(|s| s.chars()).collect();
    let mut chars = Vec::with_capacity(o.length);
    for set in &cls {
        let set_chars: Vec<char> = set.chars().collect();
        chars.push(set_chars[rng.random_range(0..set_chars.len())]);
    }
    while chars.len() < o.length {
        chars.push(pool[rng.random_range(0..pool.len())]);
    }
    fisher_yates_shuffle(&mut chars, rng);
    let bits = (o.length as f64) * (pool.len() as f64).log2();
    GeneratedPassword {
        text: chars.into_iter().collect(),
        bits,
        mode: PasswordMode::Random,
    }
}

/// Generates a French Diceware passphrase matching `Passwords.passphrase`.
pub fn passphrase(options: &PasswordOptions) -> GeneratedPassword {
    passphrase_with_rng(options, &mut rand::rng())
}

pub fn passphrase_with_rng<R: Rng + ?Sized>(
    options: &PasswordOptions,
    rng: &mut R,
) -> GeneratedPassword {
    let o = options.normalized();
    let list_len = WORD_LIST.len();
    let mut words: Vec<String> = (0..o.words)
        .map(|_| {
            let w = WORD_LIST[rng.random_range(0..list_len)];
            if o.capitalize {
                capitalize_ascii(w)
            } else {
                w.to_string()
            }
        })
        .collect();
    let mut bits = (o.words as f64) * (list_len as f64).log2();
    if o.add_number {
        let at = rng.random_range(0..words.len());
        let num = rng.random_range(0..100u32);
        words[at].push_str(&num.to_string());
        bits += 100.0_f64.log2() + (words.len() as f64).log2();
    }
    GeneratedPassword {
        text: words.join(o.separator.text()),
        bits,
        mode: PasswordMode::Passphrase,
    }
}

/// Generates a non-trivial numeric PIN matching `Passwords.pin`.
pub fn pin(length: usize) -> GeneratedPassword {
    pin_with_rng(length, &mut rand::rng())
}

pub fn pin_with_rng<R: Rng + ?Sized>(length: usize, rng: &mut R) -> GeneratedPassword {
    let n = length.clamp(MIN_PIN, MAX_PIN);
    let digit_bytes = DIGITS.as_bytes();
    let code = loop {
        let candidate: String = (0..n)
            .map(|_| digit_bytes[rng.random_range(0..10)] as char)
            .collect();
        if !trivial_pin(&candidate) {
            break candidate;
        }
    };
    GeneratedPassword {
        text: code,
        bits: (n as f64) * 10.0_f64.log2(),
        mode: PasswordMode::Pin,
    }
}

/// True if `code` has length >= 2 and all adjacent character deltas are equal and in `-1..=1`.
pub fn trivial_pin(code: &str) -> bool {
    let chars: Vec<char> = code.chars().collect();
    if chars.len() < 2 {
        return false;
    }
    let first = chars[1] as i32 - chars[0] as i32;
    if !(-1..=1).contains(&first) {
        return false;
    }
    chars
        .windows(2)
        .all(|pair| (pair[1] as i32 - pair[0] as i32) == first)
}

/// Estimates the strength of a user-typed password matching `Passwords.check`.
pub fn check(password: &str) -> Checked {
    if password.is_empty() {
        return Checked {
            bits: 0.0,
            tips: Vec::new(),
            common: false,
        };
    }
    let folded = password.to_lowercase();
    let trimmed_common =
        folded.trim_end_matches(|c: char| c.is_numeric() || matches!(c, '!' | '.' | '?'));
    if COMMON.contains(&folded.as_str()) || COMMON.contains(&trimmed_common) {
        return Checked {
            bits: 4.0,
            tips: vec![
                "C'est l'un des mots de passe les plus utilisés : il est essayé en premier."
                    .to_string(),
            ],
            common: true,
        };
    }

    let chars: Vec<char> = password.chars().collect();
    let has_lower = chars.iter().any(|c| c.is_lowercase());
    let has_upper = chars.iter().any(|c| c.is_uppercase());
    let has_digit = chars.iter().any(|c| c.is_numeric());
    let has_symbol = chars
        .iter()
        .any(|&c| SYMBOLS.contains(c) || EXTRA_SYMBOLS.contains(c));
    let has_non_ascii = chars.iter().any(|&c| (c as u32) > 127);

    let mut pool: usize = 0;
    if has_lower {
        pool += 26;
    }
    if has_upper {
        pool += 26;
    }
    if has_digit {
        pool += 10;
    }
    if has_symbol {
        pool += 33;
    }
    if has_non_ascii {
        pool += 60;
    }
    let pool_f = (pool.max(2)) as f64;

    let mut effective = 0.0_f64;
    for (i, &c) in chars.iter().enumerate() {
        effective += if i == 0 {
            1.0
        } else if c == chars[i - 1] {
            0.2
        } else if (c as i32 - chars[i - 1] as i32).abs() == 1 {
            0.35
        } else {
            1.0
        };
    }
    let mut bits = effective * pool_f.log2();
    let mut tips = Vec::new();

    // Preserve first-match tie breaking matching Kotlin LinkedHashSet `maxBy`.
    let mut longest: Option<&str> = None;
    for &w in COMMON.iter().chain(KEYBOARD.iter()) {
        if w.len() >= 4 && folded.contains(w) && longest.is_none_or(|cur| w.len() > cur.len()) {
            longest = Some(w);
        }
    }
    if let Some(word) = longest {
        bits -= (word.len() as f64) * pool_f.log2() - 10.0;
        push_unique(
            &mut tips,
            format!("Évite « {word} » : il fait partie des listes que les pirates essaient."),
        );
    }
    bits = bits.max(1.0);

    if chars.len() < 12 {
        push_unique(
            &mut tips,
            "Allonge-le : 12 caractères au moins, 16 c'est mieux.".to_string(),
        );
    }
    let kinds = usize::from(has_lower)
        + usize::from(has_upper)
        + usize::from(has_digit)
        + usize::from(chars.iter().any(|c| !c.is_alphanumeric()));
    if kinds < 3 {
        push_unique(
            &mut tips,
            "Mélange minuscules, majuscules, chiffres et symboles.".to_string(),
        );
    }
    if effective < (chars.len() as f64) - 1.5 {
        push_unique(
            &mut tips,
            "Évite les répétitions et les suites (aaa, 1234, abcd).".to_string(),
        );
    }
    if Strength::of(bits) >= Strength::Strong && tips.is_empty() {
        push_unique(&mut tips, "Bien. Garde-le pour un seul site.".to_string());
    }

    Checked {
        bits,
        tips,
        common: false,
    }
}

/// Average brute-force crack time in French at `10^10` guesses/sec, matching `Passwords.crackTime`.
pub fn crack_time(bits: f64) -> String {
    if bits <= 0.0 {
        return "instantané".to_string();
    }
    let seconds = 2.0_f64.powf(bits - 1.0) / GUESSES_PER_SECOND;
    let minute = 60.0;
    let hour = 60.0 * minute;
    let day = 24.0 * hour;
    let year = 365.25 * day;

    if seconds < 1.0 {
        "instantané".to_string()
    } else if seconds < minute {
        plural_unit(seconds, "seconde")
    } else if seconds < hour {
        plural_unit(seconds / minute, "minute")
    } else if seconds < day {
        plural_unit(seconds / hour, "heure")
    } else if seconds < 31.0 * day {
        plural_unit(seconds / day, "jour")
    } else if seconds < year {
        format!("{} mois", (seconds / (30.4 * day)) as i64)
    } else if seconds < 1_000.0 * year {
        plural_unit(seconds / year, "an")
    } else if seconds < 1e6 * year {
        "des milliers d'années".to_string()
    } else if seconds < 1e9 * year {
        "des millions d'années".to_string()
    } else {
        "des milliards d'années".to_string()
    }
}

/// Rounded-down entropy string matching `Passwords.bitsText` (`"128 bits"`).
pub fn bits_text(bits: f64) -> String {
    format!("{} bits", bits as i32)
}

fn plural_unit(value: f64, unit: &str) -> String {
    let n = (value as i64).max(1);
    if n > 1 {
        format!("{n} {unit}s")
    } else {
        format!("1 {unit}")
    }
}

fn capitalize_ascii(word: &str) -> String {
    let mut chars = word.chars();
    match chars.next() {
        None => String::new(),
        Some(first) => {
            let mut out = String::with_capacity(word.len());
            out.push(first.to_ascii_uppercase());
            out.push_str(chars.as_str());
            out
        }
    }
}

fn fisher_yates_shuffle<T, R: Rng + ?Sized>(slice: &mut [T], rng: &mut R) {
    for i in (1..slice.len()).rev() {
        let j = rng.random_range(0..=i);
        slice.swap(i, j);
    }
}

fn push_unique(list: &mut Vec<String>, item: String) {
    if !list.contains(&item) {
        list.push(item);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use rand::{rngs::StdRng, SeedableRng};
    use std::collections::HashSet;

    fn seeded(seed: u64) -> StdRng {
        StdRng::seed_from_u64(seed)
    }

    #[test]
    fn random_has_length_and_one_of_each_kind() {
        let opts = PasswordOptions {
            length: 8,
            ..Default::default()
        };
        for i in 0..200u64 {
            let p = random_password_with_rng(&opts, &mut seeded(i)).text;
            assert_eq!(8, p.len());
            assert!(p.chars().any(|c| LOWER.contains(c)), "{p}");
            assert!(p.chars().any(|c| UPPER.contains(c)), "{p}");
            assert!(p.chars().any(|c| DIGITS.contains(c)), "{p}");
            assert!(p.chars().any(|c| SYMBOLS.contains(c)), "{p}");
        }
    }

    #[test]
    fn only_chosen_kinds() {
        let opts = PasswordOptions {
            length: 40,
            upper: false,
            symbols: false,
            ..Default::default()
        };
        let p = random_password_with_rng(&opts, &mut seeded(42)).text;
        assert!(p.chars().all(|c| LOWER.contains(c) || DIGITS.contains(c)));
    }

    #[test]
    fn nothing_ambiguous_when_asked() {
        let opts = PasswordOptions {
            length: 64,
            avoid_ambiguous: true,
            ..Default::default()
        };
        for i in 0..50u64 {
            let p = random_password_with_rng(&opts, &mut seeded(i)).text;
            assert!(p.chars().all(|c| !AMBIGUOUS.contains(c)), "{p}");
        }
    }

    #[test]
    fn no_kind_turns_lowercase_back_on() {
        let opts = PasswordOptions {
            lower: false,
            upper: false,
            digits: false,
            symbols: false,
            ..Default::default()
        };
        let p = random_password_with_rng(&opts, &mut seeded(42)).text;
        assert!(p.chars().all(|c| LOWER.contains(c)));
    }

    #[test]
    fn length_is_clamped() {
        assert_eq!(
            MIN_LENGTH,
            random_password_with_rng(
                &PasswordOptions {
                    length: 2,
                    ..Default::default()
                },
                &mut seeded(42)
            )
            .text
            .len()
        );
        assert_eq!(
            MAX_LENGTH,
            random_password_with_rng(
                &PasswordOptions {
                    length: 500,
                    ..Default::default()
                },
                &mut seeded(42)
            )
            .text
            .len()
        );
    }

    #[test]
    fn bits_of_random_password() {
        let g = random_password_with_rng(&PasswordOptions::default(), &mut seeded(42));
        let pool = 26 + 26 + 10 + SYMBOLS.len();
        assert!((g.bits - 20.0 * (pool as f64).log2()).abs() < 1e-9);
        assert_eq!(Strength::VeryStrong, Strength::of(g.bits));
    }

    #[test]
    fn passphrase_words_separator_and_number() {
        let opts = PasswordOptions {
            words: 4,
            separator: Separator::Dot,
            capitalize: true,
            add_number: true,
            ..Default::default()
        };
        let g = passphrase_with_rng(&opts, &mut seeded(42));
        let parts: Vec<&str> = g.text.split('.').collect();
        assert_eq!(4, parts.len());
        assert!(parts
            .iter()
            .all(|w| w.chars().next().unwrap().is_uppercase()));
        assert_eq!(
            1,
            parts
                .iter()
                .filter(|w| w.chars().last().unwrap().is_ascii_digit())
                .count()
        );
        let expected = 4.0 * (word_count() as f64).log2() + 100.0_f64.log2() + 2.0;
        assert!((g.bits - expected).abs() < 1e-9);
    }

    #[test]
    fn plain_passphrase() {
        let opts = PasswordOptions {
            words: 6,
            separator: Separator::Space,
            capitalize: false,
            add_number: false,
            ..Default::default()
        };
        let g = passphrase_with_rng(&opts, &mut seeded(42));
        let parts: Vec<&str> = g.text.split(' ').collect();
        assert_eq!(6, parts.len());
        assert!(parts
            .iter()
            .all(|w| w.bytes().all(|b| b.is_ascii_lowercase())));
    }

    #[test]
    fn word_list_is_clean_and_big() {
        assert_eq!(1212, WORD_LIST.len());
        let unique: HashSet<&str> = WORD_LIST.iter().copied().collect();
        assert_eq!(WORD_LIST.len(), unique.len());
        assert!(WORD_LIST
            .iter()
            .all(|w| (3..=9).contains(&w.len()) && w.bytes().all(|b| b.is_ascii_lowercase())));
    }

    #[test]
    fn pin_is_digits_and_never_trivial() {
        for i in 0..500u64 {
            let g = pin_with_rng(4, &mut seeded(i));
            assert_eq!(4, g.text.len());
            assert!(g.text.bytes().all(|b| b.is_ascii_digit()));
            assert!(!trivial_pin(&g.text), "{}", g.text);
        }
        assert!(trivial_pin("1111"));
        assert!(trivial_pin("1234"));
        assert!(trivial_pin("9876"));
        assert!(!trivial_pin("1357"));
    }

    #[test]
    fn generate_follows_mode() {
        let o = PasswordOptions::default();
        assert_eq!(
            PasswordMode::Pin,
            generate_with_rng(PasswordMode::Pin, &o, &mut seeded(42)).mode
        );
        assert_eq!(
            PasswordMode::Passphrase,
            generate_with_rng(PasswordMode::Passphrase, &o, &mut seeded(42)).mode
        );
        assert_eq!(
            PasswordMode::Random,
            generate_with_rng(PasswordMode::Check, &o, &mut seeded(42)).mode
        );
    }

    #[test]
    fn secure_generator_differs() {
        let a = generate(PasswordMode::Random, &PasswordOptions::default());
        let b = generate(PasswordMode::Random, &PasswordOptions::default());
        assert_ne!(a.text, b.text);
    }

    #[test]
    fn common_passwords_are_very_weak() {
        for pw in ["azerty", "123456", "Soleil", "motdepasse!", "doudou2"] {
            let c = check(pw);
            assert!(c.common, "{pw}");
            assert_eq!(Strength::VeryWeak, c.strength(), "{pw}");
        }
    }

    #[test]
    fn check_ranks_passwords() {
        assert_eq!(0.0, check("").bits);
        assert!(check("aaaaaaaa").strength() <= Strength::Weak);
        assert!(check("abcdefgh").strength() <= Strength::Weak);
        assert_eq!(Strength::VeryStrong, check("Tq7#vLp2!xR9@mZw").strength());
        assert!(check("azerty2024!").strength() <= Strength::Fair);
        assert!(check("short").tips.iter().any(|t| t.contains("Allonge")));
    }

    #[test]
    fn crack_times_and_thresholds() {
        assert_eq!("instantané", crack_time(10.0));
        assert_eq!("des milliards d'années", crack_time(128.0));
        assert_eq!("54 secondes", crack_time(40.0));
        assert_eq!("1 jour", crack_time(51.0));
        assert_eq!("128 bits", bits_text(128.9));

        assert_eq!(Strength::VeryWeak, Strength::of(10.0));
        assert_eq!(Strength::Weak, Strength::of(30.0));
        assert_eq!(Strength::Fair, Strength::of(50.0));
        assert_eq!(Strength::Strong, Strength::of(70.0));
        assert_eq!(Strength::VeryStrong, Strength::of(90.0));
    }
}
