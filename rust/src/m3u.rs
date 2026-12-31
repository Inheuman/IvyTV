use std::collections::HashSet;
use std::io::{self, BufRead};

const SCHEMES: [&str; 11] = [
    "http://", "https://", "rtsp://", "rtmp://", "rtmps://", "udp://", "rtp://",
    "rtp+udp://", "mms://", "mmsh://", "file://",
];

#[derive(Default)]
struct Pending {
    name: Option<String>,
    group: Option<String>,
    logo: Option<String>,
    ext_group: Option<String>,
}

/// Reads a playlist line by line, adding name\0url\0group\0logo\0 records to [out].
/// Channels with a link that was already seen are dropped.
pub fn parse_into(mut reader: impl BufRead, out: &mut Vec<u8>) -> io::Result<()> {
    let mut seen = HashSet::new();
    let mut pending = Pending::default();
    let mut raw = Vec::new();

    loop {
        raw.clear();
        if reader.read_until(b'\n', &mut raw)? == 0 {
            break;
        }
        let text = String::from_utf8_lossy(&raw);
        // Some old playlists end lines with a bare carriage return.
        for line in text.split('\r') {
            let line = line.trim_matches(|c: char| c.is_whitespace() || c == '\u{feff}' || c == '\0');
            read_line(line, &mut pending, &mut seen, out);
        }
    }
    Ok(())
}

/// The whole playlist as packed records.
#[cfg(test)]
fn parse(reader: impl BufRead) -> io::Result<Vec<u8>> {
    let mut out = Vec::new();
    parse_into(reader, &mut out)?;
    Ok(out)
}

fn read_line(line: &str, pending: &mut Pending, seen: &mut HashSet<String>, out: &mut Vec<u8>) {
    if line.starts_with("#EXTINF") {
        let (info, name) = split_info(line);
        pending.name = non_blank(name);
        pending.group = attribute(info, "group-title");
        pending.logo = attribute(info, "tvg-logo");
    } else if let Some(group) = line.strip_prefix("#EXTGRP:") {
        pending.ext_group = non_blank(group);
    } else if is_stream_url(line) {
        let done = std::mem::take(pending);
        let Some(name) = done.name else { return };
        if !seen.insert(line.to_owned()) {
            return;
        }
        let group = done.group.or(done.ext_group);
        for field in [
            name.as_str(),
            line,
            group.as_deref().unwrap_or("Other"),
            done.logo.as_deref().unwrap_or(""),
        ] {
            out.extend(field.bytes().filter(|&b| b != 0));
            out.push(0);
        }
    }
}

/// Splits at the first comma that is not inside quotes, so names may contain commas.
/// If the quotes are unbalanced, the last comma is used. A directive with attributes but
/// no comma carries no name at all, so it yields an empty one, which read_line drops.
fn split_info(line: &str) -> (&str, &str) {
    let mut quoted = false;
    let comma = line
        .char_indices()
        .find(|&(_, c)| {
            if c == '"' {
                quoted = !quoted;
            }
            c == ',' && !quoted
        })
        .map(|(i, _)| i)
        .or_else(|| line.rfind(','));
    match comma {
        Some(i) => (&line[..i], &line[i + 1..]),
        None => (line, ""),
    }
}

/// The value of key="value", ignoring the case of the key.
fn attribute(info: &str, key: &str) -> Option<String> {
    // ASCII lowercasing keeps every byte position the same as in the original.
    let lower = info.to_ascii_lowercase();
    let marker = format!("{key}=\"");
    let start = lower.find(&marker)? + marker.len();
    let end = start + info[start..].find('"')?;
    non_blank(&info[start..end])
}

fn non_blank(text: &str) -> Option<String> {
    let text = text.trim();
    (!text.is_empty()).then(|| text.to_owned())
}

fn is_stream_url(line: &str) -> bool {
    SCHEMES.iter().any(|scheme| {
        line.get(..scheme.len()).is_some_and(|start| start.eq_ignore_ascii_case(scheme))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fields(playlist: &str) -> Vec<String> {
        let packed = parse(playlist.as_bytes()).unwrap();
        let mut parts: Vec<String> =
            packed.split(|&b| b == 0).map(|p| String::from_utf8(p.to_vec()).unwrap()).collect();
        parts.pop();
        parts
    }

    #[test]
    fn keeps_commas_in_names_and_attributes() {
        let got = fields("\u{feff}#EXTINF:-1 group-title=\"A, B\" tvg-logo=\"l\",News, Sports HD\r\nHTTP://x/1\r\n");
        assert_eq!(got, ["News, Sports HD", "HTTP://x/1", "A, B", "l"]);
    }

    #[test]
    fn drops_extinf_without_a_name() {
        // Attributes but no comma: the directive itself must not become the channel name.
        assert!(fields("#EXTINF:-1 tvg-id=\"x\" tvg-logo=\"l\"\nhttp://x/1\n").is_empty());
    }

    #[test]
    fn drops_duplicates_and_uses_extgrp() {
        let got = fields("#EXTINF:-1,One\n#EXTGRP:Sport\nhttp://x/1|User-Agent=a\n#EXTINF:-1,Two\nhttp://x/1|User-Agent=a\n");
        assert_eq!(got, ["One", "http://x/1|User-Agent=a", "Sport", ""]);
    }

    #[test]
    fn skips_bad_input() {
        assert!(fields("hello\nhttp://x/1\n#EXTINF:-1,No link\n").is_empty());
        assert_eq!(fields("#EXTINF:-1 tvg-logo=\"unfinished,Name\nudp://@1\n")[0], "Name");
        assert_eq!(fields("#EXTINF:-1,दूरदर्शन\r\u{e9}\rhttp://x/2")[0], "दूरदर्शन");
    }
}
