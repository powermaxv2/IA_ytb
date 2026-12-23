//! Unit converter covering all 9 Gulp categories (length, mass, temperature, speed,
//! cooking with ingredient densities, area, volume, data, time), French/fraction query parsing,
//! and French significant-digit formatting.
//!
//! Mirrors `core/units/Units.kt`.

use std::fmt;

use gulp_foundation::fmt::FRENCH_THOUSANDS_SEP;
use serde::{Deserialize, Serialize};

/// Longest user input string accepted by the converter field.
pub const MAX_INPUT: usize = 40;

/// Non-breaking space separating number and unit symbol in French typography (`"20\u{00A0}°C"`).
pub const NBSP: char = '\u{00A0}';

/// Measurement category displayed as top-level chips.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Quantity {
    Length,
    Mass,
    Temperature,
    Speed,
    Cooking,
    Area,
    Volume,
    Data,
    Time,
}

impl Quantity {
    /// All 9 categories in UI chip order.
    pub const ALL: &'static [Quantity] = &[
        Self::Length,
        Self::Mass,
        Self::Temperature,
        Self::Speed,
        Self::Cooking,
        Self::Area,
        Self::Volume,
        Self::Data,
        Self::Time,
    ];

    /// French chip label matching `Quantity.label`.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Length => "Longueur",
            Self::Mass => "Poids",
            Self::Temperature => "Température",
            Self::Speed => "Vitesse",
            Self::Cooking => "Cuisine",
            Self::Area => "Surface",
            Self::Volume => "Volume",
            Self::Data => "Données",
            Self::Time => "Durée",
        }
    }
}

/// One measurement unit (`base = value * factor + offset`).
///
/// For [`Quantity::Cooking`], units with `mass == true` map to grams and `mass == false`
/// map to millilitres; converting between mass and volume uses an [`Ingredient`]'s density.
#[derive(Debug, Clone, Copy, Serialize)]
pub struct MeasureUnit {
    /// Stable persisted identifier (never rename).
    pub id: &'static str,
    pub quantity: Quantity,
    pub name: &'static str,
    pub symbol: &'static str,
    pub factor: f64,
    pub offset: f64,
    /// Extra folded keywords the user may type (in addition to `symbol` and `name`).
    pub aliases: &'static [&'static str],
    pub mass: bool,
}

impl PartialEq for MeasureUnit {
    fn eq(&self, other: &Self) -> bool {
        self.id == other.id
    }
}

impl Eq for MeasureUnit {}

impl fmt::Display for MeasureUnit {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.id)
    }
}

impl MeasureUnit {
    /// Converts `value` from this unit into its quantity's base unit.
    pub fn to_base(&self, value: f64) -> f64 {
        value * self.factor + self.offset
    }

    /// Converts a base-unit `base` value into this unit.
    pub fn from_base(&self, base: f64) -> f64 {
        (base - self.offset) / self.factor
    }

    /// Checks whether a normalized alias key (`key(word)`) matches this unit's symbol, name, or aliases.
    pub fn has_alias_key(&self, k: &str) -> bool {
        if key(self.symbol) == k || key(self.name) == k {
            return true;
        }
        self.aliases.iter().any(|&a| key(a) == k)
    }
}

/// Cooking ingredient with its density in grams per millilitre (g/ml).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
pub enum Ingredient {
    #[default]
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

impl Ingredient {
    /// All 11 cooking ingredients in display order.
    pub const ALL: &'static [Ingredient] = &[
        Self::Water,
        Self::Milk,
        Self::Flour,
        Self::Sugar,
        Self::IcingSugar,
        Self::Butter,
        Self::Oil,
        Self::Rice,
        Self::Honey,
        Self::Oats,
        Self::Cocoa,
    ];

    /// French display name matching `Ingredient.label`.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Water => "Eau",
            Self::Milk => "Lait",
            Self::Flour => "Farine",
            Self::Sugar => "Sucre",
            Self::IcingSugar => "Sucre glace",
            Self::Butter => "Beurre",
            Self::Oil => "Huile",
            Self::Rice => "Riz",
            Self::Honey => "Miel",
            Self::Oats => "Flocons d'avoine",
            Self::Cocoa => "Cacao",
        }
    }

    /// Density in grams per millilitre (g/ml).
    pub const fn density(self) -> f64 {
        match self {
            Self::Water => 1.0,
            Self::Milk => 1.03,
            Self::Flour => 0.53,
            Self::Sugar => 0.85,
            Self::IcingSugar => 0.51,
            Self::Butter => 0.96,
            Self::Oil => 0.92,
            Self::Rice => 0.85,
            Self::Honey => 1.42,
            Self::Oats => 0.38,
            Self::Cocoa => 0.42,
        }
    }
}

/// Parsed free-text conversion query (`"5 km en mi"`).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Query {
    pub value: f64,
    pub from: Option<&'static MeasureUnit>,
    pub to: Option<&'static MeasureUnit>,
}

/// One row of a full-category conversion table.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Converted {
    pub unit: &'static MeasureUnit,
    pub value: f64,
}

const fn u(
    id: &'static str,
    quantity: Quantity,
    name: &'static str,
    symbol: &'static str,
    factor: f64,
    aliases: &'static [&'static str],
) -> MeasureUnit {
    MeasureUnit {
        id,
        quantity,
        name,
        symbol,
        factor,
        offset: 0.0,
        aliases,
        mass: false,
    }
}

const fn u_offset(
    id: &'static str,
    quantity: Quantity,
    name: &'static str,
    symbol: &'static str,
    factor: f64,
    offset: f64,
    aliases: &'static [&'static str],
) -> MeasureUnit {
    MeasureUnit {
        id,
        quantity,
        name,
        symbol,
        factor,
        offset,
        aliases,
        mass: false,
    }
}

const fn u_mass(
    id: &'static str,
    quantity: Quantity,
    name: &'static str,
    symbol: &'static str,
    factor: f64,
    aliases: &'static [&'static str],
) -> MeasureUnit {
    MeasureUnit {
        id,
        quantity,
        name,
        symbol,
        factor,
        offset: 0.0,
        aliases,
        mass: true,
    }
}

use Quantity::{
    Area as A, Cooking as C, Data as D, Length as L, Mass as M, Speed as S, Temperature as T,
    Time as H, Volume as V,
};

