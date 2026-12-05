//! DOCX, ODT, and EPUB text extraction with strict ZIP-bomb decompression caps
//! mirroring `core/readaloud/DocumentText.kt`.

use std::collections::{HashMap, HashSet};
use std::fs::File;
use std::io::Read;
use std::path::Path;
use std::sync::OnceLock;

use regex::Regex;
use zip::ZipArchive;

use crate::speech_text;

/// Largest single uncompressed XML entry accepted (24 MiB).
pub const ENTRY_MAX: u64 = 24 * 1024 * 1024;

/// Largest cumulative uncompressed text accepted across an EPUB book (96 MiB).
pub const TOTAL_MAX: u64 = 96 * 1024 * 1024;

/// User-facing French error when a document cannot be extracted as text.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
#[error("{0}")]
pub struct DocumentTextError(pub String);

fn re_unindent() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r">[ \t]*[\r\n]\s*<").expect("valid unindent regex"))
}

fn re_tag() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"<[^>]*>").expect("valid tag regex"))
}

fn unindent(xml: &str) -> String {
    re_unindent().replace_all(xml, "><").into_owned()
}

fn open_zip(path: &Path) -> Result<ZipArchive<File>, DocumentTextError> {
    let file = File::open(path)
        .map_err(|e| DocumentTextError(format!("Impossible d'ouvrir ce document : {e}")))?;
    ZipArchive::new(file)
        .map_err(|_| DocumentTextError("Ce document n'est pas une archive valide.".to_string()))
}

fn read_zip_entry(
    archive: &mut ZipArchive<File>,
    name: &str,
) -> Result<Option<String>, DocumentTextError> {
    let mut entry = match archive.by_name(name) {
        Ok(e) => e,
        Err(zip::result::ZipError::FileNotFound) => return Ok(None),
        Err(e) => return Err(DocumentTextError(format!("Archive illisible : {e}"))),
    };
    if entry.is_dir() {
        return Ok(None);
    }
    if entry.size() > ENTRY_MAX {
        return Err(DocumentTextError(
            "Ce document est trop gros pour être lu.".to_string(),
        ));
    }
    let mut out = Vec::new();
    let mut buf = [0u8; 64 * 1024];
    let mut total = 0u64;
    loop {
        let n = entry
            .read(&mut buf)
            .map_err(|e| DocumentTextError(format!("Erreur de lecture : {e}")))?;
        if n == 0 {
            break;
        }
        total += n as u64;
        if total > ENTRY_MAX {
            return Err(DocumentTextError(
                "Ce document est trop gros pour être lu.".to_string(),
            ));
        }
        out.extend_from_slice(&buf[..n]);
    }
    Ok(Some(speech_text::decode(&out)))
}

/// Extracts paragraphs from a Word `.docx` file (dropping field codes and deleted text).
pub fn docx(path: &Path) -> Result<String, DocumentTextError> {
    static RE_INSTR: OnceLock<Regex> = OnceLock::new();
    static RE_DEL: OnceLock<Regex> = OnceLock::new();
    static RE_TAB: OnceLock<Regex> = OnceLock::new();
    static RE_BR: OnceLock<Regex> = OnceLock::new();

    let mut archive = open_zip(path)?;
    let xml = read_zip_entry(&mut archive, "word/document.xml")?
        .ok_or_else(|| DocumentTextError("Ce fichier Word est vide ou abîmé.".to_string()))?;
    let s = unindent(&xml);
    let s = RE_INSTR
        .get_or_init(|| Regex::new(r"(?s)<w:instrText\b[^>]*>.*?</w:instrText>").unwrap())
        .replace_all(&s, "");
    let s = RE_DEL
        .get_or_init(|| Regex::new(r"(?s)<w:delText\b[^>]*>.*?</w:delText>").unwrap())
        .replace_all(&s, "");
    let s = RE_TAB
        .get_or_init(|| Regex::new(r"<w:tab\s*/>").unwrap())
        .replace_all(&s, " ");
    let s = RE_BR
        .get_or_init(|| Regex::new(r"<w:(?:br|cr)\b[^>]*/>").unwrap())
        .replace_all(&s, "\n");
    let s = s.replace("</w:p>", "\n");
    let s = re_tag().replace_all(&s, "");
    Ok(speech_text::entities(&s))
}

