//! RFC 4180 CSV parser/writer, CSV <-> JSON converter, nesting guards, and JSON pretty-printer
//! mirroring `core/convert/Csv.kt`, `core/convert/Documents.kt`, and `core/preview/Documents.kt`.

use std::collections::HashSet;
use std::fmt;

use serde::de::{Deserialize, DeserializeSeed, Deserializer, MapAccess, SeqAccess, Visitor};
use serde::Serialize;

use crate::unicode_util::decode_utf8_or_cp1252;

/// User-facing French document conversion error matching `DocumentError`.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
#[error("{0}")]
pub struct DocumentError(pub String);

// MARK: - Nesting limits

/// Nesting guards shared by Markdown and JSON document processors.
pub mod nesting {
    pub const MAX_DEPTH: usize = 200;
    pub const MESSAGE: &str =
        "Ce fichier est imbriqué beaucoup trop profondément : Gulp refuse de le convertir.";

    /// Deepest `[` / `{` nesting of JSON text, ignoring brackets inside quoted strings.
    pub fn json_depth(text: &str) -> usize {
        let mut depth = 0usize;
        let mut max = 0usize;
        let mut in_string = false;
        let mut escaped = false;
        for c in text.chars() {
            if in_string {
                if escaped {
                    escaped = false;
                } else if c == '\\' {
                    escaped = true;
                } else if c == '"' {
                    in_string = false;
                }
                continue;
            }
            match c {
                '"' => in_string = true,
                '[' | '{' => {
                    depth += 1;
                    if depth > max {
                        max = depth;
                    }
                }
                ']' | '}' => {
                    depth = depth.saturating_sub(1);
                }
                _ => {}
            }
        }
        max
    }

    /// Rough deepest block nesting of Markdown (`>`, `-`, `*`, `+`, `1.`, indentation).
    pub fn markdown_depth(text: &str) -> usize {
        let mut max = 0usize;
        for line in text.lines() {
            let bytes = line.as_bytes();
            let mut depth = 0usize;
            let mut indent = 0usize;
            let mut spaces = 0usize;
            let mut i = 0usize;
            while i < bytes.len() {
                let b = bytes[i];
                let marker = match b {
                    b' ' => {
                        spaces += 1;
                        false
                    }
                    b'\t' => {
                        spaces += 4;
                        false
                    }
                    b'>' => true,
                    b'-' | b'*' | b'+' if i + 1 < bytes.len() && bytes[i + 1] == b' ' => true,
                    b'0'..=b'9' => {
                        let mut j = i;
                        while j < bytes.len() && bytes[j].is_ascii_digit() {
                            j += 1;
                        }
                        if j < bytes.len() && (bytes[j] == b'.' || bytes[j] == b')') {
                            i = j;
                            true
                        } else {
                            break;
                        }
                    }
                    _ => break,
                };
                if marker {
                    depth += 1;
                    indent += spaces / 2;
                    spaces = 0;
                }
                i += 1;
            }
            let total = depth + indent;
            if total > max {
                max = total;
            }
        }
        max
    }
}

// MARK: - CSV

/// Candidate delimiters tried by [`detect_delimiter`], in tie-break priority order.
pub const CSV_DELIMITERS: [char; 4] = [',', ';', '\t', '|'];

/// Parsed CSV table.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, serde::Deserialize)]
pub struct CsvTable {
    pub rows: Vec<Vec<String>>,
    pub delimiter: char,
    pub truncated: bool,
}

impl CsvTable {
    /// Widest row length (0 if empty).
    pub fn column_count(&self) -> usize {
        self.rows.iter().map(Vec::len).max().unwrap_or(0)
    }
}

