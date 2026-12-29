//! Channel search and ranking. Names, groups and queries arrive already lower-cased and stripped of accents.
//! Lengths and positions are counted in UTF-16 units, as Kotlin counts them, so ranking is the same.

use std::cmp::Reverse;
use std::collections::HashMap;

pub struct Index {
    text: String,
    names: Vec<(u32, u32, u32)>, // start, end, length in UTF-16 units
    groups: Vec<(u32, u32)>,
}

fn is_boundary(c: u8) -> bool {
    matches!(c, b' ' | b'-' | b'_' | b'.' | b'(' | b'/' | b'+')
}

fn len16(s: &str) -> i32 {
    s.chars().map(|c| c.len_utf16() as i32).sum()
}

/// Scattered-letter match: every letter of the word appears in the name, in order.
fn scattered(name: &str, word: &str) -> i32 {
    let mut wanted = word.chars().peekable();
    let mut score = 100;
    if name.starts_with(word) {
        score += 500;
    }
    let (mut at, mut previous, mut last, mut hits, mut gap) = (0, ' ', None::<i32>, 0, 0);
    for c in name.chars() {
        let Some(&next) = wanted.peek() else { break };
        if c == next {
            if at == 0 || matches!(previous, ' ' | '-' | '_' | '.' | '(' | '/') {
                hits += 1;
            }
            if let Some(l) = last {
                gap += at - l - 1;
            }
            // A character outside the basic plane takes two units.
            last = Some(at + c.len_utf16() as i32 - 1);
            wanted.next();
        }
        at += c.len_utf16() as i32;
        previous = c;
    }
    if wanted.peek().is_some() {
        return 0;
    }
    score += hits * 80 - gap * 3;
    if name == word {
        score += 2000;
    }
    (score - len16(name).min(60)).max(1)
}

/// How well one query word matches a name. 0 = no match.
fn word_score(name: &str, word: &str) -> i32 {
    if let Some(at) = name.find(word) {
        let bytes = name.as_bytes();
        let starts = at == 0 || is_boundary(bytes[at - 1]);
        let end = at + word.len();
        let mut score = 400;
        if at == 0 {
            score += 400;
        } else if starts {
            score += 250;
        }
        if starts && (end == bytes.len() || is_boundary(bytes[end])) {
            score += 100;
        }
        return score;
    }
    // Only trustworthy for longer words ("hbo" would match half the list).
    if len16(word) < 3 {
        return 0;
    }
    scattered(name, word).min(350)
}

impl Index {
    /// `packed` holds name\0group\0 for every channel.
    pub fn new(packed: &[u8]) -> Self {
        let mut index = Index { text: String::new(), names: Vec::new(), groups: Vec::new() };
        let mut seen: HashMap<&[u8], (u32, u32)> = HashMap::new();
        let mut fields = packed.split(|&b| b == 0);
        while let (Some(name), Some(group)) = (fields.next(), fields.next()) {
            let start = index.text.len() as u32;
            let name = String::from_utf8_lossy(name);
            index.text.push_str(&name);
            index.names.push((start, index.text.len() as u32, len16(&name) as u32));
            // Each group name is stored once.
            let text = &mut index.text;
            let range = *seen.entry(group).or_insert_with(|| {
                let start = text.len() as u32;
                text.push_str(&String::from_utf8_lossy(group));
                (start, text.len() as u32)
            });
            index.groups.push(range);
        }
        index.text.shrink_to_fit();
        index
    }

    /// Positions of the best matches, best first; equal scores keep playlist order.
    pub fn search(&self, query: &str, limit: usize) -> Vec<i32> {
        let words: Vec<&str> = query.split([' ', '\t']).filter(|w| !w.is_empty()).collect();
        if words.is_empty() {
            return Vec::new();
        }
        let mut found: Vec<(i32, i32)> = Vec::new();
        'channels: for (i, (&(start, end, length), &(g_start, g_end))) in
            self.names.iter().zip(&self.groups).enumerate()
        {
            let name = &self.text[start as usize..end as usize];
            let group = &self.text[g_start as usize..g_end as usize];
            let mut total = 0;
            for word in &words {
                let by_group = if group.contains(word) { 120 } else { 0 };
                let best = word_score(name, word).max(by_group);
                if best == 0 {
                    continue 'channels;
                }
                total += best;
            }
            found.push((total - (length as i32).min(60), i as i32));
        }
        found.sort_by_key(|&(score, _)| Reverse(score));
        found.into_iter().take(limit).map(|(_, i)| i).collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const LIST: [(&str, &str); 8] = [
        ("bbc one", "uk"), ("bbc news", "news"), ("cnn international", "news"),
        ("sky sports main event", "sports"), ("eurosport 1", "sports"), ("tele paris", "france"),
        ("hbo", "movies"), ("hallmark best of", "movies"),
    ];

    fn names(query: &str) -> Vec<&'static str> {
        let packed: Vec<u8> = LIST.iter().flat_map(|(n, g)| format!("{n}\0{g}\0").into_bytes()).collect();
        Index::new(&packed).search(query, 60).iter().map(|&i| LIST[i as usize].0).collect()
    }

    #[test]
    fn ranking_matches_the_app() {
        assert!(names("   ").is_empty());
        assert_eq!(names("sport"), ["sky sports main event", "eurosport 1"]);
        assert_eq!(names("news"), ["bbc news", "cnn international"]);
        assert_eq!(names("bbc news"), ["bbc news"]);
        assert!(names("bbc cnn").is_empty());
        assert_eq!(names("hb"), ["hbo"]);
        assert_eq!(names("hbo"), ["hbo", "hallmark best of"]);
    }
}
