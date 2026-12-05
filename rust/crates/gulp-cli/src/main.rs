//! Native desktop CLI sharing the Gulp Rust core crates.

use std::fs::{self, File};
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::ExitCode;

use clap::{Parser, Subcommand, ValueEnum};
use gulp_chat::chat_stats::ChatStats;
use gulp_chat::whatsapp_parser;
use gulp_foundation::{file_kind, fmt, fs_safe, mime_types, safe_names};
use gulp_handy::bill_split::{self, Bill, BillCurrency, Diner, Tip};
use gulp_handy::qr_payload::{self, QrMatrix, QrPayload};
use gulp_handy::units::{self, Ingredient};
use gulp_imaging::meta_strip;
use gulp_media::audio_tools::WavJoin;
use gulp_security::passwords::{self, PasswordOptions, Separator};
use gulp_security::zip_safety::{ZipCentralDirectory, ZipNames};
use gulp_text::{csv_json, markdown, text_counter};

const CRATES_COUNT: usize = 7;
const TOOLS_COUNT: usize = 44;

#[derive(Debug, Parser)]
#[command(
    name = "gulp",
    version,
    about = "Gulp offline utilities CLI powered by the Gulp Rust core"
)]
pub struct Cli {
    #[command(subcommand)]
    pub command: Commands,
}

#[derive(Debug, Subcommand)]
pub enum Commands {
    /// Print Gulp Rust core version and crate/tool summary.
    Version,

    /// Sanitize a file name (optionally replacing its extension).
    Sanitize {
        /// Original file name to sanitize.
        name: String,
        /// Optional replacement extension (without leading dot).
        #[arg(long)]
        ext: Option<String>,
    },

    /// Inspect a file's magic bytes, kind, MIME type, size, and SHA-256 hash.
    Sniff {
        /// Path to the file to inspect.
        file: PathBuf,
        /// Output result as JSON.
        #[arg(long)]
        json: bool,
    },

    /// Generate or check passwords, passphrases, and PINs.
    Password {
        #[command(subcommand)]
        action: PasswordAction,
    },

    /// Safely inspect a ZIP archive's central directory without extracting.
    ZipCheck {
        /// Path to the ZIP archive.
        file: PathBuf,
        /// Maximum number of central directory entries to read.
        #[arg(long, default_value_t = ZipNames::MAX_ENTRIES)]
        max_entries: usize,
    },

    /// Compute character, word, sentence, reading time, and SMS statistics.
    TextStats {
        /// Literal text or path to an existing UTF-8 file.
        input: String,
        /// Output result as JSON.
        #[arg(long)]
        json: bool,
    },

    /// Render a Markdown file to a standalone HTML document.
    Md2html {
        /// Path to the input Markdown file.
        file: PathBuf,
        /// Optional HTML document title (defaults to file stem).
        #[arg(long)]
        title: Option<String>,
        /// Optional output HTML path (writes to stdout if omitted).
        #[arg(short, long)]
        out: Option<PathBuf>,
    },

    /// Convert a CSV file to JSON.
    Csv2json {
        /// Path to the input CSV file.
        file: PathBuf,
        /// Optional output JSON path (writes to stdout if omitted).
        #[arg(short, long)]
        out: Option<PathBuf>,
    },

    /// Convert a JSON file to CSV.
    Json2csv {
        /// Path to the input JSON file.
        file: PathBuf,
        /// Optional output CSV path (writes to stdout if omitted).
        #[arg(short, long)]
        out: Option<PathBuf>,
    },

    /// Parse a WhatsApp chat export (.txt) and summarize statistics.
    Whatsapp {
        /// Path to the exported WhatsApp .txt file.
        file: PathBuf,
        /// Output full stats as JSON.
        #[arg(long)]
        json: bool,
    },

    /// Split a restaurant bill evenly across diners with optional tip.
    Bill {
        /// Total bill amount (e.g. "45.50" or "45,50").
        total: String,
        /// Number of diners (1..=20).
        diners: usize,
        /// Optional tip percentage (e.g. 10).
        #[arg(long, default_value_t = 0)]
        tip: i32,
        /// Round each share up to the next whole unit.
        #[arg(long)]
        round_up: bool,
        /// Currency symbol to use.
        #[arg(long, value_enum, default_value_t = CliCurrency::Eur)]
        currency: CliCurrency,
    },

    /// Convert units using a free-text query (e.g. "5 km en mi" or "20 C en F").
    Units {
        /// Conversion query string.
        query: String,
    },