/// Detects the delimiter of `text` over the first 20 records outside quotes.
pub fn detect_delimiter(text: &str) -> char {
    let chars: Vec<char> = text
        .strip_prefix('\u{FEFF}')
        .unwrap_or(text)
        .chars()
        .collect();
    let mut per_line: Vec<[usize; 4]> = Vec::new();
    let mut counts = [0usize; 4];
    let mut in_quotes = false;
    let mut line_has_content = false;
    let mut i = 0;
    while i < chars.len() && per_line.len() < 20 {
        let c = chars[i];
        if c == '"' {
            in_quotes = !in_quotes;
        } else if !in_quotes && (c == '\n' || c == '\r') {
            if line_has_content {
                per_line.push(counts);
            }
            counts = [0; 4];
            line_has_content = false;
            if c == '\r' && i + 1 < chars.len() && chars[i + 1] == '\n' {
                i += 1;
            }
            i += 1;
            continue;
        } else if !in_quotes {
            if let Some(k) = CSV_DELIMITERS.iter().position(|&d| d == c) {
                counts[k] += 1;
            }
        }
        line_has_content = true;
        i += 1;
    }
    if line_has_content && per_line.len() < 20 {
        per_line.push(counts);
    }

    let mut best = ',';
    let mut best_score = 0usize;
    for (k, &d) in CSV_DELIMITERS.iter().enumerate() {
        let first = per_line.first().map(|c| c[k]).unwrap_or(0);
        if first == 0 {
            continue;
        }
        let consistent = per_line.iter().all(|c| c[k] == first);
        let score = first + if consistent { 1_000_000 } else { 0 };
        if score > best_score {
            best = d;
            best_score = score;
        }
    }
    best
}

/// Parses `text` as RFC 4180 CSV with lenient spreadsheet compatibility.
pub fn parse_csv(
    text: &str,
    delimiter: Option<char>,
    max_rows: usize,
    skip_blank_lines: bool,
) -> CsvTable {
    let delim = delimiter.unwrap_or_else(|| detect_delimiter(text));
    let chars: Vec<char> = text
        .strip_prefix('\u{FEFF}')
        .unwrap_or(text)
        .chars()
        .collect();
    let mut rows: Vec<Vec<String>> = Vec::new();
    let mut row: Vec<String> = Vec::new();
    let mut field = String::new();
    let mut in_quotes = false;
    let mut quoted_field = false;
    let mut truncated = false;

    let mut i = 0;
    while i < chars.len() {
        let c = chars[i];
        if in_quotes {
            if c == '"' {
                if i + 1 < chars.len() && chars[i + 1] == '"' {
                    field.push('"');
                    i += 1;
                } else {
                    in_quotes = false;
                }
            } else {
                field.push(c);
            }
        } else if c == '"' {
            if field.is_empty() && !quoted_field {
                in_quotes = true;
                quoted_field = true;
            } else {
                field.push(c);
            }
        } else if c == delim {
            row.push(std::mem::take(&mut field));
            quoted_field = false;
        } else if c == '\r' || c == '\n' {
            if c == '\r' && i + 1 < chars.len() && chars[i + 1] == '\n' {
                i += 1;
            }
            row.push(std::mem::take(&mut field));
            quoted_field = false;
            let blank = row.len() == 1 && row[0].is_empty();
            if !(blank && skip_blank_lines) {
                if rows.len() >= max_rows {
                    truncated = true;
                    return CsvTable {
                        rows,
                        delimiter: delim,
                        truncated,
                    };
                }
                rows.push(std::mem::take(&mut row));
            } else {
                row.clear();
            }
        } else {
            field.push(c);
        }
        i += 1;
    }

    if !field.is_empty() || !row.is_empty() || quoted_field {
        row.push(field);
        let blank = row.len() == 1 && row[0].is_empty();
        if !(blank && skip_blank_lines) {
            if rows.len() >= max_rows {
                truncated = true;
            } else {
                rows.push(row);
            }
        }
    }

    CsvTable {
        rows,
        delimiter: delim,
        truncated,
    }
}

/// Escapes one CSV cell, quoting only when needed.
pub fn escape_csv(value: &str, delimiter: char) -> String {
    let needs = value
        .chars()
        .any(|c| c == delimiter || c == '"' || c == '\n' || c == '\r')
        || value.starts_with(' ')
        || value.ends_with(' ');
    if needs {
        format!("\"{}\"", value.replace('"', "\"\""))
    } else {
        value.to_string()
    }
}

