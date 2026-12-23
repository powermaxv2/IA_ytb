//! Linear-time single-pass syntax highlighter mirroring `core/preview/Highlighter.kt`.
//!
//! No regexes, no recursion, strictly bounded token count (`MAX_TOKENS`), guaranteed O(n) steps.
//! All token/line offsets are UTF-16 code-unit indices matching Kotlin `String` / Compose `AnnotatedString`.

use gulp_foundation::safe_names;
use serde::{Deserialize, Serialize};

/// Maximum tokens produced for one file.
pub const MAX_TOKENS: usize = 300_000;

/// Supported syntax-highlighting language families.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum CodeLang {
    Kotlin,
    Java,
    JavaScript,
    TypeScript,
    Python,
    CLike,
    Shell,
    Markup,
    Css,
    Json,
    Yaml,
    Plain,
}

impl CodeLang {
    pub const ALL: &'static [Self] = &[
        Self::Kotlin,
        Self::Java,
        Self::JavaScript,
        Self::TypeScript,
        Self::Python,
        Self::CLike,
        Self::Shell,
        Self::Markup,
        Self::Css,
        Self::Json,
        Self::Yaml,
        Self::Plain,
    ];

    pub fn label(self) -> &'static str {
        match self {
            Self::Kotlin => "Kotlin",
            Self::Java => "Java",
            Self::JavaScript => "JavaScript",
            Self::TypeScript => "TypeScript",
            Self::Python => "Python",
            Self::CLike => "C / C++ / Go / Rust…",
            Self::Shell => "Shell",
            Self::Markup => "XML / HTML",
            Self::Css => "CSS",
            Self::Json => "JSON",
            Self::Yaml => "YAML",
            Self::Plain => "Texte",
        }
    }

    /// Infers [`CodeLang`] from a file name (`"MainActivity.kt"` -> `Kotlin`, `"Dockerfile"` -> `Shell`).
    pub fn from_name(name: &str) -> Self {
        let lower = name.to_lowercase();
        if lower == "dockerfile" || lower == "makefile" || lower.ends_with(".dockerfile") {
            return Self::Shell;
        }
        match safe_names::extension_of(name).as_str() {
            "kt" | "kts" | "gradle" => Self::Kotlin,
            "java" | "groovy" | "scala" => Self::Java,
            "js" | "mjs" | "cjs" | "jsx" => Self::JavaScript,
            "ts" | "tsx" | "mts" | "cts" => Self::TypeScript,
            "py" | "pyw" | "pyi" => Self::Python,
            "c" | "h" | "cpp" | "hpp" | "cc" | "cxx" | "hh" | "cs" | "go" | "rs" | "swift"
            | "dart" | "php" | "m" | "mm" | "lua" | "sql" | "r" | "pl" => Self::CLike,
            "sh" | "bash" | "zsh" | "fish" | "ksh" | "env" | "bat" | "cmd" | "ps1"
            | "dockerfile" | "makefile" => Self::Shell,
            "xml" | "svg" | "html" | "htm" | "xhtml" | "vue" | "plist" | "xsd" | "xsl" | "fxml"
            | "tex" => Self::Markup,
            "css" | "scss" | "less" | "sass" => Self::Css,
            "json" | "geojson" | "jsonl" | "ndjson" | "webmanifest" => Self::Json,
            "yaml" | "yml" | "toml" | "properties" | "ini" | "cfg" | "conf" => Self::Yaml,
            _ => Self::Plain,
        }
    }
}

/// Syntax highlight category.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum TokenType {
    Keyword,
    String,
    Comment,
    Number,
    Type,
    Annotation,
    Tag,
    Attr,
}

/// One non-overlapping highlighted span (`[start, end)` in UTF-16 code units).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Token {
    pub start: usize,
    pub end: usize,
    pub kind: TokenType,
}

/// Normalizes `\r\n` and lone `\r` line endings to `\n`.
pub fn normalize_line_ends(text: &str) -> String {
    if !text.contains('\r') {
        text.to_string()
    } else {
        text.replace("\r\n", "\n").replace('\r', "\n")
    }
}

/// UTF-16 offsets where each line starts (first is always 0; trailing `\n` does not open an extra line).
pub fn line_starts(text: &str) -> Vec<usize> {
    let mut starts = vec![0usize];
    let mut utf16 = 0usize;
    let total_utf16: usize = text.encode_utf16().count();
    for ch in text.chars() {
        let next = utf16 + ch.len_utf16();
        if ch == '\n' && next < total_utf16 {
            starts.push(next);
        }
        utf16 = next;
    }
    starts
}

/// Exclusive UTF-16 end offset of line `index` (before its `\n`).
pub fn line_end(text: &str, starts: &[usize], index: usize) -> usize {
    if index + 1 < starts.len() {
        return starts[index + 1] - 1;
    }
    let len = text.encode_utf16().count();
    if text.ends_with('\n') && len > starts[index] {
        len - 1
    } else {
        len
    }
}