    /// Parse a QR payload and render a QR code in the terminal.
    Qr {
        /// Text or payload to encode / inspect.
        text: String,
        /// Show only parsed payload metadata without rendering the matrix.
        #[arg(long)]
        parse_only: bool,
        /// Render using plain ASCII ("##" / "  ") instead of Unicode half-blocks.
        #[arg(long)]
        ascii: bool,
    },

    /// Losslessly strip EXIF/metadata from a JPEG, PNG, or WebP image.
    WipeMeta {
        /// Path to the source image.
        input: PathBuf,
        /// Path to write the stripped image.
        output: PathBuf,
    },

    /// Concatenate compatible PCM WAV files into one output WAV.
    WavJoin {
        /// Output WAV file path.
        out: PathBuf,
        /// Input WAV file paths (at least one).
        #[arg(required = true)]
        inputs: Vec<PathBuf>,
        /// Silence gap between parts in milliseconds.
        #[arg(long, default_value_t = 0)]
        gap_ms: i32,
    },
}

#[derive(Debug, Clone, Copy, ValueEnum)]
pub enum CliSeparator {
    Dash,
    Dot,
    Underscore,
    Space,
}

impl From<CliSeparator> for Separator {
    fn from(value: CliSeparator) -> Self {
        match value {
            CliSeparator::Dash => Self::Dash,
            CliSeparator::Dot => Self::Dot,
            CliSeparator::Underscore => Self::Underscore,
            CliSeparator::Space => Self::Space,
        }
    }
}

#[derive(Debug, Clone, Copy, ValueEnum)]
pub enum CliCurrency {
    Eur,
    Usd,
    Gbp,
    Chf,
}

impl From<CliCurrency> for BillCurrency {
    fn from(value: CliCurrency) -> Self {
        match value {
            CliCurrency::Eur => Self::Euro,
            CliCurrency::Usd => Self::Dollar,
            CliCurrency::Gbp => Self::Pound,
            CliCurrency::Chf => Self::Franc,
        }
    }
}

#[derive(Debug, Subcommand)]
pub enum PasswordAction {
    /// Generate a random character password.
    Random {
        #[arg(long, default_value_t = 20)]
        length: usize,
        #[arg(long)]
        no_lower: bool,
        #[arg(long)]
        no_upper: bool,
        #[arg(long)]
        no_digits: bool,
        #[arg(long)]
        no_symbols: bool,
        #[arg(long)]
        avoid_ambiguous: bool,
    },
    /// Generate a French Diceware passphrase.
    Passphrase {
        #[arg(long, default_value_t = 5)]
        words: usize,
        #[arg(long, value_enum, default_value_t = CliSeparator::Dash)]
        separator: CliSeparator,
        #[arg(long)]
        no_capitalize: bool,
        #[arg(long)]
        no_number: bool,
    },
    /// Generate a numeric PIN avoiding trivial patterns.
    Pin {
        #[arg(long, default_value_t = 6)]
        length: usize,
    },
    /// Estimate the entropy and strength of a password.
    Check {
        /// Password to evaluate.
        password: String,
    },
}

fn main() -> ExitCode {
    let cli = Cli::parse();
    match run(cli) {
        Ok(output) => {
            if !output.is_empty() {
                println!("{output}");
            }
            ExitCode::SUCCESS
        }
        Err(err) => {
            eprintln!("error: {err}");
            ExitCode::FAILURE
        }
    }
}

pub fn run(cli: Cli) -> Result<String, String> {
    match cli.command {
        Commands::Version => Ok(cmd_version()),
        Commands::Sanitize { name, ext } => Ok(cmd_sanitize(&name, ext.as_deref())),
        Commands::Sniff { file, json } => cmd_sniff(&file, json),
        Commands::Password { action } => Ok(cmd_password(action)),
        Commands::ZipCheck { file, max_entries } => cmd_zip_check(&file, max_entries),
        Commands::TextStats { input, json } => cmd_text_stats(&input, json),
        Commands::Md2html { file, title, out } => {
            cmd_md2html(&file, title.as_deref(), out.as_deref())
        }
        Commands::Csv2json { file, out } => cmd_csv2json(&file, out.as_deref()),
        Commands::Json2csv { file, out } => cmd_json2csv(&file, out.as_deref()),
        Commands::Whatsapp { file, json } => cmd_whatsapp(&file, json),
        Commands::Bill {
            total,
            diners,
            tip,
            round_up,
            currency,
        } => cmd_bill(&total, diners, tip, round_up, currency.into()),
        Commands::Units { query } => cmd_units(&query),
        Commands::Qr {
            text,
            parse_only,
            ascii,
        } => cmd_qr(&text, parse_only, ascii),
        Commands::WipeMeta { input, output } => cmd_wipe_meta(&input, &output),
        Commands::WavJoin {
            out,
            inputs,
            gap_ms,
        } => cmd_wav_join(&out, &inputs, gap_ms),
    }
}