/// Extracts paragraphs and headings from an OpenDocument `.odt` file (dropping annotations).
pub fn odt(path: &Path) -> Result<String, DocumentTextError> {
    static RE_ANNOT: OnceLock<Regex> = OnceLock::new();
    static RE_SPACE: OnceLock<Regex> = OnceLock::new();
    static RE_TAB: OnceLock<Regex> = OnceLock::new();
    static RE_LB: OnceLock<Regex> = OnceLock::new();
    static RE_END_PH: OnceLock<Regex> = OnceLock::new();

    let mut archive = open_zip(path)?;
    let xml = read_zip_entry(&mut archive, "content.xml")?
        .ok_or_else(|| DocumentTextError("Ce document est vide ou abîmé.".to_string()))?;
    let s = unindent(&xml);
    let s = RE_ANNOT
        .get_or_init(|| Regex::new(r"(?s)<office:annotation\b.*?</office:annotation>").unwrap())
        .replace_all(&s, "");
    let s = RE_SPACE
        .get_or_init(|| Regex::new(r"<text:s\b[^>]*/>").unwrap())
        .replace_all(&s, " ");
    let s = RE_TAB
        .get_or_init(|| Regex::new(r"<text:tab\b[^>]*/>").unwrap())
        .replace_all(&s, " ");
    let s = RE_LB
        .get_or_init(|| Regex::new(r"<text:line-break\b[^>]*/>").unwrap())
        .replace_all(&s, "\n");
    let s = RE_END_PH
        .get_or_init(|| Regex::new(r"</text:(?:p|h)>").unwrap())
        .replace_all(&s, "\n");
    let s = re_tag().replace_all(&s, "");
    Ok(speech_text::entities(&s))
}

/// Extracts chapters from an `.epub` book in OPF spine order (or sorted HTML fallback).
pub fn epub(path: &Path) -> Result<String, DocumentTextError> {
    let mut archive = open_zip(path)?;
    let mut total = 0u64;

    let mut read_capped =
        |archive: &mut ZipArchive<File>, name: &str| -> Result<Option<String>, DocumentTextError> {
            let Some(content) = read_zip_entry(archive, name)? else {
                return Ok(None);
            };
            total += content.encode_utf16().count() as u64;
            if total > TOTAL_MAX {
                return Err(DocumentTextError(
                    "Ce livre est trop gros pour être lu.".to_string(),
                ));
            }
            Ok(Some(content))
        };

    let mut pages = epub_spine(&mut archive, &mut read_capped)?;
    if pages.is_empty() {
        let mut fallback: Vec<String> = archive
            .file_names()
            .flatten()
            .filter(|name| {
                let lower = name.to_ascii_lowercase();
                lower.ends_with(".xhtml") || lower.ends_with(".html") || lower.ends_with(".htm")
            })
            .map(|name| name.into_owned())
            .collect();
        fallback.sort();
        pages = fallback;
    }
    if pages.is_empty() {
        return Err(DocumentTextError(
            "Ce livre ne contient aucune page lisible.".to_string(),
        ));
    }

    let mut chapters = Vec::new();
    for page in pages {
        if let Some(html) = read_capped(&mut archive, &page)? {
            chapters.push(speech_text::from_html(&html));
        }
    }
    Ok(chapters.join("\n\n"))
}