/// Slices tokens overlapping `[from, to)` via binary search, clipping and shifting relative to `from`.
pub fn spans_in(tokens: &[Token], from: usize, to: usize) -> Vec<Token> {
    if tokens.is_empty() || to <= from {
        return Vec::new();
    }
    let mut lo = 0usize;
    let mut hi = tokens.len();
    while lo < hi {
        let mid = (lo + hi) >> 1;
        if tokens[mid].end <= from {
            lo = mid + 1;
        } else {
            hi = mid;
        }
    }
    let mut out = Vec::new();
    let mut i = lo;
    while i < tokens.len() && tokens[i].start < to {
        let t = &tokens[i];
        let s = t.start.max(from);
        let e = t.end.min(to);
        if e > s {
            out.push(Token {
                start: s - from,
                end: e - from,
                kind: t.kind,
            });
        }
        i += 1;
    }
    out
}

/// Tokenizes `text` for `lang`.
pub fn tokenize(text: &str, lang: CodeLang) -> Vec<Token> {
    tokenize_metered(text, lang).0
}

/// Tokenizes `text` for `lang`, returning `(tokens, steps)` to assert linear work bounds.
pub fn tokenize_metered(text: &str, lang: CodeLang) -> (Vec<Token>, u64) {
    if lang == CodeLang::Plain {
        return (Vec::new(), 0);
    }
    let mut state = ScanState::new(text);
    match lang {
        CodeLang::Plain => {}
        CodeLang::Markup => scan_markup(&mut state),
        CodeLang::Json => scan_json(&mut state),
        CodeLang::Yaml => scan_yaml(&mut state),
        CodeLang::Css => scan_css(&mut state),
        other => scan_clike(&mut state, spec_of(other)),
    }
    (state.tokens, state.steps)
}

struct ScanState {
    chars: Vec<char>,
    utf16_offsets: Vec<usize>,
    tokens: Vec<Token>,
    steps: u64,
}

impl ScanState {
    fn new(text: &str) -> Self {
        let mut chars = Vec::with_capacity(text.len());
        let mut utf16_offsets = Vec::with_capacity(text.len() + 1);
        let mut off = 0usize;
        for ch in text.chars() {
            utf16_offsets.push(off);
            off += ch.len_utf16();
            chars.push(ch);
        }
        utf16_offsets.push(off);
        Self {
            chars,
            utf16_offsets,
            tokens: Vec::new(),
            steps: 0,
        }
    }

    fn len(&self) -> usize {
        self.chars.len()
    }

    fn full(&self) -> bool {
        self.tokens.len() >= MAX_TOKENS
    }

    fn tick(&mut self) -> bool {
        self.steps += 1;
        true
    }

    fn add(&mut self, start_idx: usize, end_idx: usize, kind: TokenType) {
        if end_idx > start_idx && !self.full() {
            self.tokens.push(Token {
                start: self.utf16_offsets[start_idx],
                end: self.utf16_offsets[end_idx],
                kind,
            });
        }
    }

    fn at(&self, i: usize, pat: &[char]) -> bool {
        self.chars.len() >= i + pat.len() && &self.chars[i..i + pat.len()] == pat
    }

    fn find_char(&mut self, needle: char, from: usize) -> Option<usize> {
        let start = from.min(self.chars.len());
        for i in start..self.chars.len() {
            if self.chars[i] == needle {
                self.steps += (i + 1 - start) as u64;
                return Some(i);
            }
        }
        self.steps += (self.chars.len() - start) as u64;
        None
    }

    fn find_pat(&mut self, needle: &[char], from: usize) -> Option<usize> {
        let start = from.min(self.chars.len());
        if needle.is_empty() || start + needle.len() > self.chars.len() {
            self.steps += (self.chars.len() - start) as u64;
            return None;
        }
        for i in start..=self.chars.len() - needle.len() {
            if &self.chars[i..i + needle.len()] == needle {
                self.steps += (i + needle.len() - start) as u64;
                return Some(i);
            }
        }
        self.steps += (self.chars.len() - start) as u64;
        None
    }

    fn line_end_from(&mut self, i: usize) -> usize {
        self.find_char('\n', i).unwrap_or(self.chars.len())
    }

    fn string_end(&mut self, i: usize, quote: char, multiline: bool) -> usize {
        let mut j = i + 1;
        while self.tick() && j < self.len() {
            let c = self.chars[j];
            if c == '\\' {
                j = (j + 2).min(self.len());
                continue;
            }
            if c == quote {
                return j + 1;
            }
            if c == '\n' && !multiline {
                return j;
            }
            j += 1;
        }
        self.len()
    }

    fn number_end(&mut self, i: usize) -> usize {
        let is_hex = self.chars.len() >= i + 2
            && self.chars[i] == '0'
            && matches!(self.chars[i + 1], 'x' | 'X');
        let mut j = i;
        while self.tick() && j < self.len() {
            let c = self.chars[j];
            let ok = c.is_alphanumeric()
                || c == '_'
                || (c == '.' && j + 1 < self.len() && self.chars[j + 1].is_numeric())
                || (matches!(c, '+' | '-')
                    && j > i
                    && matches!(self.chars[j - 1], 'e' | 'E')
                    && !is_hex);
            if !ok {
                break;
            }
            j += 1;
        }
        j
    }