fn cmd_version() -> String {
    format!(
        "gulp {} (Rust core: {} domain crates, {} offline tools)\n\
         crates: gulp-foundation, gulp-security, gulp-text, gulp-chat, gulp-handy, gulp-imaging, gulp-media",
        env!("CARGO_PKG_VERSION"),
        CRATES_COUNT,
        TOOLS_COUNT
    )
}

fn cmd_sanitize(name: &str, ext: Option<&str>) -> String {
    let clean = safe_names::sanitize_default(name);
    match ext {
        Some(e) => safe_names::with_extension(safe_names::base_of(&clean), e),
        None => clean,
    }
}

fn cmd_sniff(path: &Path, as_json: bool) -> Result<String, String> {
    let meta = fs::metadata(path).map_err(|e| format!("cannot stat {}: {e}", path.display()))?;
    let mut f = File::open(path).map_err(|e| format!("cannot open {}: {e}", path.display()))?;
    let mut head = vec![0u8; file_kind::HEAD_SIZE];
    let n = f
        .read(&mut head)
        .map_err(|e| format!("cannot read {}: {e}", path.display()))?;
    head.truncate(n);

    let name = path
        .file_name()
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_default();
    let mime = mime_types::from_name(&name);
    let mime_str = mime.unwrap_or(mime_types::OCTET_STREAM);
    let kind = file_kind::detect(&name, mime, &head);
    let sniffed = file_kind::sniff(&head);
    let sha256 =
        fs_safe::sha256_file(path).map_err(|e| format!("cannot hash {}: {e}", path.display()))?;
    let magic_hex = hex::encode(&head[..head.len().min(8)]);
    let size_i64 = i64::try_from(meta.len()).unwrap_or(i64::MAX);

    if as_json {
        let obj = serde_json::json!({
            "file": path.display().to_string(),
            "size_bytes": meta.len(),
            "size_human": fmt::human_size_si(size_i64),
            "kind": format!("{kind:?}"),
            "sniffed": sniffed.map(|s| format!("{s:?}")),
            "mime": mime_str,
            "looks_like_text": file_kind::looks_like_text(&head),
            "magic_hex": magic_hex,
            "sha256": sha256,
        });
        serde_json::to_string_pretty(&obj).map_err(|e| e.to_string())
    } else {
        Ok(format!(
            "file:    {}\nsize:    {} ({} B)\nkind:    {:?}\nsniffed: {}\nmime:    {}\ntext:    {}\nmagic:   {}\nsha256:  {}",
            path.display(),
            fmt::human_size_si(size_i64),
            meta.len(),
            kind,
            sniffed.map_or_else(|| "none".to_string(), |s| format!("{s:?}")),
            mime_str,
            file_kind::looks_like_text(&head),
            magic_hex,
            sha256,
        ))
    }
}

fn cmd_password(action: PasswordAction) -> String {
    match action {
        PasswordAction::Random {
            length,
            no_lower,
            no_upper,
            no_digits,
            no_symbols,
            avoid_ambiguous,
        } => {
            let opts = PasswordOptions {
                length,
                lower: !no_lower,
                upper: !no_upper,
                digits: !no_digits,
                symbols: !no_symbols,
                avoid_ambiguous,
                ..PasswordOptions::default()
            };
            let gen = passwords::random_password(&opts);
            format!(
                "{}\n({} · {})",
                gen.text,
                passwords::bits_text(gen.bits),
                passwords::crack_time(gen.bits)
            )
        }
        PasswordAction::Passphrase {
            words,
            separator,
            no_capitalize,
            no_number,
        } => {
            let opts = PasswordOptions {
                words,
                separator: separator.into(),
                capitalize: !no_capitalize,
                add_number: !no_number,
                ..PasswordOptions::default()
            };
            let gen = passwords::passphrase(&opts);
            format!(
                "{}\n({} · {})",
                gen.text,
                passwords::bits_text(gen.bits),
                passwords::crack_time(gen.bits)
            )
        }
        PasswordAction::Pin { length } => {
            let gen = passwords::pin(length);
            format!("{} ({})", gen.text, passwords::bits_text(gen.bits))
        }
        PasswordAction::Check { password } => {
            let checked = passwords::check(&password);
            let mut lines = vec![
                format!("strength:   {}", checked.strength().label()),
                format!("entropy:    {}", passwords::bits_text(checked.bits)),
                format!("crack time: {}", passwords::crack_time(checked.bits)),
                format!("common:     {}", checked.common),
            ];
            if !checked.tips.is_empty() {
                lines.push(format!("tips:       {}", checked.tips.join(" ; ")));
            }
            lines.join("\n")
        }
    }
}