/// Complete static registry of all 75 units across all 9 categories, preserving Kotlin order.
pub static ALL: &[MeasureUnit] = &[
    // Length, in metres.
    u("mm", L, "Millimètre", "mm", 0.001, &["millimetres"]),
    u("cm", L, "Centimètre", "cm", 0.01, &["centimetres"]),
    u("m", L, "Mètre", "m", 1.0, &["metres", "meter", "meters"]),
    u(
        "km",
        L,
        "Kilomètre",
        "km",
        1000.0,
        &["kilometres", "kilometer", "kilometers", "bornes"],
    ),
    u(
        "in",
        L,
        "Pouce",
        "in",
        0.0254,
        &["pouces", "inch", "inches", "\""],
    ),
    u(
        "ft",
        L,
        "Pied",
        "ft",
        0.3048,
        &["pieds", "foot", "feet", "'"],
    ),
    u("yd", L, "Yard", "yd", 0.9144, &["yards"]),
    u("mi", L, "Mile", "mi", 1609.344, &["miles"]),
    u(
        "nmi",
        L,
        "Mille marin",
        "M",
        1852.0,
        &["milles marins", "nmi", "nautical mile"],
    ),
    // Mass, in kilograms.
    u("mg", M, "Milligramme", "mg", 1e-6, &["milligrammes"]),
    u(
        "g",
        M,
        "Gramme",
        "g",
        0.001,
        &["grammes", "gr", "gram", "grams"],
    ),
    u(
        "kg",
        M,
        "Kilogramme",
        "kg",
        1.0,
        &["kilos", "kilo", "kilogrammes"],
    ),
    u("t", M, "Tonne", "t", 1000.0, &["tonnes"]),
    u(
        "oz",
        M,
        "Once",
        "oz",
        0.028_349_523_125,
        &["onces", "ounce", "ounces"],
    ),
    u(
        "lb",
        M,
        "Livre (lb)",
        "lb",
        0.453_592_37,
        &["lbs", "livre", "livres", "pound", "pounds"],
    ),
    u("st", M, "Stone", "st", 6.350_293_18, &["stones"]),
    // Temperature, in degrees Celsius.
    u(
        "c",
        T,
        "Celsius",
        "°C",
        1.0,
        &["c", "degres", "degre", "degres celsius", "deg c"],
    ),
    u_offset(
        "f",
        T,
        "Fahrenheit",
        "°F",
        5.0 / 9.0,
        -160.0 / 9.0,
        &["f", "degres fahrenheit", "deg f"],
    ),
    u_offset("k", T, "Kelvin", "K", 1.0, -273.15, &["kelvins"]),
    u("th", T, "Thermostat (four)", "Th", 30.0, &["thermostat"]),
    // Speed, in metres per second.
    u(
        "kmh",
        S,
        "Kilomètre/heure",
        "km/h",
        1.0 / 3.6,
        &["kmh", "km h", "kilometres heure", "kph"],
    ),
    u(
        "ms",
        S,
        "Mètre/seconde",
        "m/s",
        1.0,
        &["m s", "metres seconde"],
    ),
    u(
        "mph",
        S,
        "Mile/heure",
        "mph",
        0.44704,
        &["mi/h", "miles heure"],
    ),
    u(
        "kn",
        S,
        "Nœud",
        "nd",
        1852.0 / 3600.0,
        &["noeud", "noeuds", "kn", "knot", "knots"],
    ),
    u("fts", S, "Pied/seconde", "ft/s", 0.3048, &["fps"]),
    u("mach", S, "Mach (au sol)", "Mach", 340.29, &[]),
    // Cooking: millilitres, or grams for mass units.
    u("cook-ml", C, "Millilitre", "ml", 1.0, &["millilitres"]),
    u("cook-cl", C, "Centilitre", "cl", 10.0, &["centilitres"]),
    u("cook-dl", C, "Décilitre", "dl", 100.0, &["decilitres"]),
    u(
        "cook-l",
        C,
        "Litre",
        "L",
        1000.0,
        &["litres", "liter", "liters"],
    ),
    u(
        "tsp",
        C,
        "Cuillère à café",
        "c. à c.",
        5.0,
        &[
            "cac",
            "c a c",
            "cc",
            "cuilleres a cafe",
            "tsp",
            "teaspoon",
            "teaspoons",
        ],
    ),
    u(
        "tbsp",
        C,
        "Cuillère à soupe",
        "c. à s.",
        15.0,
        &[
            "cas",
            "c a s",
            "cs",
            "cuilleres a soupe",
            "tbsp",
            "tablespoon",
            "tablespoons",
        ],
    ),
    u(
        "cup",
        C,
        "Tasse (cup US)",
        "cup",
        236.588_236_5,
        &["cups", "tasse", "tasses"],
    ),
    u("glass", C, "Verre (20 cl)", "verre", 200.0, &["verres"]),
    u(
        "cook-floz",
        C,
        "Once liquide US",
        "fl oz",
        29.573_529_562_5,
        &["floz"],
    ),
    u_mass(
        "cook-g",
        C,
        "Gramme",
        "g",
        1.0,
        &["grammes", "gr", "gram", "grams"],
    ),
    u_mass("cook-kg", C, "Kilogramme", "kg", 1000.0, &["kilos", "kilo"]),
    u_mass(
        "cook-oz",
        C,
        "Once",
        "oz",
        28.349_523_125,
        &["onces", "ounce", "ounces"],
    ),
    u_mass(
        "cook-lb",
        C,
        "Livre (lb)",
        "lb",
        453.592_37,
        &["lbs", "pound", "pounds"],
    ),
    // Area, in square metres.
    u("cm2", A, "Centimètre carré", "cm²", 1e-4, &["cm2"]),
    u("m2", A, "Mètre carré", "m²", 1.0, &["m2", "metres carres"]),
    u("are", A, "Are", "a", 100.0, &["ares"]),
    u("ha", A, "Hectare", "ha", 10_000.0, &["hectares"]),
    u("km2", A, "Kilomètre carré", "km²", 1e6, &["km2"]),
    u(
        "in2",
        A,
        "Pouce carré",
        "in²",
        0.000_645_16,
        &["in2", "sq in"],
    ),
    u(
        "ft2",
        A,
        "Pied carré",
        "ft²",
        0.092_903_04,
        &["ft2", "sq ft", "sqft"],
    ),
    u("acre", A, "Acre", "ac", 4_046.856_422_4, &["acres"]),
    u(
        "mi2",
        A,
        "Mile carré",
        "mi²",
        2_589_988.110_336,
        &["mi2", "sq mi"],
    ),
    // Volume, in litres.
    u("ml", V, "Millilitre", "ml", 0.001, &["millilitres"]),
    u("cl", V, "Centilitre", "cl", 0.01, &["centilitres"]),
    u("l", V, "Litre", "L", 1.0, &["litres", "liter", "liters"]),
    u("m3", V, "Mètre cube", "m³", 1000.0, &["m3", "metres cubes"]),
    u("cm3", V, "Centimètre cube", "cm³", 0.001, &["cm3", "cc"]),
    u(
        "galus",
        V,
        "Gallon US",
        "gal",
        3.785_411_784,
        &["gallon", "gallons", "gal us"],
    ),
    u(
        "galuk",
        V,
        "Gallon UK",
        "gal UK",
        4.54609,
        &["gallon uk", "gallons uk"],
    ),
    u(
        "pt",
        V,
        "Pinte US",
        "pt",
        0.473_176_473,
        &["pinte", "pintes", "pint", "pints"],
    ),
    u(
        "floz",
        V,
        "Once liquide US",
        "fl oz",
        0.029_573_529_562_5,
        &["floz"],
    ),
    u(
        "ft3",
        V,
        "Pied cube",
        "ft³",
        28.316_846_592,
        &["ft3", "cu ft"],
    ),
    // Data, in bytes (octets).
    u("bit", D, "Bit", "bit", 0.125, &["bits", "b"]),
    u("o", D, "Octet", "o", 1.0, &["octets", "byte", "bytes"]),
    u("ko", D, "Kilo-octet", "Ko", 1e3, &["kb", "kilo octets"]),
    u(
        "mo",
        D,
        "Mégaoctet",
        "Mo",
        1e6,
        &["mb", "mega", "megaoctets"],
    ),
    u(
        "go",
        D,
        "Gigaoctet",
        "Go",
        1e9,
        &["gb", "giga", "gigaoctets"],
    ),
    u(
        "to",
        D,
        "Téraoctet",
        "To",
        1e12,
        &["tb", "tera", "teraoctets"],
    ),
    u("kio", D, "Kibioctet", "Kio", 1024.0, &["kib"]),
    u("mio", D, "Mébioctet", "Mio", 1024.0 * 1024.0, &["mib"]),
    u(
        "gio",
        D,
        "Gibioctet",
        "Gio",
        1024.0 * 1024.0 * 1024.0,
        &["gib"],
    ),
    // Time, in seconds.
    u("msec", H, "Milliseconde", "ms", 0.001, &["millisecondes"]),
    u("s", H, "Seconde", "s", 1.0, &["sec", "secondes"]),
    u("min", H, "Minute", "min", 60.0, &["minutes", "mn"]),
    u(
        "h",
        H,
        "Heure",
        "h",
        3600.0,
        &["heures", "hr", "hour", "hours"],
    ),
    u("day", H, "Jour", "j", 86_400.0, &["jours", "day", "days"]),
    u(
        "week",
        H,
        "Semaine",
        "sem.",
        604_800.0,
        &["semaines", "sem", "week", "weeks"],
    ),
    u(
        "month",
        H,
        "Mois",
        "mois",
        2_629_746.0,
        &["month", "months"],
    ),
    u(
        "year",
        H,
        "Année",
        "an",
        31_556_952.0,
        &["ans", "annee", "annees", "year", "years"],
    ),
];