    fn slice_string(&self, start: usize, end: usize) -> String {
        self.chars[start..end].iter().collect()
    }
}

fn is_ident_start(c: char) -> bool {
    c.is_alphabetic() || c == '_'
}

fn is_ident_part(c: char) -> bool {
    c.is_alphanumeric() || c == '_'
}

struct CLikeSpec {
    keywords: &'static [&'static str],
    line_comments: &'static [&'static [char]],
    block_comment: bool,
    triple_quotes: bool,
    backtick: bool,
    annotations: bool,
    types: bool,
    dollar_vars: bool,
    preprocessor: bool,
}

const SLASH_COMMENT: &[char] = &['/', '/'];
const HASH_COMMENT: &[char] = &['#'];
const DASH_COMMENT: &[char] = &['-', '-'];

const KOTLIN_WORDS: &[&str] = &[
    "package",
    "import",
    "class",
    "interface",
    "fun",
    "val",
    "var",
    "object",
    "companion",
    "data",
    "sealed",
    "enum",
    "annotation",
    "open",
    "abstract",
    "override",
    "private",
    "protected",
    "internal",
    "public",
    "if",
    "else",
    "when",
    "for",
    "while",
    "do",
    "return",
    "break",
    "continue",
    "try",
    "catch",
    "finally",
    "throw",
    "is",
    "in",
    "as",
    "typealias",
    "this",
    "super",
    "null",
    "true",
    "false",
    "const",
    "lateinit",
    "suspend",
    "inline",
    "reified",
    "by",
    "init",
    "constructor",
    "where",
    "out",
    "vararg",
    "operator",
    "infix",
    "tailrec",
    "external",
    "crossinline",
    "noinline",
    "value",
];

const JAVA_WORDS: &[&str] = &[
    "abstract",
    "assert",
    "boolean",
    "break",
    "byte",
    "case",
    "catch",
    "char",
    "class",
    "const",
    "continue",
    "default",
    "do",
    "double",
    "else",
    "enum",
    "extends",
    "final",
    "finally",
    "float",
    "for",
    "goto",
    "if",
    "implements",
    "import",
    "instanceof",
    "int",
    "interface",
    "long",
    "native",
    "new",
    "package",
    "private",
    "protected",
    "public",
    "return",
    "short",
    "static",
    "strictfp",
    "super",
    "switch",
    "synchronized",
    "this",
    "throw",
    "throws",
    "transient",
    "try",
    "void",
    "volatile",
    "while",
    "true",
    "false",
    "null",
    "var",
    "record",
    "yield",
    "sealed",
    "permits",
    "def",
];

const JS_WORDS: &[&str] = &[
    "break",
    "case",
    "catch",
    "class",
    "const",
    "continue",
    "debugger",
    "default",
    "delete",
    "do",
    "else",
    "export",
    "extends",
    "finally",
    "for",
    "function",
    "if",
    "import",
    "in",
    "instanceof",
    "let",
    "new",
    "return",
    "super",
    "switch",
    "this",
    "throw",
    "try",
    "typeof",
    "var",
    "void",
    "while",
    "with",
    "yield",
    "async",
    "await",
    "of",
    "static",
    "get",
    "set",
    "true",
    "false",
    "null",
    "undefined",
    "from",
];

const TS_WORDS: &[&str] = &[
    "break",
    "case",
    "catch",
    "class",
    "const",
    "continue",
    "debugger",
    "default",
    "delete",
    "do",
    "else",
    "export",
    "extends",
    "finally",
    "for",
    "function",
    "if",
    "import",
    "in",
    "instanceof",
    "let",
    "new",
    "return",
    "super",
    "switch",
    "this",
    "throw",
    "try",
    "typeof",
    "var",
    "void",
    "while",
    "with",
    "yield",
    "async",
    "await",
    "of",
    "static",
    "get",
    "set",
    "true",
    "false",
    "null",
    "undefined",
    "from",
    "interface",
    "type",
    "enum",
    "implements",
    "namespace",
    "declare",
    "abstract",
    "private",
    "protected",
    "public",
    "readonly",
    "as",
    "any",
    "number",
    "string",
    "boolean",
    "never",
    "unknown",
    "keyof",
    "is",
    "satisfies",
];

const PYTHON_WORDS: &[&str] = &[
    "False", "None", "True", "and", "as", "assert", "async", "await", "break", "class", "continue",
    "def", "del", "elif", "else", "except", "finally", "for", "from", "global", "if", "import",
    "in", "is", "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try", "while",
    "with", "yield", "self", "match", "case",
];

