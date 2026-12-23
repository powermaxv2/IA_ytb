//! Safe Markdown -> standalone HTML rendering and Markdown preview AST blocks
//! mirroring `core/convert/Documents.kt` (`MarkdownHtml`) and `core/preview/Documents.kt` (`MarkdownBlocks`).

use pulldown_cmark::{CodeBlockKind, Event, HeadingLevel, Parser, Tag, TagEnd};
use serde::{Deserialize, Serialize};

use crate::csv_json::{nesting, DocumentError};

/// Maximum number of preview blocks produced by [`parse_markdown_blocks`].
pub const MAX_BLOCKS: usize = 20_000;

const CSS: &str = "\
:root { color-scheme: light dark; }
body { margin: 0; font: 17px/1.6 system-ui, -apple-system, \"Segoe UI\", Roboto, sans-serif; color: #2a0f0a; background: #fbf1e7; }
main { max-width: 46em; margin: 0 auto; padding: 2em 1.2em 4em; }
h1, h2, h3 { line-height: 1.25; margin: 1.6em 0 .5em; }
h1 { font-size: 2em; margin-top: .4em; }
a { color: #e2401f; }
code, pre { font: 0.9em/1.5 ui-monospace, \"JetBrains Mono\", Menlo, Consolas, monospace; background: rgba(42,15,10,.07); border-radius: 6px; }
code { padding: .1em .35em; }
pre { padding: 1em; overflow-x: auto; }
pre code { background: none; padding: 0; }
blockquote { margin: 1em 0; padding: .2em 1em; border-left: 4px solid #ff8a1f; color: #7a6058; }
img { max-width: 100%; height: auto; }
hr { border: 0; border-top: 1px solid rgba(42,15,10,.2); margin: 2em 0; }
@media (prefers-color-scheme: dark) {
  body { color: #fff4ea; background: #120a08; }
  a { color: #ff8a1f; }
  code, pre { background: rgba(255,227,214,.08); }
  blockquote { color: rgba(255,227,214,.64); }
  hr { border-top-color: rgba(255,227,214,.2); }
}
";

fn escape_html(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for c in text.chars() {
        match c {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            other => out.push(other),
        }
    }
    out
}

/// Sanitizes link/image URLs matching CommonMark's `DefaultUrlSanitizer` (allows `http`,
/// `https`, `mailto`, and relative URLs; neutralizes `javascript:`, `vbscript:`, etc.).
fn sanitize_url(url: &str) -> String {
    let trimmed = url.trim();
    // Look for a scheme before any '/', '?', or '#'.
    let mut colon_idx = None;
    for (idx, b) in trimmed.bytes().enumerate() {
        if b == b':' {
            colon_idx = Some(idx);
            break;
        }
        if matches!(b, b'/' | b'?' | b'#') {
            break;
        }
    }
    if let Some(colon) = colon_idx {
        let scheme: String = trimmed[..colon]
            .chars()
            .filter(|c| !c.is_control() && !c.is_whitespace())
            .collect::<String>()
            .to_ascii_lowercase();
        if !matches!(scheme.as_str(), "http" | "https" | "mailto") {
            return String::new();
        }
    }
    trimmed.to_string()
}

fn heading_num(level: HeadingLevel) -> u8 {
    match level {
        HeadingLevel::H1 => 1,
        HeadingLevel::H2 => 2,
        HeadingLevel::H3 => 3,
        HeadingLevel::H4 => 4,
        HeadingLevel::H5 => 5,
        HeadingLevel::H6 => 6,
    }
}

/// Renders `markdown` to a standalone, XSS-hardened HTML page with strict CSP.
///
/// Raw HTML is escaped as literal text, dangerous URL schemes (`javascript:`, …) are stripped,
/// and inputs deeper than [`nesting::MAX_DEPTH`] are refused.
pub fn render_markdown_html(markdown: &str, title: &str) -> Result<String, DocumentError> {
    if nesting::markdown_depth(markdown) > nesting::MAX_DEPTH {
        return Err(DocumentError(nesting::MESSAGE.to_string()));
    }

    let mut body = String::new();
    let mut in_image = false;
    let mut image_alt = String::new();
    let mut image_dest = String::new();
    let mut image_title = String::new();

    for event in Parser::new(markdown) {
        if in_image {
            match event {
                Event::Text(t) | Event::Code(t) => image_alt.push_str(&t),
                Event::SoftBreak | Event::HardBreak => image_alt.push(' '),
                Event::End(TagEnd::Image) => {
                    let safe_src = escape_html(&sanitize_url(&image_dest));
                    let safe_alt = escape_html(&image_alt);
                    body.push_str("<img src=\"");
                    body.push_str(&safe_src);
                    body.push_str("\" alt=\"");
                    body.push_str(&safe_alt);
                    body.push('"');
                    if !image_title.is_empty() {
                        body.push_str(" title=\"");
                        body.push_str(&escape_html(&image_title));
                        body.push('"');
                    }
                    body.push_str(" />");
                    in_image = false;
                    image_alt.clear();
                    image_dest.clear();
                    image_title.clear();
                }
                _ => {}
            }
            continue;
        }

        match event {
            Event::Start(tag) => match tag {
                Tag::Paragraph => body.push_str("<p>"),
                Tag::Heading { level, .. } => {
                    body.push_str(&format!("<h{}>", heading_num(level)));
                }
                Tag::BlockQuote(_) => body.push_str("<blockquote>\n"),
                Tag::CodeBlock(kind) => {
                    body.push_str("<pre><code");
                    if let CodeBlockKind::Fenced(info) = kind {
                        let lang = info.split_whitespace().next().unwrap_or("");
                        if !lang.is_empty() {
                            body.push_str(" class=\"language-");
                            body.push_str(&escape_html(lang));
                            body.push('"');
                        }
                    }
                    body.push('>');
                }
                Tag::List(Some(start)) => {
                    if start == 1 {
                        body.push_str("<ol>\n");
                    } else {
                        body.push_str(&format!("<ol start=\"{start}\">\n"));
                    }
                }
                Tag::List(None) => body.push_str("<ul>\n"),
                Tag::Item => body.push_str("<li>"),
                Tag::Emphasis => body.push_str("<em>"),
                Tag::Strong => body.push_str("<strong>"),
                Tag::Link {
                    dest_url, title, ..
                } => {
                    let safe_href = escape_html(&sanitize_url(&dest_url));
                    body.push_str("<a href=\"");
                    body.push_str(&safe_href);
                    body.push('"');
                    if !title.is_empty() {
                        body.push_str(" title=\"");
                        body.push_str(&escape_html(&title));
                        body.push('"');
                    }
                    body.push('>');
                }
                Tag::Image {
                    dest_url, title, ..
                } => {
                    in_image = true;
                    image_alt.clear();
                    image_dest = dest_url.into_string();
                    image_title = title.into_string();
                }
                _ => {}
            },
            Event::End(end) => match end {
                TagEnd::Paragraph => body.push_str("</p>\n"),
                TagEnd::Heading(level) => {
                    body.push_str(&format!("</h{}>\n", heading_num(level)));
                }
                TagEnd::BlockQuote(_) => body.push_str("</blockquote>\n"),
                TagEnd::CodeBlock => body.push_str("</code></pre>\n"),
                TagEnd::List(true) => body.push_str("</ol>\n"),
                TagEnd::List(false) => body.push_str("</ul>\n"),
                TagEnd::Item => body.push_str("</li>\n"),
                TagEnd::Emphasis => body.push_str("</em>"),
                TagEnd::Strong => body.push_str("</strong>"),
                TagEnd::Link => body.push_str("</a>"),
                _ => {}
            },
            Event::Text(text) => body.push_str(&escape_html(&text)),
            Event::Code(code) => {
                body.push_str("<code>");
                body.push_str(&escape_html(&code));
                body.push_str("</code>");
            }
            Event::Html(html) | Event::InlineHtml(html) => {
                // Raw HTML is rendered as escaped text, never active markup.
                body.push_str(&escape_html(&html));
            }
            Event::SoftBreak => body.push('\n'),
            Event::HardBreak => body.push_str("<br />\n"),
            Event::Rule => body.push_str("<hr />\n"),
            _ => {}
        }
    }

    let mut page = String::with_capacity(body.len() + CSS.len() + 256);
    page.push_str("<!DOCTYPE html>\n<html lang=\"fr\">\n<head>\n");
    page.push_str("<meta charset=\"utf-8\">\n");
    page.push_str("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n");
    page.push_str("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src data:; style-src 'unsafe-inline'\">\n");
    page.push_str("<title>");
    page.push_str(&escape_html(title));
    page.push_str("</title>\n<style>\n");
    page.push_str(CSS);
    page.push_str("</style>\n</head>\n<body>\n<main>\n");
    page.push_str(&body);
    page.push_str("</main>\n</body>\n</html>\n");
    Ok(page)
}

// MARK: - Markdown Preview Blocks (Aperçu)

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum MdBlockKind {
    Heading,
    Paragraph,
    Code,
    Rule,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum MdStyle {
    Bold,
    Italic,
    Code,
    Link,
    Url,
}

/// Styled span within an [`MdBlock`]'s `text` (UTF-16 code-unit offsets matching Kotlin `String`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MdSpan {
    pub start: usize,
    pub end: usize,
    pub style: MdStyle,
}

/// One laid-out Markdown block for Aperçu.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MdBlock {
    pub kind: MdBlockKind,
    pub text: String,
    pub spans: Vec<MdSpan>,
    pub level: u8,
    pub quote: u32,
    pub indent: u32,
    pub bullet: Option<String>,
}

/// Returned when Markdown exceeds [`nesting::MAX_DEPTH`].
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
#[error("{}", nesting::MESSAGE)]
pub struct TooDeep;

enum ActiveInline {
    Strong(usize),
    Emphasis(usize),
    Link {
        start_utf16: usize,
        start_byte: usize,
        dest: String,
    },
    Image(usize),
}

struct BlockBuilder {
    kind: MdBlockKind,
    level: u8,
    quote: u32,
    indent: u32,
    bullet: Option<String>,
    text: String,
    utf16_len: usize,
    spans: Vec<MdSpan>,
    inline_stack: Vec<ActiveInline>,
}

impl BlockBuilder {
    fn new(kind: MdBlockKind, level: u8, quote: u32, indent: u32, bullet: Option<String>) -> Self {
        Self {
            kind,
            level,
            quote,
            indent,
            bullet,
            text: String::new(),
            utf16_len: 0,
            spans: Vec::new(),
            inline_stack: Vec::new(),
        }
    }

    fn push_str(&mut self, s: &str) {
        self.text.push_str(s);
        self.utf16_len += s.encode_utf16().count();
    }

    fn finish(self) -> MdBlock {
        let text = if self.kind == MdBlockKind::Code {
            self.text.trim_end_matches('\n').to_string()
        } else {
            self.text
        };
        MdBlock {
            kind: self.kind,
            text,
            spans: self.spans,
            level: self.level,
            quote: self.quote,
            indent: self.indent,
            bullet: self.bullet,
        }
    }
}

/// Parses `markdown` into flat [`MdBlock`]s with UTF-16 span offsets (iterative, capped at [`MAX_BLOCKS`]).
pub fn parse_markdown_blocks(markdown: &str) -> Result<Vec<MdBlock>, TooDeep> {
    if nesting::markdown_depth(markdown) > nesting::MAX_DEPTH {
        return Err(TooDeep);
    }

    let mut out: Vec<MdBlock> = Vec::new();
    let mut quote_depth = 0u32;
    let mut list_stack: Vec<Option<u64>> = Vec::new();
    let mut item_bullets: Vec<Option<String>> = Vec::new();
    let mut item_emitted: Vec<bool> = Vec::new();
    let mut current: Option<BlockBuilder> = None;

    let flush = |current: &mut Option<BlockBuilder>,
                 out: &mut Vec<MdBlock>,
                 item_emitted: &mut Vec<bool>| {
        if let Some(b) = current.take() {
            if out.len() < MAX_BLOCKS {
                out.push(b.finish());
            }
            if let Some(flag) = item_emitted.last_mut() {
                *flag = true;
            }
        }
    };

    let take_bullet = |item_bullets: &mut Vec<Option<String>>| -> Option<String> {
        item_bullets.last_mut().and_then(Option::take)
    };

    for event in Parser::new(markdown) {
        if out.len() >= MAX_BLOCKS {
            break;
        }
        match event {
            Event::Start(tag) => match tag {
                Tag::BlockQuote(_) => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    quote_depth += 1;
                }
                Tag::List(start) => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    list_stack.push(start);
                }
                Tag::Item => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    let bullet = match list_stack.last_mut() {
                        Some(Some(num)) => {
                            let label = format!("{num}.");
                            *num += 1;
                            Some(label)
                        }
                        Some(None) => Some("•".to_string()),
                        None => None,
                    };
                    item_bullets.push(bullet);
                    item_emitted.push(false);
                }
                Tag::Heading { level, .. } => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    let _ = take_bullet(&mut item_bullets);
                    current = Some(BlockBuilder::new(
                        MdBlockKind::Heading,
                        heading_num(level),
                        quote_depth,
                        list_stack.len() as u32,
                        None,
                    ));
                }
                Tag::Paragraph => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    let bullet = take_bullet(&mut item_bullets);
                    current = Some(BlockBuilder::new(
                        MdBlockKind::Paragraph,
                        0,
                        quote_depth,
                        list_stack.len() as u32,
                        bullet,
                    ));
                }
                Tag::CodeBlock(_) | Tag::HtmlBlock => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    let _ = take_bullet(&mut item_bullets);
                    current = Some(BlockBuilder::new(
                        MdBlockKind::Code,
                        0,
                        quote_depth,
                        list_stack.len() as u32,
                        None,
                    ));
                }
                Tag::Strong => {
                    let b = current.get_or_insert_with(|| {
                        let bullet = take_bullet(&mut item_bullets);
                        BlockBuilder::new(
                            MdBlockKind::Paragraph,
                            0,
                            quote_depth,
                            list_stack.len() as u32,
                            bullet,
                        )
                    });
                    let start = b.utf16_len;
                    b.inline_stack.push(ActiveInline::Strong(start));
                }
                Tag::Emphasis => {
                    let b = current.get_or_insert_with(|| {
                        let bullet = take_bullet(&mut item_bullets);
                        BlockBuilder::new(
                            MdBlockKind::Paragraph,
                            0,
                            quote_depth,
                            list_stack.len() as u32,
                            bullet,
                        )
                    });
                    let start = b.utf16_len;
                    b.inline_stack.push(ActiveInline::Emphasis(start));
                }
                Tag::Link { dest_url, .. } => {
                    let b = current.get_or_insert_with(|| {
                        let bullet = take_bullet(&mut item_bullets);
                        BlockBuilder::new(
                            MdBlockKind::Paragraph,
                            0,
                            quote_depth,
                            list_stack.len() as u32,
                            bullet,
                        )
                    });
                    let start_utf16 = b.utf16_len;
                    let start_byte = b.text.len();
                    b.inline_stack.push(ActiveInline::Link {
                        start_utf16,
                        start_byte,
                        dest: dest_url.into_string(),
                    });
                }
                Tag::Image { .. } => {
                    let b = current.get_or_insert_with(|| {
                        let bullet = take_bullet(&mut item_bullets);
                        BlockBuilder::new(
                            MdBlockKind::Paragraph,
                            0,
                            quote_depth,
                            list_stack.len() as u32,
                            bullet,
                        )
                    });
                    let start = b.utf16_len;
                    b.push_str("[image : ");
                    b.inline_stack.push(ActiveInline::Image(start));
                }
                _ => {}
            },
            Event::End(end) => match end {
                TagEnd::BlockQuote(_) => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    quote_depth = quote_depth.saturating_sub(1);
                }
                TagEnd::List(_) => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    list_stack.pop();
                }
                TagEnd::Item => {
                    flush(&mut current, &mut out, &mut item_emitted);
                    let emitted = item_emitted.pop().unwrap_or(true);
                    let leftover_bullet = item_bullets.pop().flatten();
                    if !emitted && out.len() < MAX_BLOCKS {
                        out.push(MdBlock {
                            kind: MdBlockKind::Paragraph,
                            text: String::new(),
                            spans: Vec::new(),
                            level: 0,
                            quote: quote_depth,
                            indent: list_stack.len() as u32,
                            bullet: leftover_bullet,
                        });
                    }
                }
                TagEnd::Heading(_) | TagEnd::Paragraph | TagEnd::CodeBlock | TagEnd::HtmlBlock => {
                    flush(&mut current, &mut out, &mut item_emitted);
                }
                TagEnd::Strong => {
                    if let Some(b) = current.as_mut() {
                        if let Some(ActiveInline::Strong(start)) = b.inline_stack.pop() {
                            b.spans.push(MdSpan {
                                start,
                                end: b.utf16_len,
                                style: MdStyle::Bold,
                            });
                        }
                    }
                }
                TagEnd::Emphasis => {
                    if let Some(b) = current.as_mut() {
                        if let Some(ActiveInline::Emphasis(start)) = b.inline_stack.pop() {
                            b.spans.push(MdSpan {
                                start,
                                end: b.utf16_len,
                                style: MdStyle::Italic,
                            });
                        }
                    }
                }
                TagEnd::Link => {
                    if let Some(b) = current.as_mut() {
                        if let Some(ActiveInline::Link {
                            start_utf16,
                            start_byte,
                            dest,
                        }) = b.inline_stack.pop()
                        {
                            let end = b.utf16_len;
                            b.spans.push(MdSpan {
                                start: start_utf16,
                                end,
                                style: MdStyle::Link,
                            });
                            if !dest.is_empty() && dest != b.text[start_byte..] {
                                let url_start = b.utf16_len;
                                b.push_str(" (");
                                b.push_str(&dest);
                                b.push_str(")");
                                b.spans.push(MdSpan {
                                    start: url_start,
                                    end: b.utf16_len,
                                    style: MdStyle::Url,
                                });
                            }
                        }
                    }
                }
                TagEnd::Image => {
                    if let Some(b) = current.as_mut() {
                        if let Some(ActiveInline::Image(start)) = b.inline_stack.pop() {
                            b.push_str("]");
                            b.spans.push(MdSpan {
                                start,
                                end: b.utf16_len,
                                style: MdStyle::Italic,
                            });
                        }
                    }
                }
                _ => {}
            },
            Event::Text(text) => {
                let b = current.get_or_insert_with(|| {
                    let bullet = take_bullet(&mut item_bullets);
                    BlockBuilder::new(
                        MdBlockKind::Paragraph,
                        0,
                        quote_depth,
                        list_stack.len() as u32,
                        bullet,
                    )
                });
                b.push_str(&text);
            }
            Event::Code(code) => {
                let b = current.get_or_insert_with(|| {
                    let bullet = take_bullet(&mut item_bullets);
                    BlockBuilder::new(
                        MdBlockKind::Paragraph,
                        0,
                        quote_depth,
                        list_stack.len() as u32,
                        bullet,
                    )
                });
                let start = b.utf16_len;
                b.push_str(&code);
                b.spans.push(MdSpan {
                    start,
                    end: b.utf16_len,
                    style: MdStyle::Code,
                });
            }
            Event::Html(html) => {
                if let Some(b) = current.as_mut() {
                    b.push_str(&html);
                } else {
                    out.push(MdBlock {
                        kind: MdBlockKind::Code,
                        text: html.trim_end_matches('\n').to_string(),
                        spans: Vec::new(),
                        level: 0,
                        quote: quote_depth,
                        indent: list_stack.len() as u32,
                        bullet: None,
                    });
                }
            }
            Event::InlineHtml(html) => {
                let b = current.get_or_insert_with(|| {
                    let bullet = take_bullet(&mut item_bullets);
                    BlockBuilder::new(
                        MdBlockKind::Paragraph,
                        0,
                        quote_depth,
                        list_stack.len() as u32,
                        bullet,
                    )
                });
                b.push_str(&html);
            }
            Event::SoftBreak => {
                if let Some(b) = current.as_mut() {
                    b.push_str(" ");
                }
            }
            Event::HardBreak => {
                if let Some(b) = current.as_mut() {
                    b.push_str("\n");
                }
            }
            Event::Rule => {
                flush(&mut current, &mut out, &mut item_emitted);
                if out.len() < MAX_BLOCKS {
                    out.push(MdBlock {
                        kind: MdBlockKind::Rule,
                        text: String::new(),
                        spans: Vec::new(),
                        level: 0,
                        quote: quote_depth,
                        indent: list_stack.len() as u32,
                        bullet: None,
                    });
                }
            }
            _ => {}
        }
    }
    flush(&mut current, &mut out, &mut item_emitted);
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn markdown_page_is_standalone_and_safe() {
        let html = render_markdown_html(
            "# Titre\n\nDu **gras**, [un lien](https://example.org) et [piège](javascript:alert(1)).\n\n<script>alert('x')</script>\n",
            "Notes <de> \"cours\"",
        )
        .unwrap();
        assert!(html.starts_with("<!DOCTYPE html>"));
        assert!(html.contains("<meta charset=\"utf-8\">"));
        assert!(html.contains("<title>Notes &lt;de&gt; &quot;cours&quot;</title>"));
        assert!(html.contains("<h1>Titre</h1>"));
        assert!(html.contains("<strong>gras</strong>"));
        assert!(html.contains("href=\"https://example.org\""));
        assert!(!html.contains("<script>"));
        assert!(html.contains("&lt;script&gt;"));
        assert!(!html.contains("javascript:"));
        assert!(html.contains("Content-Security-Policy"));
        assert!(html.contains("img-src data:;"));
        assert!(!html.contains("https:;"));
    }

    #[test]
    fn deeply_nested_markdown_is_refused() {
        assert!(render_markdown_html(&format!("{} fond", ">".repeat(10_000)), "x").is_err());
        let deep_list: String = (0..500)
            .map(|i| format!("{}- item", "  ".repeat(i)))
            .collect::<Vec<_>>()
            .join("\n");
        assert!(render_markdown_html(&deep_list, "x").is_err());
        assert_eq!(3, nesting::markdown_depth("> > - texte"));
        assert_eq!(2, nesting::markdown_depth("- a\n  - b"));
        assert_eq!(0, nesting::markdown_depth("        code indenté"));
        assert_eq!(2, nesting::markdown_depth("1. un\n   1) deux"));
        assert!(render_markdown_html("> citation\n\n- a\n  - b\n", "x")
            .unwrap()
            .contains("<blockquote>"));
    }

    #[test]
    fn markdown_blocks_mirror_documents_preview_test() {
        let md = "\
# Titre *penché*

Un **gras** et du `code`, un [lien](https://ex.com) <b>brut</b>.

> Citation

- un
- deux
  1. sous
---
```kotlin
val x = 1
```";
        let blocks = parse_markdown_blocks(md).unwrap();
        let h = &blocks[0];
        assert_eq!(MdBlockKind::Heading, h.kind);
        assert_eq!(1, h.level);
        assert_eq!("Titre penché", h.text);
        assert_eq!(
            vec![MdSpan {
                start: 6,
                end: 12,
                style: MdStyle::Italic
            }],
            h.spans
        );

        let p = &blocks[1];
        assert_eq!(
            "Un gras et du code, un lien (https://ex.com) <b>brut</b>.",
            p.text
        );
        assert!(p.spans.contains(&MdSpan {
            start: 3,
            end: 7,
            style: MdStyle::Bold
        }));
        assert!(p.spans.contains(&MdSpan {
            start: 14,
            end: 18,
            style: MdStyle::Code
        }));
        assert!(p.spans.contains(&MdSpan {
            start: 23,
            end: 27,
            style: MdStyle::Link
        }));
        assert!(p.spans.contains(&MdSpan {
            start: 27,
            end: 44,
            style: MdStyle::Url
        }));

        assert_eq!(1, blocks[2].quote);
        assert_eq!("Citation", blocks[2].text);
        assert_eq!(
            (Some("•".to_string()), 1),
            (blocks[3].bullet.clone(), blocks[3].indent)
        );
        assert_eq!("deux", blocks[4].text);
        assert_eq!(
            (Some("1.".to_string()), 2),
            (blocks[5].bullet.clone(), blocks[5].indent)
        );
        assert_eq!(MdBlockKind::Rule, blocks[6].kind);
        assert_eq!(MdBlockKind::Code, blocks[7].kind);
        assert_eq!("val x = 1", blocks[7].text);
    }

    #[test]
    fn markdown_images_and_too_deep_blocks() {
        let blocks = parse_markdown_blocks("![chat](c.png)").unwrap();
        assert_eq!(1, blocks.len());
        assert_eq!("[image : chat]", blocks[0].text);
        assert_eq!(
            vec![MdSpan {
                start: 0,
                end: 14,
                style: MdStyle::Italic
            }],
            blocks[0].spans
        );

        let bomb = format!("{}x{}", "*_".repeat(5_000), "_*".repeat(5_000));
        assert!(parse_markdown_blocks(&bomb).is_ok());
        assert_eq!(
            Err(TooDeep),
            parse_markdown_blocks(&format!("{} x", ">".repeat(5_000)))
        );
    }
}