/// Writes `rows` as RFC 4180 CSV with CRLF line endings.
pub fn write_csv(rows: &[Vec<String>], delimiter: char) -> String {
    let mut out = String::new();
    for row in rows {
        for (idx, value) in row.iter().enumerate() {
            if idx > 0 {
                out.push(delimiter);
            }
            out.push_str(&escape_csv(value, delimiter));
        }
        out.push_str("\r\n");
    }
    out
}

/// Decodes bytes of unknown encoding (UTF-8 w/ or w/o BOM, UTF-16LE/BE BOM, else Windows-1252).
pub fn decode_text(bytes: &[u8]) -> String {
    decode_utf8_or_cp1252(bytes)
}

// MARK: - CSV <-> JSON

pub const MAX_BYTES: usize = 20 * 1024 * 1024;
pub const MAX_COLUMNS: usize = 2_000;
pub const MAX_CELLS: u64 = 5_000_000;
pub const MAX_JSON_CHARS: u64 = 32 * 1024 * 1024;
pub const TOO_WIDE: &str = "Ce tableau a trop de colonnes pour être converti (2 000 au plus).";
pub const TOO_BIG: &str = "Ce tableau est trop grand pour être converti sur le téléphone.";

/// Refuses tables exceeding [`MAX_COLUMNS`] or [`MAX_CELLS`].
pub fn check_table_size(rows: usize, columns: usize) -> Result<(), DocumentError> {
    if columns > MAX_COLUMNS {
        return Err(DocumentError(TOO_WIDE.to_string()));
    }
    if (rows as u64).saturating_mul(columns as u64) > MAX_CELLS {
        return Err(DocumentError(TOO_BIG.to_string()));
    }
    Ok(())
}

/// Estimates output JSON character count for [`csv_to_json`].
pub fn json_size_estimate(data_rows: usize, header: &[String], source_len: usize) -> u64 {
    let header_cost: u64 = header.iter().map(|h| h.chars().count() as u64 + 12).sum();
    (data_rows as u64)
        .saturating_mul(header_cost)
        .saturating_add(source_len as u64)
}

/// Produces unique, non-blank header field names padded to `width`.
pub fn header_names(row: &[String], width: usize) -> Vec<String> {
    let count = width.max(row.len());
    let mut used = HashSet::with_capacity(count);
    (0..count)
        .map(|idx| {
            let base = row
                .get(idx)
                .map(|s| s.trim())
                .filter(|s| !s.is_empty())
                .map(str::to_string)
                .unwrap_or_else(|| format!("colonne {}", idx + 1));
            let mut name = base.clone();
            let mut n = 2;
            while !used.insert(name.clone()) {
                name = format!("{base} ({n})");
                n += 1;
            }
            name
        })
        .collect()
}

/// Converts CSV text to pretty-printed JSON array preserving exact column order.
pub fn csv_to_json(text: &str) -> Result<String, DocumentError> {
    let table = parse_csv(text, None, usize::MAX, true);
    if table.rows.is_empty() {
        return Err(DocumentError("Ce CSV est vide.".to_string()));
    }
    let data_rows = table.rows.len() - 1;
    check_table_size(data_rows, table.column_count())?;
    let header = header_names(&table.rows[0], table.column_count());
    if json_size_estimate(data_rows, &header, text.chars().count()) > MAX_JSON_CHARS {
        return Err(DocumentError(TOO_BIG.to_string()));
    }

    if data_rows == 0 {
        return Ok("[]\n".to_string());
    }
    let mut out = String::from("[\n");
    for (r_idx, row) in table.rows.iter().skip(1).enumerate() {
        if r_idx > 0 {
            out.push_str(",\n");
        }
        out.push_str("  {\n");
        for (c_idx, name) in header.iter().enumerate() {
            if c_idx > 0 {
                out.push_str(",\n");
            }
            let val = row.get(c_idx).map(String::as_str).unwrap_or("");
            let k_json = serde_json::to_string(name).unwrap_or_else(|_| "\"\"".to_string());
            let v_json = serde_json::to_string(val).unwrap_or_else(|_| "\"\"".to_string());
            out.push_str("    ");
            out.push_str(&k_json);
            out.push_str(": ");
            out.push_str(&v_json);
        }
        out.push_str("\n  }");
    }
    out.push_str("\n]\n");
    Ok(out)
}