fn cmd_zip_check(path: &Path, max_entries: usize) -> Result<String, String> {
    let cd = ZipCentralDirectory::read(path, max_entries).ok_or_else(|| {
        format!(
            "{} is not a valid ZIP archive or cannot be read",
            path.display()
        )
    })?;
    let truncated = cd.total_entries > cd.entries.len();
    let listing = ZipNames::tree(&cd.entries, cd.total_entries, truncated);
    let mut lines = vec![
        format!("archive:    {}", path.display()),
        format!(
            "entries:    {} (files: {}, truncated: {})",
            listing.total_entries,
            listing.files(),
            listing.truncated
        ),
        format!(
            "size:       {} uncompressed / {} compressed",
            fmt::human_size_si(listing.total_size.max(0)),
            fmt::human_size_si(listing.total_compressed.max(0))
        ),
        format!("suspicious: {}", listing.suspicious),
    ];
    for entry in &cd.entries {
        if let Some(warning) = ZipNames::warning(&entry.name) {
            lines.push(format!("  [WARN] {} -> {}", entry.name, warning));
        }
    }
    Ok(lines.join("\n"))
}

fn cmd_text_stats(input: &str, as_json: bool) -> Result<String, String> {
    let text = if Path::new(input).is_file() {
        fs::read_to_string(input).map_err(|e| format!("cannot read {input}: {e}"))?
    } else {
        input.to_string()
    };
    let s = text_counter::stats(&text);
    let sms = text_counter::sms(&text);
    if as_json {
        let obj = serde_json::json!({
            "stats": s,
            "sms_parts": sms.parts,
            "sms_unicode": sms.unicode,
            "sms_units": sms.units,
            "sms_per_part": sms.per_part,
        });
        serde_json::to_string_pretty(&obj).map_err(|e| e.to_string())
    } else {
        Ok(format!(
            "characters:           {} ({} without spaces)\n\
             words:                {}\n\
             sentences:            {}\n\
             paragraphs:           {}\n\
             lines:                {}\n\
             reading / speaking:   {} / {}\n\
             longest word:         {}\n\
             sms:                  {} part(s) ({})",
            s.characters,
            s.characters_no_spaces,
            s.words,
            s.sentences,
            s.paragraphs,
            s.lines,
            text_counter::duration(s.reading_seconds as i32),
            text_counter::duration(s.speaking_seconds as i32),
            if s.longest_word.is_empty() {
                "-"
            } else {
                &s.longest_word
            },
            sms.parts,
            if sms.unicode { "UCS-2" } else { "GSM-7" },
        ))
    }
}

fn write_or_return(content: String, out: Option<&Path>) -> Result<String, String> {
    if let Some(dest) = out {
        fs::write(dest, &content).map_err(|e| format!("cannot write {}: {e}", dest.display()))?;
        Ok(format!(
            "wrote {} ({} bytes)",
            dest.display(),
            content.len()
        ))
    } else {
        Ok(content)
    }
}

fn cmd_md2html(file: &Path, title: Option<&str>, out: Option<&Path>) -> Result<String, String> {
    let md =
        fs::read_to_string(file).map_err(|e| format!("cannot read {}: {e}", file.display()))?;
    let fallback_title = file
        .file_stem()
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_else(|| "Document".to_string());
    let html =
        markdown::render_markdown_html(&md, title.unwrap_or(&fallback_title)).map_err(|e| e.0)?;
    write_or_return(html, out)
}

fn cmd_csv2json(file: &Path, out: Option<&Path>) -> Result<String, String> {
    let bytes = fs::read(file).map_err(|e| format!("cannot read {}: {e}", file.display()))?;
    let text = csv_json::decode_text(&bytes);
    let json = csv_json::csv_to_json(&text).map_err(|e| e.0)?;
    write_or_return(json, out)
}