/// Looks up a unit by its stable `id`.
pub fn unit(id: &str) -> Option<&'static MeasureUnit> {
    ALL.iter().find(|u| u.id == id)
}

/// Returns all units belonging to `quantity` in registry order.
pub fn of(quantity: Quantity) -> Vec<&'static MeasureUnit> {
    ALL.iter().filter(|u| u.quantity == quantity).collect()
}

/// Default `(from, to)` unit pair shown when opening `quantity`.
pub fn defaults(quantity: Quantity) -> (&'static MeasureUnit, &'static MeasureUnit) {
    let (a, b) = match quantity {
        Quantity::Length => ("km", "mi"),
        Quantity::Mass => ("kg", "lb"),
        Quantity::Temperature => ("c", "f"),
        Quantity::Speed => ("kmh", "mph"),
        Quantity::Cooking => ("cup", "cook-g"),
        Quantity::Area => ("m2", "ft2"),
        Quantity::Volume => ("l", "galus"),
        Quantity::Data => ("go", "mo"),
        Quantity::Time => ("h", "min"),
    };
    (
        unit(a).expect("default from unit exists"),
        unit(b).expect("default to unit exists"),
    )
}

/// Default sample input shown before the user types (`20.0` for temperature, `1.0` otherwise).
pub const fn sample_value(quantity: Quantity) -> f64 {
    match quantity {
        Quantity::Temperature => 20.0,
        _ => 1.0,
    }
}

/// Returns `true` when converting between `from` and `to` depends on a cooking ingredient density.
pub const fn needs_ingredient(from: &MeasureUnit, to: &MeasureUnit) -> bool {
    matches!(from.quantity, Quantity::Cooking) && from.mass != to.mass
}

/// Converts `value` from `from` to `to` (using `ingredient` when crossing cooking volume/mass).
///
/// Returns `f64::NAN` if `from` and `to` do not measure the same [`Quantity`].
pub fn convert(value: f64, from: &MeasureUnit, to: &MeasureUnit, ingredient: Ingredient) -> f64 {
    if from.quantity != to.quantity {
        return f64::NAN;
    }
    let mut base = from.to_base(value);
    if needs_ingredient(from, to) {
        base = if from.mass {
            base / ingredient.density()
        } else {
            base * ingredient.density()
        };
    }
    to.from_base(base)
}

/// Converts `value` in `from` to every unit of the same [`Quantity`].
pub fn table(value: f64, from: &MeasureUnit, ingredient: Ingredient) -> Vec<Converted> {
    of(from.quantity)
        .into_iter()
        .map(|u| Converted {
            unit: u,
            value: convert(value, from, u, ingredient),
        })
        .collect()
}

/// Returns `true` for physically impossible values (below absolute zero, or negative non-temperature quantities).
pub fn impossible(value: f64, unit: &MeasureUnit) -> bool {
    match unit.quantity {
        Quantity::Temperature => unit.to_base(value) < -273.15 - 1e-9,
        _ => value < 0.0,
    }
}