const C_WORDS: &[&str] = &[
    "auto",
    "break",
    "case",
    "char",
    "const",
    "continue",
    "default",
    "do",
    "double",
    "else",
    "enum",
    "extern",
    "float",
    "for",
    "goto",
    "if",
    "inline",
    "int",
    "long",
    "register",
    "return",
    "short",
    "signed",
    "sizeof",
    "static",
    "struct",
    "switch",
    "typedef",
    "union",
    "unsigned",
    "void",
    "volatile",
    "while",
    "bool",
    "true",
    "false",
    "nullptr",
    "NULL",
    "class",
    "namespace",
    "template",
    "typename",
    "public",
    "private",
    "protected",
    "virtual",
    "override",
    "new",
    "delete",
    "this",
    "using",
    "try",
    "catch",
    "throw",
    "func",
    "package",
    "import",
    "go",
    "defer",
    "chan",
    "map",
    "range",
    "type",
    "var",
    "interface",
    "fn",
    "let",
    "mut",
    "impl",
    "trait",
    "pub",
    "use",
    "mod",
    "match",
    "self",
    "Self",
    "crate",
    "where",
    "loop",
    "as",
    "ref",
    "move",
    "async",
    "await",
    "dyn",
    "guard",
    "extension",
    "protocol",
    "init",
    "deinit",
    "nil",
    "final",
    "late",
    "required",
    "function",
    "echo",
    "foreach",
    "elseif",
    "null",
    "string",
    "internal",
    "readonly",
    "select",
    "from",
    "insert",
    "update",
    "delete",
    "into",
    "values",
    "create",
    "table",
    "and",
    "or",
    "not",
    "local",
    "end",
    "then",
    "elsif",
];

const SHELL_WORDS: &[&str] = &[
    "if",
    "then",
    "else",
    "elif",
    "fi",
    "for",
    "while",
    "until",
    "do",
    "done",
    "case",
    "esac",
    "in",
    "function",
    "return",
    "local",
    "export",
    "source",
    "alias",
    "unset",
    "readonly",
    "declare",
    "echo",
    "exit",
    "break",
    "continue",
    "set",
    "shift",
    "trap",
    "cd",
    "FROM",
    "RUN",
    "CMD",
    "COPY",
    "ADD",
    "ENV",
    "WORKDIR",
    "ENTRYPOINT",
    "EXPOSE",
    "ARG",
    "USER",
    "VOLUME",
    "LABEL",
];

fn spec_of(lang: CodeLang) -> CLikeSpec {
    match lang {
        CodeLang::Kotlin => CLikeSpec {
            keywords: KOTLIN_WORDS,
            line_comments: &[SLASH_COMMENT],
            block_comment: true,
            triple_quotes: true,
            backtick: false,
            annotations: true,
            types: true,
            dollar_vars: false,
            preprocessor: false,
        },
        CodeLang::Java => CLikeSpec {
            keywords: JAVA_WORDS,
            line_comments: &[SLASH_COMMENT],
            block_comment: true,
            triple_quotes: true,
            backtick: false,
            annotations: true,
            types: true,
            dollar_vars: false,
            preprocessor: false,
        },
        CodeLang::JavaScript => CLikeSpec {
            keywords: JS_WORDS,
            line_comments: &[SLASH_COMMENT],
            block_comment: true,
            triple_quotes: false,
            backtick: true,
            annotations: true,
            types: true,
            dollar_vars: false,
            preprocessor: false,
        },
        CodeLang::TypeScript => CLikeSpec {
            keywords: TS_WORDS,
            line_comments: &[SLASH_COMMENT],
            block_comment: true,
            triple_quotes: false,
            backtick: true,
            annotations: true,
            types: true,
            dollar_vars: false,
            preprocessor: false,
        },
        CodeLang::Python => CLikeSpec {
            keywords: PYTHON_WORDS,
            line_comments: &[HASH_COMMENT],
            block_comment: false,
            triple_quotes: true,
            backtick: false,
            annotations: true,
            types: true,
            dollar_vars: false,
            preprocessor: false,
        },
        CodeLang::Shell => CLikeSpec {
            keywords: SHELL_WORDS,
            line_comments: &[HASH_COMMENT],
            block_comment: false,
            triple_quotes: false,
            backtick: true,
            annotations: false,
            types: false,
            dollar_vars: true,
            preprocessor: false,
        },
        _ => CLikeSpec {
            keywords: C_WORDS,
            line_comments: &[SLASH_COMMENT, DASH_COMMENT],
            block_comment: true,
            triple_quotes: false,
            backtick: true,
            annotations: true,
            types: true,
            dollar_vars: false,
            preprocessor: true,
        },
    }
}