fn epub_spine<F>(
    archive: &mut ZipArchive<File>,
    read: &mut F,
) -> Result<Vec<String>, DocumentTextError>
where
    F: FnMut(&mut ZipArchive<File>, &str) -> Result<Option<String>, DocumentTextError>,
{
    static RE_FULL_PATH: OnceLock<Regex> = OnceLock::new();
    static RE_ITEM: OnceLock<Regex> = OnceLock::new();
    static RE_ITEMREF: OnceLock<Regex> = OnceLock::new();

    let Some(container) = read(archive, "META-INF/container.xml")? else {
        return Ok(Vec::new());
    };
    let Some(opf_path) = RE_FULL_PATH
        .get_or_init(|| Regex::new(r#"full-path\s*=\s*"([^"]+)""#).unwrap())
        .captures(&container)
        .and_then(|c| c.get(1))
        .map(|m| m.as_str().to_string())
    else {
        return Ok(Vec::new());
    };
    let Some(opf) = read(archive, &opf_path)? else {
        return Ok(Vec::new());
    };
    let base = match opf_path.rfind('/') {
        Some(idx) => format!("{}/", &opf_path[..idx]),
        None => String::new(),
    };

    let mut manifest = HashMap::new();
    for m in RE_ITEM
        .get_or_init(|| Regex::new(r"<(?:\w+:)?item\b[^>]*>").unwrap())
        .find_iter(&opf)
    {
        let tag = m.as_str();
        let Some(id) = xml_attr(tag, "id") else {
            continue;
        };
        let Some(href) = xml_attr(tag, "href") else {
            continue;
        };
        let media_type = xml_attr(tag, "media-type").unwrap_or_default();
        if media_type.contains("html") {
            manifest.insert(id, href);
        }
    }

    let mut seen = HashSet::new();
    let mut out = Vec::new();
    for m in RE_ITEMREF
        .get_or_init(|| Regex::new(r"<(?:\w+:)?itemref\b[^>]*>").unwrap())
        .find_iter(&opf)
    {
        let tag = m.as_str();
        let Some(idref) = xml_attr(tag, "idref") else {
            continue;
        };
        if xml_attr(tag, "linear").as_deref() == Some("no") {
            continue;
        }
        if let Some(href) = manifest.get(&idref) {
            let resolved = resolve_zip_href(&base, href);
            if seen.insert(resolved.clone()) {
                out.push(resolved);
            }
        }
    }
    Ok(out)
}

fn xml_attr(tag: &str, name: &str) -> Option<String> {
    let double_pat = format!(r#"(?:^|\s){name}\s*=\s*"([^"]*)""#);
    if let Ok(re) = Regex::new(&double_pat) {
        if let Some(m) = re.captures(tag).and_then(|c| c.get(1)) {
            return Some(m.as_str().to_string());
        }
    }
    let single_pat = format!(r"(?:^|\s){name}\s*=\s*'([^']*)'");
    if let Ok(re) = Regex::new(&single_pat) {
        if let Some(m) = re.captures(tag).and_then(|c| c.get(1)) {
            return Some(m.as_str().to_string());
        }
    }
    None
}

fn percent_decode(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let (Some(h), Some(l)) = (hex_val(bytes[i + 1]), hex_val(bytes[i + 2])) {
                out.push((h << 4) | l);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn hex_val(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}

/// Resolves an OPF `href` (URL-encoded, with optional `#fragment` or `../`) relative to `base` inside a ZIP.
pub fn resolve_zip_href(base: &str, href: &str) -> String {
    let before_frag = href.split('#').next().unwrap_or("");
    let clean = percent_decode(before_frag);
    let combined = format!("{base}{clean}");
    let mut parts: Vec<&str> = Vec::new();
    for p in combined.split('/') {
        match p {
            "" | "." => {}
            ".." => {
                parts.pop();
            }
            other => parts.push(other),
        }
    }
    parts.join("/")
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use std::sync::atomic::{AtomicU64, Ordering};
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    static SEQ: AtomicU64 = AtomicU64::new(0);

    fn make_zip(entries: &[(&str, &str)]) -> std::path::PathBuf {
        let id = SEQ.fetch_add(1, Ordering::Relaxed);
        let path =
            std::env::temp_dir().join(format!("gulp-text-doctest-{}-{id}.zip", std::process::id()));
        let file = File::create(&path).unwrap();
        let mut writer = ZipWriter::new(file);
        let opts = SimpleFileOptions::default();
        for &(name, body) in entries {
            writer.start_file(name, opts).unwrap();
            writer.write_all(body.as_bytes()).unwrap();
        }
        writer.finish().unwrap();
        path
    }

    #[test]
    fn word_paragraphs_without_field_codes() {
        let xml = r#"<w:document><w:body>
            <w:p><w:r><w:t>Bonjour</w:t></w:r><w:r><w:tab/><w:t xml:space="preserve">l&apos;équipe</w:t></w:r></w:p>
            <w:p><w:r><w:instrText>HYPERLINK "https://x"</w:instrText></w:r><w:r><w:t>Lien</w:t></w:r><w:r><w:delText>effacé</w:delText></w:r></w:p>
            </w:body></w:document>"#;
        let path = make_zip(&[("word/document.xml", xml)]);
        let text = speech_text::normalize(&docx(&path).unwrap(), speech_text::MAX_CHARS);
        let _ = std::fs::remove_file(&path);
        assert_eq!("Bonjour l'équipe\nLien", text);
    }

    #[test]
    fn open_document_paragraphs() {
        let xml = r#"<office:document-content><office:body><office:text>
            <text:h>Titre</text:h><text:p>Un<text:s/>deux<office:annotation><text:p>note</text:p></office:annotation></text:p>
            </office:text></office:body></office:document-content>"#;
        let path = make_zip(&[("content.xml", xml)]);
        let text = speech_text::normalize(&odt(&path).unwrap(), speech_text::MAX_CHARS);
        let _ = std::fs::remove_file(&path);
        assert_eq!("Titre\nUn deux", text);
    }

    #[test]
    fn epub_follows_spine_and_fallback_and_href_resolution() {
        let book = make_zip(&[
            (
                "META-INF/container.xml",
                r#"<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"#,
            ),
            (
                "OEBPS/content.opf",
                r#"<package><manifest>
                <item id="c2" href="Text/ch%202.xhtml" media-type="application/xhtml+xml"/>
                <item id="c1" href="Text/ch1.xhtml" media-type="application/xhtml+xml"/>
                <item id="css" href="style.css" media-type="text/css"/>
                <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml"/>
                </manifest><spine><itemref idref="c1"/><itemref idref="nav" linear="no"/><itemref idref="c2"/></spine></package>"#,
            ),
            (
                "OEBPS/Text/ch1.xhtml",
                "<html><body><h1>Chapitre 1</h1><p>Il était une fois.</p></body></html>",
            ),
            (
                "OEBPS/Text/ch 2.xhtml",
                "<html><body><h1>Chapitre 2</h1><p>Fin.</p></body></html>",
            ),
            ("OEBPS/nav.xhtml", "<html><body>Sommaire</body></html>"),
        ]);
        let text = speech_text::normalize(&epub(&book).unwrap(), speech_text::MAX_CHARS);
        let _ = std::fs::remove_file(&book);
        assert_eq!("Chapitre 1\nIl était une fois.\n\nChapitre 2\nFin.", text);

        let no_spine = make_zip(&[("b.html", "<p>Deux</p>"), ("a.xhtml", "<p>Un</p>")]);
        let text2 = speech_text::normalize(&epub(&no_spine).unwrap(), speech_text::MAX_CHARS);
        let _ = std::fs::remove_file(&no_spine);
        assert_eq!("Un\n\nDeux", text2);

        assert_eq!(
            "OEBPS/Text/a.xhtml",
            resolve_zip_href("OEBPS/", "Text/a.xhtml#p3")
        );
        assert_eq!(
            "Text/a.xhtml",
            resolve_zip_href("OEBPS/", "../Text/a.xhtml")
        );
        assert_eq!("a.xhtml", resolve_zip_href("", "../../a.xhtml"));
        assert_eq!("OEBPS/a+b.xhtml", resolve_zip_href("OEBPS/", "a+b.xhtml"));
    }

    #[test]
    fn refuses_missing_parts() {
        let bad_docx = make_zip(&[("other.xml", "<x/>")]);
        let err = docx(&bad_docx).unwrap_err();
        let _ = std::fs::remove_file(&bad_docx);
        assert!(err.0.contains("Word"));

        let bad_epub = make_zip(&[("cover.jpg", "x")]);
        let err = epub(&bad_epub).unwrap_err();
        let _ = std::fs::remove_file(&bad_epub);
        assert!(err.0.contains("aucune page"));
    }
}