/// Order-preserving JSON DOM so `json_to_csv` preserves exact key order without `serde_json/preserve_order`.
#[derive(Debug, Clone)]
enum OrderedJson {
    Null,
    Bool(bool),
    Number(serde_json::Number),
    String(String),
    Array(Vec<OrderedJson>),
    Object(Vec<(String, OrderedJson)>),
}

impl OrderedJson {
    fn to_compact_json(&self) -> String {
        match self {
            Self::Null => "null".to_string(),
            Self::Bool(b) => b.to_string(),
            Self::Number(n) => n.to_string(),
            Self::String(s) => serde_json::to_string(s).unwrap_or_else(|_| "\"\"".to_string()),
            Self::Array(items) => {
                let inner: Vec<String> = items.iter().map(Self::to_compact_json).collect();
                format!("[{}]", inner.join(","))
            }
            Self::Object(entries) => {
                let inner: Vec<String> = entries
                    .iter()
                    .map(|(k, v)| {
                        let kj = serde_json::to_string(k).unwrap_or_else(|_| "\"\"".to_string());
                        format!("{kj}:{}", v.to_compact_json())
                    })
                    .collect();
                format!("{{{}}}", inner.join(","))
            }
        }
    }

    fn as_cell(&self) -> String {
        match self {
            Self::Null => String::new(),
            Self::Bool(b) => b.to_string(),
            Self::Number(n) => n.to_string(),
            Self::String(s) => s.clone(),
            Self::Array(_) | Self::Object(_) => self.to_compact_json(),
        }
    }
}

struct OrderedJsonVisitor;

impl<'de> Visitor<'de> for OrderedJsonVisitor {
    type Value = OrderedJson;

    fn expecting(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("any valid JSON value")
    }

    fn visit_bool<E>(self, v: bool) -> Result<Self::Value, E> {
        Ok(OrderedJson::Bool(v))
    }

    fn visit_i64<E>(self, v: i64) -> Result<Self::Value, E> {
        Ok(OrderedJson::Number(v.into()))
    }

    fn visit_u64<E>(self, v: u64) -> Result<Self::Value, E> {
        Ok(OrderedJson::Number(v.into()))
    }

    fn visit_f64<E: serde::de::Error>(self, v: f64) -> Result<Self::Value, E> {
        serde_json::Number::from_f64(v)
            .map(OrderedJson::Number)
            .ok_or_else(|| E::custom("non-finite float"))
    }

    fn visit_str<E>(self, v: &str) -> Result<Self::Value, E> {
        Ok(OrderedJson::String(v.to_string()))
    }

    fn visit_string<E>(self, v: String) -> Result<Self::Value, E> {
        Ok(OrderedJson::String(v))
    }

    fn visit_unit<E>(self) -> Result<Self::Value, E> {
        Ok(OrderedJson::Null)
    }

    fn visit_none<E>(self) -> Result<Self::Value, E> {
        Ok(OrderedJson::Null)
    }

    fn visit_seq<A: SeqAccess<'de>>(self, mut seq: A) -> Result<Self::Value, A::Error> {
        let mut items = Vec::new();
        while let Some(elem) = seq.next_element_seed(OrderedJsonSeed)? {
            items.push(elem);
        }
        Ok(OrderedJson::Array(items))
    }

    fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
        let mut entries: Vec<(String, OrderedJson)> = Vec::new();
        while let Some(k) = map.next_key::<String>()? {
            let v = map.next_value_seed(OrderedJsonSeed)?;
            if let Some(slot) = entries.iter_mut().find(|(ek, _)| ek == &k) {
                slot.1 = v;
            } else {
                entries.push((k, v));
            }
        }
        Ok(OrderedJson::Object(entries))
    }
}