fn scan_clike(s: &mut ScanState, spec: CLikeSpec) {
    let mut i = 0;
    let mut line_start = true;
    while s.tick() && i < s.len() && !s.full() {
        let c = s.chars[i];
        if c == '\n' {
            line_start = true;
            i += 1;
            continue;
        }
        if c == ' ' || c == '\t' {
            i += 1;
            continue;
        }
        let at_line_start = line_start;
        line_start = false;

        if spec.block_comment && s.at(i, &['/', '*']) {
            let end = s
                .find_pat(&['*', '/'], i + 2)
                .map(|p| p + 2)
                .unwrap_or(s.len());
            s.add(i, end, TokenType::Comment);
            i = end;
            continue;
        }
        if let Some(&line_pat) = spec.line_comments.iter().find(|&&p| s.at(i, p)) {
            let hash_ok = line_pat != HASH_COMMENT || i == 0 || !is_ident_part(s.chars[i - 1]);
            let dash_ok = line_pat != DASH_COMMENT
                || (spec.preprocessor && (at_line_start || (i > 0 && s.chars[i - 1] == ' ')));
            if hash_ok && dash_ok {
                let end = s.line_end_from(i);
                s.add(i, end, TokenType::Comment);
                i = end;
                continue;
            }
        }
        if spec.preprocessor && c == '#' && at_line_start {
            let end = s.line_end_from(i);
            s.add(i, end, TokenType::Annotation);
            i = end;
            continue;
        }
        if spec.triple_quotes && (s.at(i, &['"', '"', '"']) || s.at(i, &['\'', '\'', '\''])) {
            let q = [s.chars[i], s.chars[i + 1], s.chars[i + 2]];
            let end = s.find_pat(&q, i + 3).map(|p| p + 3).unwrap_or(s.len());
            s.add(i, end, TokenType::String);
            i = end;
            continue;
        }
        if c == '"' || c == '\'' || (c == '`' && spec.backtick) {
            let end = s.string_end(i, c, c == '`');
            s.add(i, end, TokenType::String);
            i = end;
            continue;
        }
        if spec.dollar_vars && c == '$' && i + 1 < s.len() {
            let mut j = i + 1;
            if s.chars[j] == '{' {
                j += 1;
                while s.tick() && j < s.len() && s.chars[j] != '}' && s.chars[j] != '\n' {
                    j += 1;
                }
                if j < s.len() && s.chars[j] == '}' {
                    j += 1;
                }
            } else {
                while s.tick()
                    && j < s.len()
                    && (is_ident_part(s.chars[j])
                        || (j == i + 1
                            && matches!(s.chars[j], '@' | '#' | '?' | '$' | '!' | '*' | '0'..='9')))
                {
                    j += 1;
                }
            }
            if j > i + 1 {
                s.add(i, j, TokenType::Attr);
                i = j;
                continue;
            }
        }
        if spec.annotations && c == '@' && i + 1 < s.len() && is_ident_start(s.chars[i + 1]) {
            let mut j = i + 1;
            while s.tick() && j < s.len() && (is_ident_part(s.chars[j]) || s.chars[j] == '.') {
                j += 1;
            }
            s.add(i, j, TokenType::Annotation);
            i = j;
            continue;
        }
        if (c.is_numeric() || (c == '.' && i + 1 < s.len() && s.chars[i + 1].is_numeric()))
            && (i == 0 || !is_ident_part(s.chars[i - 1]))
        {
            let end = s.number_end(i);
            s.add(i, end, TokenType::Number);
            i = end;
            continue;
        }
        if is_ident_start(c) || (c == '$' && !spec.dollar_vars) {
            let mut j = i + 1;
            while s.tick() && j < s.len() && (is_ident_part(s.chars[j]) || s.chars[j] == '$') {
                j += 1;
            }
            let word = s.slice_string(i, j);
            if spec.keywords.contains(&word.as_str()) {
                s.add(i, j, TokenType::Keyword);
            } else if spec.types
                && j - i > 1
                && s.chars[i].is_uppercase()
                && s.chars[i..j].iter().any(|ch| ch.is_lowercase())
            {
                s.add(i, j, TokenType::Type);
            }
            i = j;
            continue;
        }
        i += 1;
    }
}

fn scan_markup(s: &mut ScanState) {
    let mut i = 0;
    while s.tick() && i < s.len() && !s.full() {
        if s.at(i, &['<', '!', '-', '-']) {
            let end = s
                .find_pat(&['-', '-', '>'], i + 4)
                .map(|p| p + 3)
                .unwrap_or(s.len());
            s.add(i, end, TokenType::Comment);
            i = end;
            continue;
        }
        if s.at(i, &['<', '!', '[', 'C', 'D', 'A', 'T', 'A', '[']) {
            let end = s
                .find_pat(&[']', ']', '>'], i)
                .map(|p| p + 3)
                .unwrap_or(s.len());
            s.add(i, end, TokenType::String);
            i = end;
            continue;
        }
        if s.chars[i] == '<'
            && i + 1 < s.len()
            && (s.chars[i + 1].is_alphabetic() || matches!(s.chars[i + 1], '/' | '!' | '?'))
        {
            i = scan_markup_tag(s, i);
            continue;
        }
        i += 1;
    }
}