// MARK: - Reading what the user types

fn strip_latin_diacritic(c: char) -> Option<char> {
    // Matches NFD + strip \p{Mn} + lowercase while keeping °, ², ³, œ, /, quotes intact.
    if matches!(
        c,
        '\u{0300}'..='\u{036F}'
            | '\u{1AB0}'..='\u{1AFF}'
            | '\u{1DC0}'..='\u{1DFF}'
            | '\u{20D0}'..='\u{20FF}'
            | '\u{FE20}'..='\u{FE2F}'
    ) {
        return None;
    }
    Some(match c {
        'À' | 'Á' | 'Â' | 'Ã' | 'Ä' | 'Å' | 'à' | 'á' | 'â' | 'ã' | 'ä' | 'å' | 'Ā' | 'ā' | 'Ă'
        | 'ă' | 'Ą' | 'ą' => 'a',
        'Ç' | 'ç' | 'Ć' | 'ć' | 'Ĉ' | 'ĉ' | 'Ċ' | 'ċ' | 'Č' | 'č' => 'c',
        'Ď' | 'ď' => 'd',
        'È' | 'É' | 'Ê' | 'Ë' | 'è' | 'é' | 'ê' | 'ë' | 'Ē' | 'ē' | 'Ĕ' | 'ĕ' | 'Ė' | 'ė' | 'Ę'
        | 'ę' | 'Ě' | 'ě' => 'e',
        'Ĝ' | 'ĝ' | 'Ğ' | 'ğ' | 'Ġ' | 'ġ' | 'Ģ' | 'ģ' => 'g',
        'Ĥ' | 'ĥ' => 'h',
        'Ì' | 'Í' | 'Î' | 'Ï' | 'ì' | 'í' | 'î' | 'ï' | 'Ĩ' | 'ĩ' | 'Ī' | 'ī' | 'Ĭ' | 'ĭ' | 'Į'
        | 'į' | 'İ' => 'i',
        'Ĵ' | 'ĵ' => 'j',
        'Ķ' | 'ķ' => 'k',
        'Ĺ' | 'ĺ' | 'Ļ' | 'ļ' | 'Ľ' | 'ľ' => 'l',
        'Ñ' | 'ñ' | 'Ń' | 'ń' | 'Ņ' | 'ņ' | 'Ň' | 'ň' => 'n',
        'Ò' | 'Ó' | 'Ô' | 'Õ' | 'Ö' | 'ò' | 'ó' | 'ô' | 'õ' | 'ö' | 'Ō' | 'ō' | 'Ŏ' | 'ŏ' | 'Ő'
        | 'ő' => 'o',
        'Ŕ' | 'ŕ' | 'Ŗ' | 'ŗ' | 'Ř' | 'ř' => 'r',
        'Ś' | 'ś' | 'Ŝ' | 'ŝ' | 'Ş' | 'ş' | 'Š' | 'š' => 's',
        'Ţ' | 'ţ' | 'Ť' | 'ť' => 't',
        'Ù' | 'Ú' | 'Û' | 'Ü' | 'ù' | 'ú' | 'û' | 'ü' | 'Ũ' | 'ũ' | 'Ū' | 'ū' | 'Ŭ' | 'ŭ' | 'Ů'
        | 'ů' | 'Ű' | 'ű' | 'Ų' | 'ų' => 'u',
        'Ŵ' | 'ŵ' => 'w',
        'Ý' | 'ý' | 'ÿ' | 'Ŷ' | 'ŷ' | 'Ÿ' => 'y',
        'Ź' | 'ź' | 'Ż' | 'ż' | 'Ž' | 'ž' => 'z',
        other => other,
    })
}

/// Folds accents, lowercases, and collapses whitespace while preserving `°`, `²`, `³`, `/`, and quotes.
pub fn fold(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut prev_space = true;
    for ch in text.chars() {
        let Some(base) = strip_latin_diacritic(ch) else {
            continue;
        };
        if base == NBSP || base == FRENCH_THOUSANDS_SEP || base.is_whitespace() {
            if !prev_space {
                out.push(' ');
                prev_space = true;
            }
        } else {
            for lower in base.to_lowercase() {
                out.push(lower);
            }
            prev_space = false;
        }
    }
    if out.ends_with(' ') {
        out.pop();
    }
    out
}

/// Alias comparison key: folded with dots replaced by spaces (`"c. à s."` -> `"c a s"`).
pub(crate) fn key(text: &str) -> String {
    fold(&text.replace('.', " "))
}

fn expand_vulgar(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for c in text.chars() {
        match c {
            '½' => out.push_str(" 1/2"),
            '¼' => out.push_str(" 1/4"),
            '¾' => out.push_str(" 3/4"),
            '⅓' => out.push_str(" 1/3"),
            '⅔' => out.push_str(" 2/3"),
            _ => out.push(c),
        }
    }
    out
}

/// Parses `"1,5"`, `"1.5"`, `"1 500"`, `"1/2"`, `"1 1/2"`, `"1½"`, `"-4"`, `"−4"` into `f64`.
pub fn parse_number(text: &str) -> Option<f64> {
    let expanded = expand_vulgar(text);
    let cleaned: String = expanded
        .chars()
        .map(|c| match c {
            '\u{00A0}' | '\u{202F}' => ' ',
            '−' => '-',
            other => other,
        })
        .collect();
    let t = cleaned.trim();
    if t.is_empty() {
        return None;
    }

    if let Some(v) = parse_mixed_fraction(t) {
        return Some(v);
    }
    if let Some(v) = parse_simple_fraction(t) {
        return Some(v);
    }
    decimal(t)
}

fn parse_mixed_fraction(t: &str) -> Option<f64> {
    let (negative, rest) = match t.strip_prefix('-') {
        Some(r) => (true, r),
        None => (false, t),
    };
    let (whole_str, after_whole) = split_leading_digits(rest);
    if whole_str.is_empty() {
        return None;
    }
    let after_ws = strip_required_ws(after_whole)?;
    let (num_str, after_num) = split_leading_digits(after_ws);
    if num_str.is_empty() {
        return None;
    }
    let after_slash = after_num.trim_start().strip_prefix('/')?.trim_start();
    if after_slash.is_empty() || !after_slash.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    let d: f64 = after_slash.parse().ok()?;
    if d == 0.0 || !d.is_finite() {
        return None;
    }
    let whole: f64 = whole_str.parse().ok()?;
    let num: f64 = num_str.parse().ok()?;
    let v = whole + num / d;
    if !v.is_finite() {
        return None;
    }
    Some(if negative { -v } else { v })
}