fn cmd_json2csv(file: &Path, out: Option<&Path>) -> Result<String, String> {
    let text =
        fs::read_to_string(file).map_err(|e| format!("cannot read {}: {e}", file.display()))?;
    let csv = csv_json::json_to_csv(&text).map_err(|e| e.0)?;
    write_or_return(csv, out)
}

fn cmd_whatsapp(file: &Path, as_json: bool) -> Result<String, String> {
    let text =
        fs::read_to_string(file).map_err(|e| format!("cannot read {}: {e}", file.display()))?;
    let messages = whatsapp_parser::parse(&text)
        .ok_or_else(|| format!("{} is not a recognized WhatsApp export", file.display()))?;
    let stats = ChatStats::of(&messages).map_err(|e| e.to_string())?;
    if as_json {
        return stats.to_json().map_err(|e| e.to_string());
    }
    let mut lines = vec![
        format!("file:         {}", file.display()),
        format!("messages:     {}", stats.messages.len()),
        format!("participants: {}", stats.people.len()),
        format!(
            "days:         {} ({} active)",
            stats.days, stats.active_days
        ),
        format!("words:        {}", stats.words()),
        format!("media:        {}", stats.media_count()),
        format!("peak hour:    {:02}h", stats.peak_hour()),
    ];
    for p in stats.people.iter().take(5) {
        lines.push(format!(
            "  - {}: {} msg, {} words",
            p.name, p.messages, p.words
        ));
    }
    Ok(lines.join("\n"))
}

fn cmd_bill(
    total: &str,
    diners_count: usize,
    tip_pct: i32,
    round_up: bool,
    currency: BillCurrency,
) -> Result<String, String> {
    let total_cents =
        bill_split::parse_amount(total).ok_or_else(|| format!("invalid amount: {total}"))?;
    if diners_count == 0 || diners_count > bill_split::MAX_DINERS {
        return Err(format!(
            "diners must be between 1 and {}",
            bill_split::MAX_DINERS
        ));
    }
    let diners: Vec<Diner> = (1..=diners_count)
        .map(|i| Diner::new(format!("Personne {i}")))
        .collect();
    let mut bill = Bill::new(total_cents, diners);
    bill.tip = if tip_pct > 0 {
        Tip::Percent(tip_pct)
    } else {
        Tip::None
    };
    bill.round_up = round_up;
    bill.currency = currency;
    let split = bill_split::split(&bill);
    if let Some(problem) = split.problem {
        return Err(problem.to_string());
    }
    Ok(bill_split::recap(&bill, &split))
}

fn cmd_units(query_str: &str) -> Result<String, String> {
    let q = units::parse_query(query_str, None)
        .ok_or_else(|| format!("could not parse unit query: {query_str}"))?;
    let from = q
        .from
        .ok_or_else(|| format!("no source unit recognized in query: {query_str}"))?;
    if let Some(to) = q.to {
        if units::impossible(q.value, from) {
            return Err(format!("impossible value for {}", from.name));
        }
        let result = units::convert(q.value, from, to, Ingredient::Water);
        Ok(units::sentence(q.value, from, result, to))
    } else {
        let rows = units::table(q.value, from, Ingredient::Water);
        let mut lines = vec![format!(
            "{} ({}):",
            units::format_with(q.value, from),
            from.quantity.label()
        )];
        for row in rows {
            lines.push(format!(
                "  = {} ({})",
                units::format_with(row.value, row.unit),
                row.unit.name
            ));
        }
        Ok(lines.join("\n"))
    }
}

fn render_qr_matrix(matrix: &QrMatrix, ascii: bool) -> String {
    let mut out = String::new();
    let border = 1usize;
    let full = matrix.size + border * 2;
    let dark = |x: usize, y: usize| -> bool {
        if x < border || y < border {
            return false;
        }
        let mx = x - border;
        let my = y - border;
        mx < matrix.size && my < matrix.size && matrix.get(mx, my)
    };
    if ascii {
        for y in 0..full {
            for x in 0..full {
                out.push_str(if dark(x, y) { "##" } else { "  " });
            }
            out.push('\n');
        }
    } else {
        let mut y = 0;
        while y < full {
            for x in 0..full {
                let top = dark(x, y);
                let bot = if y + 1 < full { dark(x, y + 1) } else { false };
                let ch = match (top, bot) {
                    (true, true) => '█',
                    (true, false) => '▀',
                    (false, true) => '▄',
                    (false, false) => ' ',
                };
                out.push(ch);
            }
            out.push('\n');
            y += 2;
        }
    }
    out.trim_end_matches('\n').to_string()
}