fn scan_markup_tag(s: &mut ScanState, start: usize) -> usize {
    let mut i = start + 1;
    while s.tick() && i < s.len() && matches!(s.chars[i], '/' | '!' | '?') {
        i += 1;
    }
    while s.tick()
        && i < s.len()
        && (s.chars[i].is_alphanumeric() || matches!(s.chars[i], ':' | '-' | '_' | '.'))
    {
        i += 1;
    }
    s.add(start, i, TokenType::Tag);
    while s.tick() && i < s.len() && !s.full() {
        let c = s.chars[i];
        if c == '>' {
            s.add(i, i + 1, TokenType::Tag);
            return i + 1;
        } else if matches!(c, '/' | '?') && i + 1 < s.len() && s.chars[i + 1] == '>' {
            s.add(i, i + 2, TokenType::Tag);
            return i + 2;
        } else if c == '"' || c == '\'' {
            let end = s.find_char(c, i + 1).map(|p| p + 1).unwrap_or(s.len());
            s.add(i, end, TokenType::String);
            i = end;
        } else if c.is_alphabetic() || matches!(c, '_' | ':' | '@') {
            let mut j = i + 1;
            while s.tick()
                && j < s.len()
                && (s.chars[j].is_alphanumeric() || matches!(s.chars[j], ':' | '-' | '_' | '.'))
            {
                j += 1;
            }
            s.add(i, j, TokenType::Attr);
            i = j;
        } else if c == '<' {
            return i;
        } else {
            i += 1;
        }
    }
    i
}

fn scan_json(s: &mut ScanState) {
    let mut i = 0;
    while s.tick() && i < s.len() && !s.full() {
        let c = s.chars[i];
        if c == '"' {
            let end = s.string_end(i, '"', false);
            let mut k = end;
            while s.tick() && k < s.len() && s.chars[k].is_whitespace() {
                k += 1;
            }
            let kind = if k < s.len() && s.chars[k] == ':' {
                TokenType::Attr
            } else {
                TokenType::String
            };
            s.add(i, end, kind);
            i = end;
        } else if c == '-' || c.is_numeric() {
            let end = s.number_end(i + 1);
            s.add(i, end, TokenType::Number);
            i = end;
        } else if c.is_alphabetic() {
            let mut j = i;
            while s.tick() && j < s.len() && s.chars[j].is_alphabetic() {
                j += 1;
            }
            let word = s.slice_string(i, j);
            if matches!(word.as_str(), "true" | "false" | "null") {
                s.add(i, j, TokenType::Keyword);
            }
            i = j;
        } else {
            i += 1;
        }
    }
}

fn scan_yaml(s: &mut ScanState) {
    const CONSTANTS: &[&str] = &[
        "true", "false", "null", "yes", "no", "on", "off", "True", "False", "Null", "~",
    ];
    let mut line_start = 0;
    while s.tick() && line_start < s.len() && !s.full() {
        let end = s.line_end_from(line_start);
        let mut i = line_start;
        while s.tick() && i < end && matches!(s.chars[i], ' ' | '\t') {
            i += 1;
        }
        if i < end {
            if matches!(s.chars[i], '#' | ';') {
                s.add(i, end, TokenType::Comment);
            } else if s.chars[i] == '[' {
                s.add(i, end, TokenType::Tag);
            } else {
                if s.chars[i] == '-' && i + 1 < end && s.chars[i + 1] == ' ' {
                    i += 2;
                }
                let mut j = i;
                while s.tick() && j < end && !matches!(s.chars[j], ':' | '=' | '#' | '"' | '\'') {
                    j += 1;
                }
                if j < end
                    && matches!(s.chars[j], ':' | '=')
                    && j > i
                    && (j + 1 >= end || s.chars[j + 1] == ' ' || s.chars[j] == '=')
                {
                    s.add(i, j, TokenType::Attr);
                    i = j + 1;
                }
                let from = i;
                while s.tick() && i < end && !s.full() {
                    let c = s.chars[i];
                    if c == '#' && (i == from || s.chars[i - 1] == ' ') {
                        s.add(i, end, TokenType::Comment);
                        break;
                    } else if c == '"' || c == '\'' {
                        let e = s.string_end(i, c, false).min(end);
                        s.add(i, e, TokenType::String);
                        i = e;
                    } else if matches!(c, ' ' | '\t') {
                        i += 1;
                    } else {
                        let mut k = i;
                        while s.tick() && k < end && !matches!(s.chars[k], ' ' | ',' | ']' | '}') {
                            k += 1;
                        }
                        let word = s.slice_string(i, k);
                        if CONSTANTS.contains(&word.as_str()) {
                            s.add(i, k, TokenType::Keyword);
                        } else if !word.is_empty()
                            && (s.chars[i].is_numeric()
                                || (s.chars[i] == '-' && k - i > 1 && s.chars[i + 1].is_numeric()))
                            && s.chars[i..k].iter().all(|&ch| {
                                ch.is_numeric()
                                    || matches!(
                                        ch,
                                        '.' | '-'
                                            | '+'
                                            | '_'
                                            | 'e'
                                            | 'E'
                                            | 'x'
                                            | 'X'
                                            | 'a'..='f'
                                            | 'A'..='F'
                                            | ':'
                                    )
                            })
                        {
                            s.add(i, k, TokenType::Number);
                        }
                        i = if k == i { k + 1 } else { k };
                    }
                }
            }
        }
        line_start = end + 1;
    }
}