fn parse_simple_fraction(t: &str) -> Option<f64> {
    let (left, right) = t.split_once('/')?;
    let left = left.trim_end();
    let right = right.trim_start();
    if left.is_empty() || right.is_empty() {
        return None;
    }
    // Check character sets matching ^(-?[\d.,]+)\s*/\s*([\d.,]+)$
    let left_body = left.strip_prefix('-').unwrap_or(left);
    if left_body.is_empty()
        || !left_body
            .bytes()
            .all(|b| b.is_ascii_digit() || b == b'.' || b == b',')
        || !right
            .bytes()
            .all(|b| b.is_ascii_digit() || b == b'.' || b == b',')
    {
        return None;
    }
    let n = decimal(left)?;
    let d = decimal(right)?;
    if d == 0.0 {
        return None;
    }
    let v = n / d;
    v.is_finite().then_some(v)
}

fn split_leading_digits(s: &str) -> (&str, &str) {
    let end = s.bytes().take_while(|b| b.is_ascii_digit()).count();
    (&s[..end], &s[end..])
}

fn strip_required_ws(s: &str) -> Option<&str> {
    let trimmed = s.trim_start();
    if trimmed.len() == s.len() {
        None
    } else {
        Some(trimmed)
    }
}

fn decimal(text: &str) -> Option<f64> {
    let t: String = text.chars().filter(|&c| c != ' ').collect();
    let body = t.strip_prefix('-').unwrap_or(&t);
    if !body.bytes().any(|b| b.is_ascii_digit())
        || !body
            .bytes()
            .all(|b| b.is_ascii_digit() || b == b'.' || b == b',')
    {
        return None;
    }
    let dot = t.rfind('.');
    let comma = t.rfind(',');
    let normalized = match (dot, comma) {
        (Some(d), Some(c)) => {
            if d > c {
                t.replace(',', "")
            } else {
                t.replace('.', "").replace(',', ".")
            }
        }
        (None, Some(_)) => {
            if t.bytes().filter(|&b| b == b',').count() > 1 {
                t.replace(',', "")
            } else {
                t.replace(',', ".")
            }
        }
        (Some(_), None) if t.bytes().filter(|&b| b == b'.').count() > 1 => t.replace('.', ""),
        _ => t,
    };
    normalized.parse::<f64>().ok().filter(|v| v.is_finite())
}

/// Matches the leading number prefix identically to `Units.numberStart`.
/// Returns `(matched_slice, rest_after_match)`.
fn match_number_start(t: &str) -> Option<(&str, &str)> {
    let start = t.len() - t.trim_start().len();
    let s = &t[start..];
    let sign_len = if s.starts_with('-') {
        1
    } else if s.starts_with('−') {
        '−'.len_utf8()
    } else {
        0
    };
    let body = &s[sign_len..];

    // Alt 1: \d+\s+\d+\s*/\s*\d+
    if let Some(len) = match_alt_mixed(body) {
        let total = sign_len + len;
        return Some((&s[..total], &s[total..]));
    }
    // Alt 2: [\d.,]+\s*/\s*[\d.,]+
    if let Some(len) = match_alt_fraction(body) {
        let total = sign_len + len;
        return Some((&s[..total], &s[total..]));
    }
    // Alt 3: \d[\d .,\u00A0\u202F]*
    if let Some(len) = match_alt_decimal(body) {
        let total = sign_len + len;
        return Some((&s[..total], &s[total..]));
    }
    None
}

fn match_alt_mixed(s: &str) -> Option<usize> {
    let mut i = 0;
    let d1 = s[i..].bytes().take_while(|b| b.is_ascii_digit()).count();
    if d1 == 0 {
        return None;
    }
    i += d1;
    let ws1 = ws_prefix_len(&s[i..]);
    if ws1 == 0 {
        return None;
    }
    i += ws1;
    let d2 = s[i..].bytes().take_while(|b| b.is_ascii_digit()).count();
    if d2 == 0 {
        return None;
    }
    i += d2;
    i += ws_prefix_len(&s[i..]);
    if !s[i..].starts_with('/') {
        return None;
    }
    i += 1;
    i += ws_prefix_len(&s[i..]);
    let d3 = s[i..].bytes().take_while(|b| b.is_ascii_digit()).count();
    if d3 == 0 {
        return None;
    }
    i += d3;
    Some(i)
}

fn match_alt_fraction(s: &str) -> Option<usize> {
    let mut i = 0;
    let n1 = s[i..]
        .bytes()
        .take_while(|&b| b.is_ascii_digit() || b == b'.' || b == b',')
        .count();
    if n1 == 0 {
        return None;
    }
    i += n1;
    i += ws_prefix_len(&s[i..]);
    if !s[i..].starts_with('/') {
        return None;
    }
    i += 1;
    i += ws_prefix_len(&s[i..]);
    let n2 = s[i..]
        .bytes()
        .take_while(|&b| b.is_ascii_digit() || b == b'.' || b == b',')
        .count();
    if n2 == 0 {
        return None;
    }
    i += n2;
    Some(i)
}

fn match_alt_decimal(s: &str) -> Option<usize> {
    if !s.as_bytes().first().is_some_and(u8::is_ascii_digit) {
        return None;
    }
    let mut i = 1;
    for ch in s[1..].chars() {
        if ch.is_ascii_digit() || matches!(ch, ' ' | '.' | ',' | '\u{00A0}' | '\u{202F}') {
            i += ch.len_utf8();
        } else {
            break;
        }
    }
    Some(i)
}

fn ws_prefix_len(s: &str) -> usize {
    let mut len = 0;
    for ch in s.chars() {
        if ch.is_whitespace() {
            len += ch.len_utf8();
        } else {
            break;
        }
    }
    len
}