fn cmd_qr(text: &str, parse_only: bool, ascii: bool) -> Result<String, String> {
    let payload = QrPayload::parse(text, None);
    let header = format!("payload: {}", payload.title());
    if parse_only {
        let json = serde_json::to_string_pretty(&payload).map_err(|e| e.to_string())?;
        return Ok(format!("{header}\n{json}"));
    }
    let matrix = qr_payload::encode_qr(text)
        .ok_or_else(|| "cannot encode QR (empty or exceeds 900 chars)".to_string())?;
    Ok(format!(
        "{header} ({}x{}, ec={})\n{}",
        matrix.size,
        matrix.size,
        if matrix.strong { "H" } else { "M" },
        render_qr_matrix(&matrix, ascii)
    ))
}

fn cmd_wipe_meta(input: &Path, output: &Path) -> Result<String, String> {
    let data = fs::read(input).map_err(|e| format!("cannot read {}: {e}", input.display()))?;
    let fmt_kind = meta_strip::format_of(&data)
        .ok_or_else(|| format!("unsupported image format: {}", input.display()))?;
    let stripped = meta_strip::strip(&data, None).map_err(|e| e.0)?;
    fs::write(output, &stripped).map_err(|e| format!("cannot write {}: {e}", output.display()))?;
    let saved = data.len().saturating_sub(stripped.len());
    Ok(format!(
        "stripped {:?}: {} -> {} ({} bytes removed) -> {}",
        fmt_kind,
        fmt::human_size_si(data.len() as i64),
        fmt::human_size_si(stripped.len() as i64),
        saved,
        output.display()
    ))
}

fn cmd_wav_join(out: &Path, inputs: &[PathBuf], gap_ms: i32) -> Result<String, String> {
    let refs: Vec<&Path> = inputs.iter().map(PathBuf::as_path).collect();
    let info = WavJoin::join(&refs, out, gap_ms, None).map_err(|e| e.to_string())?;
    Ok(format!(
        "joined {} WAV file(s) -> {} ({} Hz, {} ch, {} bit, {}, {} bytes data)",
        inputs.len(),
        out.display(),
        info.format.sample_rate,
        info.format.channels,
        info.format.bits_per_sample,
        fmt::duration_clock_ms(info.duration_ms()),
        info.data_size,
    ))
}

#[cfg(test)]
mod tests {
    use super::*;
    use gulp_media::audio_tools::WavFormat;
    use std::sync::atomic::{AtomicU64, Ordering};

    struct TempDir(PathBuf);

    impl TempDir {
        fn new(tag: &str) -> Self {
            static COUNTER: AtomicU64 = AtomicU64::new(0);
            let id = COUNTER.fetch_add(1, Ordering::Relaxed);
            let dir = std::env::temp_dir()
                .join(format!("gulp-cli-test-{tag}-{}-{id}", std::process::id()));
            fs::create_dir_all(&dir).unwrap();
            Self(dir)
        }

        fn path(&self, name: &str) -> PathBuf {
            self.0.join(name)
        }
    }

    impl Drop for TempDir {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    fn run_args(args: &[&str]) -> Result<String, String> {
        let cli = Cli::try_parse_from(args).map_err(|e| e.to_string())?;
        run(cli)
    }

    #[test]
    fn version_subcommand() {
        let out = run_args(&["gulp", "version"]).unwrap();
        assert!(out.contains("7 domain crates"));
        assert!(out.contains("44 offline tools"));
    }

    #[test]
    fn sanitize_subcommand() {
        let out = run_args(&["gulp", "sanitize", "  Mon:Fichier?.mp4  "]).unwrap();
        assert_eq!(out, "Mon_Fichier_.mp4");

        let with_ext = run_args(&["gulp", "sanitize", "photo.heic", "--ext", "jpg"]).unwrap();
        assert_eq!(with_ext, "photo.jpg");
    }