struct OrderedJsonSeed;

impl<'de> DeserializeSeed<'de> for OrderedJsonSeed {
    type Value = OrderedJson;

    fn deserialize<D: Deserializer<'de>>(self, deserializer: D) -> Result<Self::Value, D::Error> {
        deserializer.deserialize_any(OrderedJsonVisitor)
    }
}

impl<'de> Deserialize<'de> for OrderedJson {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        deserializer.deserialize_any(OrderedJsonVisitor)
    }
}

fn parse_single_ordered_json(text: &str) -> Result<OrderedJson, serde_json::Error> {
    let mut de = serde_json::Deserializer::from_str(text);
    let val = OrderedJson::deserialize(&mut de)?;
    de.end()?;
    Ok(val)
}

/// Converts JSON (array of objects, single object, JSON Lines, or array of scalars) to CSV.
pub fn json_to_csv(text: &str) -> Result<String, DocumentError> {
    let stripped = text.strip_prefix('\u{FEFF}').unwrap_or(text);
    let trimmed = stripped.trim();
    if trimmed.is_empty() {
        return Err(DocumentError("Ce JSON est vide.".to_string()));
    }
    if nesting::json_depth(trimmed) > nesting::MAX_DEPTH {
        return Err(DocumentError(nesting::MESSAGE.to_string()));
    }

    let items: Vec<OrderedJson> = match parse_single_ordered_json(trimmed) {
        Ok(OrderedJson::Array(arr)) => arr,
        Ok(obj @ OrderedJson::Object(_)) => vec![obj],
        Ok(_) => {
            return Err(DocumentError(
                "Ce JSON ne contient qu'une valeur : rien à mettre en tableau.".to_string(),
            ))
        }
        Err(_) => {
            let mut lines_out = Vec::new();
            let non_empty: Vec<&str> = trimmed
                .lines()
                .map(str::trim)
                .filter(|l| !l.is_empty())
                .collect();
            for (idx, line) in non_empty.iter().enumerate() {
                let item = parse_single_ordered_json(line).map_err(|_| {
                    DocumentError(format!(
                        "JSON invalide (ligne {}) : vérifiez le fichier.",
                        idx + 1
                    ))
                })?;
                lines_out.push(item);
            }
            lines_out
        }
    };

    if items.is_empty() {
        return Err(DocumentError(
            "Ce JSON ne contient aucune ligne à mettre en tableau.".to_string(),
        ));
    }

    const SCALAR_COL: &str = "valeur";
    let mut columns: Vec<String> = Vec::new();
    let mut seen: HashSet<String> = HashSet::new();
    for item in &items {
        match item {
            OrderedJson::Object(entries) => {
                for (k, _) in entries {
                    if seen.insert(k.clone()) {
                        columns.push(k.clone());
                    }
                }
            }
            _ => {
                if seen.insert(SCALAR_COL.to_string()) {
                    columns.push(SCALAR_COL.to_string());
                }
            }
        }
        if columns.len() > MAX_COLUMNS {
            return Err(DocumentError(TOO_WIDE.to_string()));
        }
    }
    check_table_size(items.len(), columns.len())?;

    let mut rows = Vec::with_capacity(items.len() + 1);
    rows.push(columns.clone());
    for item in &items {
        let row = columns
            .iter()
            .map(|col| match item {
                OrderedJson::Object(entries) => entries
                    .iter()
                    .find(|(k, _)| k == col)
                    .map(|(_, v)| v.as_cell())
                    .unwrap_or_default(),
                other if col == SCALAR_COL => other.as_cell(),
                _ => String::new(),
            })
            .collect();
        rows.push(row);
    }
    Ok(write_csv(&rows, ','))
}

// MARK: - JSON Pretty-Printer (Aperçu)