fn scan_css(s: &mut ScanState) {
    let mut i = 0;
    let mut depth = 0usize;
    while s.tick() && i < s.len() && !s.full() {
        let c = s.chars[i];
        if s.at(i, &['/', '*']) {
            let end = s
                .find_pat(&['*', '/'], i + 2)
                .map(|p| p + 2)
                .unwrap_or(s.len());
            s.add(i, end, TokenType::Comment);
            i = end;
        } else if s.at(i, &['/', '/']) && (i == 0 || s.chars[i - 1] != ':') {
            let end = s.line_end_from(i);
            s.add(i, end, TokenType::Comment);
            i = end;
        } else if c == '"' || c == '\'' {
            let end = s.string_end(i, c, false);
            s.add(i, end, TokenType::String);
            i = end;
        } else if c == '{' {
            depth += 1;
            i += 1;
        } else if c == '}' {
            depth = depth.saturating_sub(1);
            i += 1;
        } else if c == '@' {
            let mut j = i + 1;
            while s.tick() && j < s.len() && (s.chars[j].is_alphanumeric() || s.chars[j] == '-') {
                j += 1;
            }
            s.add(i, j, TokenType::Keyword);
            i = j;
        } else if c == '#' && depth > 0 {
            let mut j = i + 1;
            while s.tick() && j < s.len() && s.chars[j].is_alphanumeric() {
                j += 1;
            }
            s.add(i, j, TokenType::Number);
            i = j;
        } else if c.is_numeric()
            || (c == '.' && i + 1 < s.len() && s.chars[i + 1].is_numeric() && depth > 0)
        {
            let mut j = s.number_end(i);
            if j < s.len() && s.chars[j] == '%' {
                j += 1;
            }
            s.add(i, j, TokenType::Number);
            i = j;
        } else if c.is_alphabetic() || c == '-' || c == '_' {
            let mut j = i + 1;
            while s.tick()
                && j < s.len()
                && (s.chars[j].is_alphanumeric() || matches!(s.chars[j], '-' | '_'))
            {
                j += 1;
            }
            if depth > 0 {
                let mut k = j;
                while s.tick() && k < s.len() && matches!(s.chars[k], ' ' | '\t') {
                    k += 1;
                }
                if k < s.len() && s.chars[k] == ':' {
                    s.add(i, j, TokenType::Attr);
                }
            } else if i == 0 || !matches!(s.chars[i - 1], '.' | '#' | ':') {
                s.add(i, j, TokenType::Tag);
            }
            i = j;
        } else {
            i += 1;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn slice_utf16(text: &str, start: usize, end: usize) -> String {
        let units: Vec<u16> = text.encode_utf16().collect();
        String::from_utf16_lossy(&units[start..end])
    }

    fn typed(text: &str, lang: CodeLang) -> Vec<(String, TokenType)> {
        tokenize(text, lang)
            .into_iter()
            .map(|t| (slice_utf16(text, t.start, t.end), t.kind))
            .collect()
    }

    #[test]
    fn languages_from_names() {
        assert_eq!(CodeLang::Kotlin, CodeLang::from_name("MainActivity.kt"));
        assert_eq!(CodeLang::Kotlin, CodeLang::from_name("build.gradle.kts"));
        assert_eq!(CodeLang::TypeScript, CodeLang::from_name("app.tsx"));
        assert_eq!(CodeLang::Python, CodeLang::from_name("script.py"));
        assert_eq!(CodeLang::CLike, CodeLang::from_name("main.rs"));
        assert_eq!(CodeLang::Shell, CodeLang::from_name("Dockerfile"));
        assert_eq!(CodeLang::Markup, CodeLang::from_name("index.HTML"));
        assert_eq!(CodeLang::Yaml, CodeLang::from_name("ci.yml"));
        assert_eq!(CodeLang::Plain, CodeLang::from_name("notes.txt"));
    }

    #[test]
    fn kotlin_python_shell_c_markup_json_yaml_css() {
        let code = "@Composable\nfun Hello(name: String = \"Gulp\") { // salut\n    val n = 0x1F + 2.5e3 /* bloc */\n}";
        let t = typed(code, CodeLang::Kotlin);
        for expected in [
            ("@Composable", TokenType::Annotation),
            ("fun", TokenType::Keyword),
            ("val", TokenType::Keyword),
            ("Hello", TokenType::Type),
            ("String", TokenType::Type),
            ("\"Gulp\"", TokenType::String),
            ("// salut", TokenType::Comment),
            ("/* bloc */", TokenType::Comment),
            ("0x1F", TokenType::Number),
            ("2.5e3", TokenType::Number),
        ] {
            assert!(
                t.contains(&(expected.0.to_string(), expected.1)),
                "missing {expected:?}"
            );
        }
        assert!(typed("val x2 = a1", CodeLang::Kotlin)
            .iter()
            .all(|(_, ty)| *ty != TokenType::Number));

        let py = typed("x = \"a\\\"b\" + '''multi\nline'''", CodeLang::Python);
        assert_eq!(("\"a\\\"b\"".to_string(), TokenType::String), py[0]);
        assert_eq!(("'''multi\nline'''".to_string(), TokenType::String), py[1]);

        let sh = typed("echo $HOME ${PATH} # fin", CodeLang::Shell);
        assert!(sh.contains(&("echo".to_string(), TokenType::Keyword)));
        assert!(sh.contains(&("$HOME".to_string(), TokenType::Attr)));
        assert!(sh.contains(&("${PATH}".to_string(), TokenType::Attr)));
        assert!(sh.contains(&("# fin".to_string(), TokenType::Comment)));

        let c = typed("#include <stdio.h>\nint i; i--;", CodeLang::CLike);
        assert_eq!(
            ("#include <stdio.h>".to_string(), TokenType::Annotation),
            c[0]
        );
        assert!(c.iter().all(|(_, ty)| *ty != TokenType::Comment));

        let markup = typed(
            "<!-- c --><a href=\"x\" disabled>t</a><br/>",
            CodeLang::Markup,
        );
        assert_eq!(
            vec![
                ("<!-- c -->".to_string(), TokenType::Comment),
                ("<a".to_string(), TokenType::Tag),
                ("href".to_string(), TokenType::Attr),
                ("\"x\"".to_string(), TokenType::String),
                ("disabled".to_string(), TokenType::Attr),
                (">".to_string(), TokenType::Tag),
                ("</a".to_string(), TokenType::Tag),
                (">".to_string(), TokenType::Tag),
                ("<br".to_string(), TokenType::Tag),
                ("/>".to_string(), TokenType::Tag),
            ],
            markup
        );

        let js = typed(
            r#"{"name": "Gulp", "n": -1.5, "ok": true, "x": null}"#,
            CodeLang::Json,
        );
        assert_eq!(
            vec![
                ("\"name\"".to_string(), TokenType::Attr),
                ("\"Gulp\"".to_string(), TokenType::String),
                ("\"n\"".to_string(), TokenType::Attr),
                ("-1.5".to_string(), TokenType::Number),
                ("\"ok\"".to_string(), TokenType::Attr),
                ("true".to_string(), TokenType::Keyword),
                ("\"x\"".to_string(), TokenType::Attr),
                ("null".to_string(), TokenType::Keyword),
            ],
            js
        );

        let y = typed(
            "# conf\nname: gulp # app\nport: 8080\nlist:\n  - true\n[section]",
            CodeLang::Yaml,
        );
        for expected in [
            ("# conf", TokenType::Comment),
            ("name", TokenType::Attr),
            ("# app", TokenType::Comment),
            ("8080", TokenType::Number),
            ("true", TokenType::Keyword),
            ("[section]", TokenType::Tag),
        ] {
            assert!(y.contains(&(expected.0.to_string(), expected.1)));
        }

        let css = typed(
            "body { color: #fff; margin: 1.5em; } @media x {}",
            CodeLang::Css,
        );
        for expected in [
            ("body", TokenType::Tag),
            ("color", TokenType::Attr),
            ("#fff", TokenType::Number),
            ("1.5em", TokenType::Number),
            ("@media", TokenType::Keyword),
        ] {
            assert!(css.contains(&(expected.0.to_string(), expected.1)));
        }
    }

    #[test]
    fn ordered_bounded_lines_spans_and_linear_pathological_work() {
        let sample = "fun a() { \"s\" /* c */ 1 }\n<x y='1'>\n# h\n".repeat(50);
        for &lang in CodeLang::ALL {
            let tokens = tokenize(&sample, lang);
            for w in tokens.windows(2) {
                assert!(w[1].start >= w[0].end);
            }
            assert!(tokens
                .iter()
                .all(|t| t.end > t.start && t.end <= sample.len()));
        }

        let text = normalize_line_ends("val a = 1\r\n\"x\ny\"\rfin\n");
        assert_eq!("val a = 1\n\"x\ny\"\nfin\n", text);
        let starts = line_starts(&text);
        assert_eq!(vec![0, 10, 13, 16], starts);
        assert_eq!(9, line_end(&text, &starts, 0));
        assert_eq!(19, line_end(&text, &starts, 3));
        let tokens = tokenize(&text, CodeLang::Kotlin);
        assert_eq!(
            vec![
                Token {
                    start: 0,
                    end: 3,
                    kind: TokenType::Keyword
                },
                Token {
                    start: 8,
                    end: 9,
                    kind: TokenType::Number
                }
            ],
            spans_in(&tokens, 0, 9)
        );
        assert_eq!(
            vec![Token {
                start: 0,
                end: 2,
                kind: TokenType::String
            }],
            spans_in(&tokens, 10, 12)
        );
        assert!(spans_in(&tokens, 5, 5).is_empty());
        assert_eq!(vec![0], line_starts(""));

        let patterns = [
            "${\n", "${", "\"\n", "'\n", "`", "/*", "<a \"", "<!--", "\"\"\"", "a: \"\n", "{\"",
        ];
        for p in patterns {
            let big = p.repeat(65_536 / p.len());
            for &lang in CodeLang::ALL {
                let (_, steps) = tokenize_metered(&big, lang);
                assert!(
                    steps <= 8 * big.len() as u64,
                    "'{p}' in {lang:?} took {steps} steps for {} chars",
                    big.len()
                );
            }
        }
    }
}