    #[test]
    fn sniff_subcommand_text_and_json() {
        let tmp = TempDir::new("sniff");
        let p = tmp.path("hello.txt");
        fs::write(&p, "hello gulp\n").unwrap();

        let text = run_args(&["gulp", "sniff", p.to_str().unwrap()]).unwrap();
        assert!(text.contains("text/plain"));
        assert!(text.contains("sha256:"));

        let json = run_args(&["gulp", "sniff", p.to_str().unwrap(), "--json"]).unwrap();
        let v: serde_json::Value = serde_json::from_str(&json).unwrap();
        assert_eq!(v["mime"], "text/plain");
        assert_eq!(v["looks_like_text"], true);
        assert_eq!(v["sha256"].as_str().unwrap().len(), 64);
    }

    #[test]
    fn password_subcommands() {
        let rand_out = run_args(&["gulp", "password", "random", "--length", "24"]).unwrap();
        let pw = rand_out.lines().next().unwrap();
        assert_eq!(pw.chars().count(), 24);

        let phrase_out = run_args(&[
            "gulp",
            "password",
            "passphrase",
            "--words",
            "4",
            "--separator",
            "dot",
            "--no-number",
        ])
        .unwrap();
        let phrase = phrase_out.lines().next().unwrap();
        assert_eq!(phrase.split('.').count(), 4);

        let pin_out = run_args(&["gulp", "password", "pin", "--length", "6"]).unwrap();
        let pin = pin_out.split_whitespace().next().unwrap();
        assert_eq!(pin.len(), 6);
        assert!(pin.chars().all(|c| c.is_ascii_digit()));

        let check_out = run_args(&["gulp", "password", "check", "password"]).unwrap();
        assert!(check_out.contains("common:     true"));
    }

    #[test]
    fn zip_check_flags_zipslip_entry() {
        let tmp = TempDir::new("zip");
        let zpath = tmp.path("evil.zip");
        // Build a minimal valid ZIP with one safe entry and one ZipSlip entry.
        let mut buf = Vec::new();
        let mut central = Vec::new();
        let names = ["safe/readme.txt", "../escape.sh"];
        for name in names {
            let offset = buf.len() as u32;
            let nb = name.as_bytes();
            buf.extend_from_slice(&0x0403_4b50u32.to_le_bytes());
            buf.extend_from_slice(&20u16.to_le_bytes());
            buf.extend_from_slice(&0u16.to_le_bytes());
            buf.extend_from_slice(&0u16.to_le_bytes());
            buf.extend_from_slice(&0u16.to_le_bytes());
            buf.extend_from_slice(&0u16.to_le_bytes());
            buf.extend_from_slice(&0u32.to_le_bytes());
            buf.extend_from_slice(&0u32.to_le_bytes());
            buf.extend_from_slice(&0u32.to_le_bytes());
            buf.extend_from_slice(&(nb.len() as u16).to_le_bytes());
            buf.extend_from_slice(&0u16.to_le_bytes());
            buf.extend_from_slice(nb);

            central.extend_from_slice(&0x0201_4b50u32.to_le_bytes());
            central.extend_from_slice(&20u16.to_le_bytes());
            central.extend_from_slice(&20u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&(nb.len() as u16).to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&offset.to_le_bytes());
            central.extend_from_slice(nb);
        }
        let cd_offset = buf.len() as u32;
        let cd_size = central.len() as u32;
        buf.extend_from_slice(&central);
        buf.extend_from_slice(&0x0605_4b50u32.to_le_bytes());
        buf.extend_from_slice(&0u16.to_le_bytes());
        buf.extend_from_slice(&0u16.to_le_bytes());
        buf.extend_from_slice(&(names.len() as u16).to_le_bytes());
        buf.extend_from_slice(&(names.len() as u16).to_le_bytes());
        buf.extend_from_slice(&cd_size.to_le_bytes());
        buf.extend_from_slice(&cd_offset.to_le_bytes());
        buf.extend_from_slice(&0u16.to_le_bytes());
        fs::write(&zpath, buf).unwrap();

        let out = run_args(&["gulp", "zip-check", zpath.to_str().unwrap()]).unwrap();
        assert!(out.contains("entries:    2"));
        assert!(out.contains("suspicious: 1"));
        assert!(out.contains("[WARN] ../escape.sh"));
    }