pub const MAX_INDENT_DEPTH: usize = 32;
pub const MAX_OUTPUT_CHARS: usize = 8 * 1024 * 1024;
pub const MAX_GROWTH: usize = 4;
const MIN_OUTPUT_ROOM: usize = 64 * 1024;

/// Maximum output character count allowed when re-indenting a JSON source of `length` chars.
pub fn json_pretty_output_limit(length: usize) -> usize {
    let grown = (MAX_GROWTH as u64)
        .saturating_mul(length as u64)
        .max(MIN_OUTPUT_ROOM as u64);
    grown.min(MAX_OUTPUT_CHARS as u64) as usize
}

/// Validates that `text` is a single JSON value within [`nesting::MAX_DEPTH`] and re-indents it
/// token-for-token with `indent` spaces, or returns `None` if invalid, too deep, or too large.
pub fn format_json_pretty(text: &str, indent: usize) -> Option<String> {
    if nesting::json_depth(text) > nesting::MAX_DEPTH {
        return None;
    }
    let mut de = serde_json::Deserializer::from_str(text);
    serde::de::IgnoredAny::deserialize(&mut de).ok()?;
    de.end().ok()?;
    reindent_json(text, indent)
}

/// Re-indents JSON whitespace outside strings without parsing; returns `None` past [`json_pretty_output_limit`].
pub fn reindent_json(text: &str, indent: usize) -> Option<String> {
    let chars: Vec<char> = text.chars().collect();
    let limit = json_pretty_output_limit(chars.len());
    let mut out = String::with_capacity((chars.len() + chars.len() / 4).min(limit));
    let mut out_chars = 0usize;
    let mut depth = 0usize;
    let mut in_string = false;
    let mut escaped = false;
    let mut i = 0usize;

    let push_newline = |out: &mut String, out_chars: &mut usize, depth: usize| {
        out.push('\n');
        let spaces = depth.min(MAX_INDENT_DEPTH) * indent;
        for _ in 0..spaces {
            out.push(' ');
        }
        *out_chars += 1 + spaces;
    };

    while i < chars.len() {
        if out_chars > limit {
            return None;
        }
        let c = chars[i];
        if in_string {
            out.push(c);
            out_chars += 1;
            if escaped {
                escaped = false;
            } else if c == '\\' {
                escaped = true;
            } else if c == '"' {
                in_string = false;
            }
            i += 1;
            continue;
        }
        match c {
            '"' => {
                in_string = true;
                out.push(c);
                out_chars += 1;
            }
            '{' | '[' => {
                let mut j = i + 1;
                while j < chars.len() && chars[j].is_whitespace() {
                    j += 1;
                }
                let close = if c == '{' { '}' } else { ']' };
                if j < chars.len() && chars[j] == close {
                    out.push(c);
                    out.push(close);
                    out_chars += 2;
                    i = j + 1;
                    continue;
                }
                out.push(c);
                out_chars += 1;
                depth += 1;
                push_newline(&mut out, &mut out_chars, depth);
            }
            '}' | ']' => {
                depth = depth.saturating_sub(1);
                push_newline(&mut out, &mut out_chars, depth);
                out.push(c);
                out_chars += 1;
            }
            ',' => {
                out.push(c);
                out_chars += 1;
                push_newline(&mut out, &mut out_chars, depth);
            }
            ':' => {
                out.push_str(": ");
                out_chars += 2;
            }
            ' ' | '\t' | '\n' | '\r' => {}
            other => {
                out.push(other);
                out_chars += 1;
            }
        }
        i += 1;
    }

    if out_chars > limit {
        None
    } else {
        Some(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rows(text: &str) -> Vec<Vec<String>> {
        parse_csv(text, None, usize::MAX, true).rows
    }

    #[test]
    fn csv_parsing_delimiters_and_round_trip() {
        assert_eq!(
            vec![vec!["nom", "âge"], vec!["Léa", "31"], vec!["Tom", "28"]],
            rows("nom,âge\nLéa,31\nTom,28\n")
        );
        assert_eq!(vec![vec!["a", "b"], vec!["1", "2"]], rows("a,b\n1,2"));
        assert_eq!(vec![vec!["a", "b"], vec!["1", "2"]], rows("a,b\r\n1,2\r\n"));
        assert_eq!(vec![vec!["a", "b"], vec!["1", "2"]], rows("a,b\r1,2\r"));

        let quoted =
            "titre,note\r\n\"Bonjour, monde\",\"Il a dit \"\"salut\"\"\"\r\n\"deux\r\nlignes\",x\r\n";
        assert_eq!(
            vec![
                vec!["titre", "note"],
                vec!["Bonjour, monde", "Il a dit \"salut\""],
                vec!["deux\r\nlignes", "x"]
            ],
            rows(quoted)
        );
        assert_eq!(
            vec![vec!["a", "", "c"], vec!["", "", ""]],
            rows("a,,c\n,\"\",\n")
        );
        assert_eq!(vec![vec!["x", ""]], rows("x,\"\""));
        assert_eq!(vec![vec!["a"], vec!["b"]], rows("a\n\n\nb\n"));
        assert_eq!(
            vec![vec!["a"], vec![""], vec!["b"]],
            parse_csv("a\n\nb\n", Some(','), usize::MAX, false).rows
        );
        assert_eq!(
            vec![vec!["id", "nom"], vec!["1", "Zoé"]],
            rows("\u{FEFF}id;nom\n1;Zoé\n")
        );
        assert_eq!(vec![vec!["a", "b,c\nd"]], rows("a,\"b,c\nd"));
        assert_eq!(vec![vec!["ab", "c"]], rows("\"a\"b,c"));
        assert_eq!(vec![vec!["5\" écran", "ok"]], rows("5\" écran,ok"));

        assert_eq!(',', detect_delimiter("a,b,c\n1,2,3\n"));
        assert_eq!(';', detect_delimiter("nom;prix\nPain;1,20\nLait;0,95\n"));
        assert_eq!('\t', detect_delimiter("a\tb\n1\t2\n"));
        assert_eq!('|', detect_delimiter("a|b|c\n1|2|3"));
        assert_eq!(';', detect_delimiter("\"a,b,c\";d\n\"e,f\";g\n"));
        assert_eq!(',', detect_delimiter("seule colonne\nvaleur\n"));
        assert_eq!(',', detect_delimiter(""));

        let t = parse_csv("a\nb\nc\nd\n", Some(','), 2, true);
        assert_eq!(vec![vec!["a"], vec!["b"]], t.rows);
        assert!(t.truncated);
        assert!(!parse_csv("a\nb\n", Some(','), 2, true).truncated);

        assert_eq!(
            "\"x,y\",\"say \"\"hi\"\"\",\"two\nlines\",\" pad\"\r\n",
            write_csv(
                &[vec![
                    "x,y".to_string(),
                    "say \"hi\"".to_string(),
                    "two\nlines".to_string(),
                    " pad".to_string()
                ]],
                ','
            )
        );

        let mut bom_utf8 = vec![0xEF, 0xBB, 0xBF];
        bom_utf8.extend_from_slice("été".as_bytes());
        assert_eq!("été", decode_text(&bom_utf8));
        assert_eq!(
            "prénom;€",
            decode_text(&[0x70, 0x72, 0xE9, 0x6E, 0x6F, 0x6D, 0x3B, 0x80])
        );
    }

    #[test]
    fn csv_json_conversions_and_limits() {
        let json = csv_to_json("nom;âge;ville\nLéa;31;Nice\nTom;28\n").unwrap();
        let nom_pos = json.find("\"nom\"").unwrap();
        let age_pos = json.find("\"âge\"").unwrap();
        let ville_pos = json.find("\"ville\"").unwrap();
        assert!(nom_pos < age_pos && age_pos < ville_pos);
        assert!(json.contains("\"ville\": \"\""));

        assert_eq!(
            vec!["a", "colonne 2", "a (2)", "colonne 4"],
            header_names(&["a".into(), " ".into(), "a".into()], 4)
        );
        assert!(csv_to_json("\n\n").is_err());

        let csv = json_to_csv(
            r#"[{"nom":"Léa","age":31},{"nom":"Tom","ville":"Nice, France","tags":["a","b"],"x":null}]"#,
        )
        .unwrap();
        assert_eq!(
            "nom,age,ville,tags,x\r\nLéa,31,,,\r\nTom,,\"Nice, France\",\"[\"\"a\"\",\"\"b\"\"]\",\r\n",
            csv
        );
        assert_eq!(
            "a\r\n1\r\n2\r\n",
            json_to_csv("{\"a\":1}\n{\"a\":2}\n").unwrap()
        );
        assert_eq!(
            "a,b\r\n1,true\r\n",
            json_to_csv("{\"a\":1,\"b\":true}").unwrap()
        );
        assert_eq!(
            "valeur\r\n1\r\ndeux\r\n",
            json_to_csv("[1,\"deux\"]").unwrap()
        );
        assert_eq!("a\r\n1\r\n", json_to_csv("\u{FEFF}[{\"a\":1}]").unwrap());

        assert!(json_to_csv("").is_err());
        assert!(json_to_csv("[]").is_err());
        assert!(json_to_csv("42").is_err());
        assert!(json_to_csv("{\"a\":").is_err());

        let rt = "id,texte\r\n1,\"Bonjour, \"\"ami\"\"\"\r\n2,é\r\n";
        assert_eq!(rt, json_to_csv(&csv_to_json(rt).unwrap()).unwrap());

        assert!(json_to_csv(&format!("{}{}", "[".repeat(500), "]".repeat(500))).is_err());
        assert_eq!(
            "a\r\n[[[[[[\r\n",
            json_to_csv(r#"[{"a":"[[[[[["}]"#).unwrap()
        );
        assert_eq!(
            150,
            nesting::json_depth(&format!("{}{}", "[".repeat(150), "]".repeat(150)))
        );
        assert_eq!(1, nesting::json_depth(r#"["\"[["]"#));

        let wide = format!("{}\n{}", ",".repeat(MAX_COLUMNS + 10), "x\n".repeat(3));
        assert_eq!(Err(DocumentError(TOO_WIDE.to_string())), csv_to_json(&wide));
        assert_eq!(
            Err(DocumentError(TOO_BIG.to_string())),
            check_table_size(5_000, 1_001)
        );
        assert!(check_table_size(2_500, 2_000).is_ok());
    }

    #[test]
    fn json_pretty_formatting_and_caps() {
        assert_eq!(
            Some(
                "{\n  \"b\": 1,\n  \"a\": [\n    true,\n    \"x, y\"\n  ],\n  \"e\": {},\n  \"u\": \"https://a/b\"\n}"
                    .to_string()
            ),
            format_json_pretty(
                r#"{"b":1,"a":[true,"x, y"],"e":{ },"u":"https://a/b"}"#,
                2
            )
        );
        assert_eq!(
            Some("[\n  1\n]".to_string()),
            format_json_pretty("[1]\n", 2)
        );
        assert_eq!(None, format_json_pretty("{\"a\": ", 2));
        assert_eq!(None, format_json_pretty("{\"a\":1}\n{\"a\":2}", 2));
        assert_eq!(None, format_json_pretty(&"[".repeat(500), 2));
        assert_eq!(None, format_json_pretty("{\"a\":1} junk", 2));
        assert_eq!(
            Some("{\n  \"k\": \"a\\\"{,\"\n}".to_string()),
            reindent_json(r#"{"k":"a\"{,"}"#, 2)
        );

        let deep = format!("{}1{}", "[".repeat(40), "]".repeat(40));
        let pretty = reindent_json(&deep, 2).unwrap();
        let widest = pretty
            .lines()
            .map(|l| l.len() - l.trim_start().len())
            .max()
            .unwrap();
        assert_eq!(MAX_INDENT_DEPTH * 2, widest);
        assert_eq!(4 * 1024 * 1024, json_pretty_output_limit(1024 * 1024));
    }
}