/// Splits a folded query remainder at the leftmost separator (` en `, ` in `, ` to `, ` vers `, ` dans `, `->`, `→`, `=`).
fn split_query_separator(rest: &str) -> (&str, &str) {
    let word_seps = [" en ", " in ", " to ", " vers ", " dans "];
    let sym_seps = ["->", "→", "="];

    let mut best: Option<(usize, usize)> = None;

    for sep in word_seps {
        if let Some(pos) = rest.find(sep) {
            let candidate = (pos, pos + sep.len());
            if best.is_none_or(|b| candidate.0 < b.0) {
                best = Some(candidate);
            }
        }
    }

    for sym in sym_seps {
        if let Some(pos) = rest.find(sym) {
            let mut start = pos;
            while start > 0 && rest.as_bytes()[start - 1] == b' ' {
                start -= 1;
            }
            let mut end = pos + sym.len();
            while end < rest.len() && rest.as_bytes()[end] == b' ' {
                end += 1;
            }
            let candidate = (start, end);
            if best.is_none_or(|b| candidate.0 < b.0) {
                best = Some(candidate);
            }
        }
    }

    match best {
        Some((start, end)) => (rest[..start].trim(), rest[end..].trim()),
        None => (rest.trim(), ""),
    }
}

fn candidates(word: &str) -> Vec<&'static MeasureUnit> {
    let w = key(word);
    if w.is_empty() {
        return Vec::new();
    }
    let bare = w.replace('°', "");
    let bare = bare.trim();
    let with_deg = format!("°{bare}");
    ALL.iter()
        .filter(|u| u.has_alias_key(&w) || u.has_alias_key(bare) || u.has_alias_key(&with_deg))
        .collect()
}

/// Parses free-text queries (`"5"`, `"5 km"`, `"350 °F en °C"`, `"1 1/2 cup en g"`).
///
/// Units belonging to `preferred` are prioritized; otherwise `Cooking` is checked last so
/// `"1 l"` resolves to Volume and `"200 g"` resolves to Mass.
pub fn parse_query(text: &str, preferred: Option<Quantity>) -> Option<Query> {
    let expanded = expand_vulgar(text);
    let (num_slice, tail) = match_number_start(&expanded)?;
    let value = parse_number(num_slice)?;
    let rest = fold(tail);
    if rest.is_empty() {
        return Some(Query {
            value,
            from: None,
            to: None,
        });
    }

    let (from_word, to_word) = split_query_separator(&rest);
    let from_candidates = candidates(from_word);
    let to_candidates = if to_word.is_empty() {
        Vec::new()
    } else {
        candidates(to_word)
    };

    if from_candidates.is_empty() {
        return Some(Query {
            value,
            from: None,
            to: None,
        });
    }

    // Build quantity priority order: preferred first, then non-Cooking in declaration order, then Cooking last.
    let mut order: Vec<Quantity> = Vec::with_capacity(Quantity::ALL.len());
    if let Some(p) = preferred {
        order.push(p);
    }
    for &q in Quantity::ALL {
        if Some(q) != preferred && q != Quantity::Cooking {
            order.push(q);
        }
    }
    if preferred != Some(Quantity::Cooking) {
        order.push(Quantity::Cooking);
    }

    for &q in &order {
        let Some(&from) = from_candidates.iter().find(|u| u.quantity == q) else {
            continue;
        };
        if to_candidates.is_empty() {
            return Some(Query {
                value,
                from: Some(from),
                to: None,
            });
        }
        if let Some(&to) = to_candidates.iter().find(|u| u.quantity == q) {
            return Some(Query {
                value,
                from: Some(from),
                to: Some(to),
            });
        }
    }

    // The two units do not measure the same thing: keep the first resolved `from`.
    let from = order
        .iter()
        .find_map(|&q| from_candidates.iter().copied().find(|u| u.quantity == q));
    Some(Query {
        value,
        from,
        to: None,
    })
}

// MARK: - Writing a result

const SUPERSCRIPTS: [char; 10] = ['⁰', '¹', '²', '³', '⁴', '⁵', '⁶', '⁷', '⁸', '⁹'];

/// Formats a result in French typography with up to 6 significant digits (`"1\u{202F}609,34"`,
/// `"0,000123"`, `"-40"`, `"1,5 × 10¹⁵"`, `"—"` for non-finite values).
pub fn format(value: f64) -> String {
    if value.is_nan() || value.is_infinite() {
        return "—".to_string();
    }
    if value == 0.0 {
        return "0".to_string();
    }
    let a = value.abs();
    if !(1e-6..1e15).contains(&a) {
        let exp = a.log10().floor() as i32;
        let mantissa = if exp < -300 {
            (value * 1e100) * 10.0_f64.powi(-exp - 100)
        } else {
            value / 10.0_f64.powi(exp)
        };
        let m = format_rounded_half_up(mantissa, 3);
        let e: String = exp
            .to_string()
            .chars()
            .map(|c| {
                if c == '-' {
                    '⁻'
                } else {
                    SUPERSCRIPTS[(c as u8 - b'0') as usize]
                }
            })
            .collect();
        return format!("{m} × 10{e}");
    }
    let decimals = (5 - a.log10().floor() as i32).clamp(0, 12) as usize;
    format_rounded_half_up(value, decimals)
}

/// Rounds `value` to `decimals` decimal places with HALF_UP semantics, strips trailing zeros,
/// groups thousands with `\u{202F}`, and uses French decimal comma.
fn format_rounded_half_up(value: f64, decimals: usize) -> String {
    let negative = value < 0.0;
    let abs_val = value.abs();
    // Format with 6 extra fractional digits so HALF_UP carries cleanly without float overflow.
    let extra = 6;
    let raw = format!("{abs_val:.prec$}", prec = decimals + extra);
    let (whole_str, frac_str) = raw.split_once('.').unwrap_or((&raw, ""));

    let mut whole: Vec<u8> = whole_str.bytes().collect();
    let frac_bytes = frac_str.as_bytes();
    let mut frac: Vec<u8> = frac_bytes[..decimals.min(frac_bytes.len())].to_vec();

    let round_up = frac_bytes.get(decimals).is_some_and(|&d| d >= b'5');

    if round_up {
        let mut carry = true;
        for b in frac.iter_mut().rev() {
            if !carry {
                break;
            }
            if *b == b'9' {
                *b = b'0';
            } else {
                *b += 1;
                carry = false;
            }
        }
        if carry {
            for b in whole.iter_mut().rev() {
                if !carry {
                    break;
                }
                if *b == b'9' {
                    *b = b'0';
                } else {
                    *b += 1;
                    carry = false;
                }
            }
            if carry {
                whole.insert(0, b'1');
            }
        }
    }

    while frac.last() == Some(&b'0') {
        frac.pop();
    }

    let is_zero = whole.iter().all(|&b| b == b'0') && frac.is_empty();
    if is_zero {
        return "0".to_string();
    }

    let mut out = String::with_capacity(whole.len() + whole.len() / 3 + frac.len() + 2);
    if negative {
        out.push('-');
    }
    let wlen = whole.len();
    for (idx, &b) in whole.iter().enumerate() {
        if idx > 0 && (wlen - idx).is_multiple_of(3) {
            out.push(FRENCH_THOUSANDS_SEP);
        }
        out.push(b as char);
    }
    if !frac.is_empty() {
        out.push(',');
        for &b in &frac {
            out.push(b as char);
        }
    }
    out
}