    #[test]
    fn text_stats_md2html_and_csv_json_roundtrip() {
        let stats = run_args(&["gulp", "text-stats", "Bonjour le monde !"]).unwrap();
        assert!(stats.contains("words:                3"));

        let tmp = TempDir::new("text");
        let md_path = tmp.path("doc.md");
        fs::write(&md_path, "# Titre\n\nUn **texte**.").unwrap();
        let html = run_args(&["gulp", "md2html", md_path.to_str().unwrap()]).unwrap();
        assert!(html.contains("<h1>Titre</h1>"));
        assert!(html.contains("<strong>texte</strong>"));

        let csv_path = tmp.path("data.csv");
        let json_path = tmp.path("data.json");
        fs::write(&csv_path, "name,age\nAlice,30\nBob,25\n").unwrap();
        let msg = run_args(&[
            "gulp",
            "csv2json",
            csv_path.to_str().unwrap(),
            "--out",
            json_path.to_str().unwrap(),
        ])
        .unwrap();
        assert!(msg.contains("wrote"));
        let back = run_args(&["gulp", "json2csv", json_path.to_str().unwrap()]).unwrap();
        assert!(back.contains("Alice"));
        assert!(back.contains("Bob"));
    }

    #[test]
    fn whatsapp_subcommand() {
        let tmp = TempDir::new("wa");
        let chat = tmp.path("chat.txt");
        fs::write(
            &chat,
            "12/04/2026 à 10:00 - Alice: Salut Bob !\n\
             12/04/2026 à 10:01 - Bob: Coucou Alice !\n\
             12/04/2026 à 10:02 - Alice: On mange ensemble ?\n",
        )
        .unwrap();
        let out = run_args(&["gulp", "whatsapp", chat.to_str().unwrap()]).unwrap();
        assert!(out.contains("messages:     3"));
        assert!(out.contains("participants: 2"));
        assert!(out.contains("Alice"));
    }

    #[test]
    fn bill_units_and_qr_subcommands() {
        let bill_out = run_args(&["gulp", "bill", "60", "3", "--tip", "10"]).unwrap();
        assert!(bill_out.contains("22,00 €"));

        let unit_out = run_args(&["gulp", "units", "100 cm en m"]).unwrap();
        assert!(unit_out.contains('1'));
        assert!(unit_out.contains('m'));

        let qr_out = run_args(&["gulp", "qr", "https://example.com", "--ascii"]).unwrap();
        assert!(qr_out.contains("example.com"), "{qr_out}");
        assert!(qr_out.contains("##"));

        let qr_parse = run_args(&["gulp", "qr", "tel:+33612345678", "--parse-only"]).unwrap();
        assert!(qr_parse.contains("+33612345678"));
    }

    #[test]
    fn wipe_meta_and_wav_join_subcommands() {
        let tmp = TempDir::new("media");

        // Minimal JPEG with an APP1 EXIF segment to strip.
        let mut jpeg = Vec::new();
        jpeg.extend_from_slice(&[0xFF, 0xD8]); // SOI
        jpeg.extend_from_slice(&[0xFF, 0xE1, 0x00, 0x08, b'E', b'x', b'i', b'f', 0, 0]); // APP1
        jpeg.extend_from_slice(&[0xFF, 0xDA, 0x00, 0x04, 0x00, 0x00, 0x12, 0x34]); // SOS + entropy
        jpeg.extend_from_slice(&[0xFF, 0xD9]); // EOI
        let in_jpg = tmp.path("in.jpg");
        let out_jpg = tmp.path("out.jpg");
        fs::write(&in_jpg, &jpeg).unwrap();
        let wipe_out = run_args(&[
            "gulp",
            "wipe-meta",
            in_jpg.to_str().unwrap(),
            out_jpg.to_str().unwrap(),
        ])
        .unwrap();
        assert!(wipe_out.contains("10 bytes removed"));
        assert_eq!(fs::read(&out_jpg).unwrap().len(), jpeg.len() - 10);

        // Two small 16-bit mono WAV files joined with a 10 ms gap.
        let fmt = WavFormat::new(1, 1, 8_000, 16);
        let samples = vec![0x10u8, 0x00, 0x20, 0x00];
        let mut wav = WavJoin::header(&fmt, samples.len() as i64).unwrap();
        wav.extend_from_slice(&samples);
        let w1 = tmp.path("a.wav");
        let w2 = tmp.path("b.wav");
        let wout = tmp.path("joined.wav");
        fs::write(&w1, &wav).unwrap();
        fs::write(&w2, &wav).unwrap();
        let join_out = run_args(&[
            "gulp",
            "wav-join",
            wout.to_str().unwrap(),
            w1.to_str().unwrap(),
            w2.to_str().unwrap(),
            "--gap-ms",
            "10",
        ])
        .unwrap();
        assert!(join_out.contains("joined 2 WAV file(s)"));
        assert!(wout.is_file());
    }
}