/// Formats `value` with `unit`'s symbol separated by a non-breaking space (`"20\u{00A0}°C"`).
pub fn format_with(value: f64, unit: &MeasureUnit) -> String {
    format!("{}{NBSP}{}", format(value), unit.symbol)
}

/// Clipboard sentence (`"20\u{00A0}°C = 68\u{00A0}°F"`).
pub fn sentence(value: f64, from: &MeasureUnit, result: f64, to: &MeasureUnit) -> String {
    format!("{} = {}", format_with(value, from), format_with(result, to))
}

#[cfg(test)]
mod tests {
    use std::collections::HashSet;

    use super::*;

    fn u_ref(id: &str) -> &'static MeasureUnit {
        unit(id).unwrap()
    }

    fn conv(v: f64, from: &str, to: &str, ingredient: Ingredient) -> f64 {
        convert(v, u_ref(from), u_ref(to), ingredient)
    }

    fn assert_close(expected: f64, actual: f64, tol: f64) {
        assert!(
            (expected - actual).abs() <= tol,
            "expected {expected} ± {tol}, got {actual}"
        );
    }

    #[test]
    fn ids_are_unique_and_every_quantity_has_units_and_defaults() {
        let ids: HashSet<&str> = ALL.iter().map(|u| u.id).collect();
        assert_eq!(ALL.len(), ids.len());
        for &q in Quantity::ALL {
            assert!(of(q).len() >= 4, "{}", q.label());
            let (from, to) = defaults(q);
            assert_eq!(q, from.quantity);
            assert_eq!(q, to.quantity);
            assert_ne!(from, to);
        }
    }

    #[test]
    fn lengths_masses_and_speeds() {
        assert_close(3.10686, conv(5.0, "km", "mi", Ingredient::Water), 1e-5);
        assert_close(2.54, conv(1.0, "in", "cm", Ingredient::Water), 1e-12);
        assert_close(1852.0, conv(1.0, "nmi", "m", Ingredient::Water), 1e-9);
        assert_close(2.20462, conv(1.0, "kg", "lb", Ingredient::Water), 1e-5);
        assert_close(28.3495, conv(1.0, "oz", "g", Ingredient::Water), 1e-4);
        assert_close(62.1371, conv(100.0, "kmh", "mph", Ingredient::Water), 1e-4);
        assert_close(27.7778, conv(100.0, "kmh", "ms", Ingredient::Water), 1e-4);
        assert_close(1.852, conv(1.0, "kn", "kmh", Ingredient::Water), 1e-9);
    }

    #[test]
    fn temperatures_have_an_offset() {
        assert_close(68.0, conv(20.0, "c", "f", Ingredient::Water), 1e-9);
        assert_close(-40.0, conv(-40.0, "f", "c", Ingredient::Water), 1e-9);
        assert_close(176.667, conv(350.0, "f", "c", Ingredient::Water), 1e-3);
        assert_close(0.0, conv(-273.15, "c", "k", Ingredient::Water), 1e-9);
        assert_close(180.0, conv(6.0, "th", "c", Ingredient::Water), 1e-9);
        assert_close(6.0, conv(356.0, "f", "th", Ingredient::Water), 1e-9);
        // Round trip.
        assert_close(
            123.4,
            conv(
                conv(123.4, "k", "f", Ingredient::Water),
                "f",
                "k",
                Ingredient::Water,
            ),
            1e-9,
        );
    }

    #[test]
    fn cooking_goes_through_the_ingredient() {
        let flour = conv(1.0, "cup", "cook-g", Ingredient::Flour);
        assert_close(125.4, flour, 0.1);
        assert_close(236.588, conv(1.0, "cup", "cook-g", Ingredient::Water), 1e-3);
        assert_close(1.0, conv(flour, "cook-g", "cup", Ingredient::Flour), 1e-9);
        assert_close(3.0, conv(1.0, "tbsp", "tsp", Ingredient::Water), 1e-9);
        assert_close(20.0, conv(1.0, "glass", "cook-cl", Ingredient::Water), 1e-9);
        // Volume to volume and mass to mass ignore the ingredient.
        assert_close(15.0, conv(1.0, "tbsp", "cook-ml", Ingredient::Honey), 1e-9);
        assert_close(
            453.592,
            conv(1.0, "cook-lb", "cook-g", Ingredient::Cocoa),
            1e-3,
        );
        assert!(needs_ingredient(u_ref("cup"), u_ref("cook-g")));
        assert!(!needs_ingredient(u_ref("cup"), u_ref("tbsp")));
        assert!(!needs_ingredient(u_ref("kg"), u_ref("g")));
    }

    #[test]
    fn area_volume_data_and_time() {
        assert_close(10.7639, conv(1.0, "m2", "ft2", Ingredient::Water), 1e-4);
        assert_close(2.47105, conv(1.0, "ha", "acre", Ingredient::Water), 1e-5);
        assert_close(0.264172, conv(1.0, "l", "galus", Ingredient::Water), 1e-6);
        assert_close(1000.0, conv(1.0, "go", "mo", Ingredient::Water), 1e-9);
        assert_close(
            1.073_741_824,
            conv(1.0, "gio", "go", Ingredient::Water),
            1e-12,
        );
        assert_close(8.0, conv(1.0, "o", "bit", Ingredient::Water), 1e-12);
        assert_close(90.0, conv(1.5, "h", "min", Ingredient::Water), 1e-9);
        assert_close(365.2425, conv(1.0, "year", "day", Ingredient::Water), 1e-9);
    }

    #[test]
    fn different_quantities_do_not_convert() {
        assert!(conv(1.0, "km", "kg", Ingredient::Water).is_nan());
        assert!(conv(1.0, "g", "cook-g", Ingredient::Water).is_nan());
    }

    #[test]
    fn table_lists_every_unit_of_the_quantity() {
        let rows = table(1.0, u_ref("km"), Ingredient::Water);
        assert_eq!(
            of(Quantity::Length)
                .into_iter()
                .map(|u| u.id)
                .collect::<Vec<_>>(),
            rows.iter().map(|r| r.unit.id).collect::<Vec<_>>()
        );
        assert_close(
            1000.0,
            rows.iter().find(|r| r.unit.id == "m").unwrap().value,
            1e-9,
        );
    }

    #[test]
    fn impossible_values() {
        assert!(impossible(-300.0, u_ref("c")));
        assert!(impossible(-1.0, u_ref("k")));
        assert!(!impossible(-40.0, u_ref("f")));
        assert!(impossible(-2.0, u_ref("km")));
        assert!(!impossible(0.0, u_ref("km")));
    }

    #[test]
    fn numbers_the_french_way_and_fractions() {
        assert_close(1.5, parse_number("1,5").unwrap(), 1e-12);
        assert_close(1.5, parse_number("1.5").unwrap(), 1e-12);
        assert_close(1500.0, parse_number("1 500").unwrap(), 1e-12);
        assert_close(1500.0, parse_number("1\u{202F}500").unwrap(), 1e-12);
        assert_close(1234.5, parse_number("1 234,5").unwrap(), 1e-12);
        assert_close(1234.5, parse_number("1,234.5").unwrap(), 1e-12);
        assert_close(1234.5, parse_number("1.234,5").unwrap(), 1e-12);
        assert_close(0.5, parse_number("1/2").unwrap(), 1e-12);
        assert_close(1.5, parse_number("1 1/2").unwrap(), 1e-12);
        assert_close(1.5, parse_number("1½").unwrap(), 1e-12);
        assert_close(0.75, parse_number("¾").unwrap(), 1e-12);
        assert_close(-4.0, parse_number("-4").unwrap(), 1e-12);
        assert_close(-4.0, parse_number("−4").unwrap(), 1e-12);
        assert!(parse_number("").is_none());
        assert!(parse_number("abc").is_none());
        assert!(parse_number("1/0").is_none());
        assert!(parse_number("1e400").is_none());
    }

    #[test]
    fn queries_name_their_units() {
        let plain = parse_query("12,5", None).unwrap();
        assert_close(12.5, plain.value, 1e-12);
        assert!(plain.from.is_none());

        let km = parse_query("5 km en miles", None).unwrap();
        assert_close(5.0, km.value, 1e-12);
        assert_eq!(Some("km"), km.from.map(|u| u.id));
        assert_eq!(Some("mi"), km.to.map(|u| u.id));

        let oven = parse_query("350 °F en °C", None).unwrap();
        assert_eq!(Some("f"), oven.from.map(|u| u.id));
        assert_eq!(Some("c"), oven.to.map(|u| u.id));
        assert_eq!(
            Some("f"),
            parse_query("350°F", None).unwrap().from.map(|u| u.id)
        );
        assert_eq!(
            Some("c"),
            parse_query("20 degrés", None).unwrap().from.map(|u| u.id)
        );

        let cup = parse_query("1 1/2 cup -> g", None).unwrap();
        assert_close(1.5, cup.value, 1e-12);
        assert_eq!(Some("cup"), cup.from.map(|u| u.id));
        assert_eq!(Some("cook-g"), cup.to.map(|u| u.id));

        assert_eq!(
            Some("tbsp"),
            parse_query("2 c. à s.", None).unwrap().from.map(|u| u.id)
        );
        assert_eq!(
            Some("kmh"),
            parse_query("130 km/h", None).unwrap().from.map(|u| u.id)
        );
        assert_eq!(
            Some("m2"),
            parse_query("70 m²", None).unwrap().from.map(|u| u.id)
        );
        let area = parse_query("70 m2 to sq ft", None).unwrap();
        assert_eq!(Some("m2"), area.from.map(|u| u.id));
        assert_eq!(Some("ft2"), area.to.map(|u| u.id));
        assert_eq!(
            Some("go"),
            parse_query("64 Go", None).unwrap().from.map(|u| u.id)
        );
        assert_eq!(
            Some("m"),
            parse_query("3 M", None).unwrap().from.map(|u| u.id)
        );
    }

    #[test]
    fn queries_prefer_the_open_quantity() {
        assert_eq!(
            Some("l"),
            parse_query("1 l", None).unwrap().from.map(|u| u.id)
        );
        assert_eq!(
            Some("cook-l"),
            parse_query("1 l", Some(Quantity::Cooking))
                .unwrap()
                .from
                .map(|u| u.id)
        );
        assert_eq!(
            Some("g"),
            parse_query("200 g en lb", None).unwrap().from.map(|u| u.id)
        );
        assert_eq!(
            Some("cook-g"),
            parse_query("200 g en lb", Some(Quantity::Cooking))
                .unwrap()
                .from
                .map(|u| u.id)
        );
        // Only Cuisine has both grams and cups.
        let grams = parse_query("200 g en cups", None).unwrap();
        assert_eq!(Some("cook-g"), grams.from.map(|u| u.id));
        assert_eq!(Some("cup"), grams.to.map(|u| u.id));
        // Units that measure different things: keep the first.
        let mixed = parse_query("5 km en kg", None).unwrap();
        assert_eq!(Some("km"), mixed.from.map(|u| u.id));
        assert!(mixed.to.is_none());
        assert!(parse_query("km", None).is_none());
        assert!(parse_query("5 bananes", None).unwrap().from.is_none());
    }

    #[test]
    fn results_are_written_the_french_way() {
        assert_eq!("1\u{202F}609,34", format(1609.344));
        assert_eq!("3,10686", format(3.106_855_961));
        assert_eq!("0,000123", format(0.000123));
        assert_eq!("-40", format(-40.0));
        assert_eq!("0", format(0.0));
        assert_eq!("68", format(68.000_000_000_01));
        assert_eq!("1\u{202F}000\u{202F}000", format(1e6));
        assert_eq!("1,5 × 10¹⁵", format(1.5e15));
        assert_eq!("2 × 10⁻⁷", format(2e-7));
        assert_eq!("—", format(f64::NAN));
        assert_eq!(
            "20\u{00A0}°C = 68\u{00A0}°F",
            sentence(20.0, u_ref("c"), 68.0, u_ref("f"))
        );
    }
}
