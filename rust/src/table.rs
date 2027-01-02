//! A parsed playlist kept in native memory. The channels are one block of bytes plus two indexes, so the
//! Java heap holds nothing per channel: a channel's fields are copied out only when it is shown.

use crate::groups;

pub const NAME: usize = 0;
pub const URL: usize = 1;
pub const GROUP: usize = 2;
pub const LOGO: usize = 3;
const FIELDS: usize = 4;

pub struct Table {
    /// Every channel as name, link, group and logo, each followed by a zero byte.
    data: Vec<u8>,
    /// For each channel, where its four fields start, then where the channel ends.
    rows: Vec<[u32; FIELDS + 1]>,
    /// Channel numbers in link order, so a link is found by binary search instead of a copy of every link.
    by_url: Vec<u32>,
    /// Every group in name order with its channels, worked out once when the table is built.
    groups: Vec<(String, Vec<u32>)>,
}

impl Table {
    /// Indexes [data], the packed form of the playlist, without copying it. A cut-off channel at the
    /// end is ignored.
    pub fn new(data: Vec<u8>) -> Table {
        let mut rows: Vec<[u32; FIELDS + 1]> = Vec::new();
        let mut at = 0;
        while at < data.len() {
            let mut starts = [0u32; FIELDS + 1];
            let mut end = at;
            let mut complete = true;
            for start in starts.iter_mut().take(FIELDS) {
                *start = end as u32;
                match data[end..].iter().position(|&b| b == 0) {
                    Some(i) => end += i + 1,
                    None => {
                        complete = false;
                        break;
                    }
                }
            }
            if !complete {
                break;
            }
            starts[FIELDS] = end as u32;
            rows.push(starts);
            at = end;
        }

        let field = |row: u32, col: usize| -> &[u8] {
            let s = &rows[row as usize];
            &data[s[col] as usize..s[col + 1] as usize - 1]
        };
        let mut by_url: Vec<u32> = (0..rows.len() as u32).collect();
        by_url.sort_by(|&a, &b| field(a, URL).cmp(field(b, URL)));

        let groups = groups::sorted((0..rows.len() as u32).map(|row| field(row, GROUP)));

        Table { data, rows, by_url, groups }
    }

    pub fn len(&self) -> usize {
        self.rows.len()
    }

    fn field(&self, index: usize, col: usize) -> &[u8] {
        let s = &self.rows[index];
        &self.data[s[col] as usize..s[col + 1] as usize - 1]
    }

    /// The name, link, group and logo of a channel. The logo is empty when there is none.
    pub fn row(&self, index: usize) -> Option<[&[u8]; FIELDS]> {
        (index < self.len()).then(|| {
            [self.field(index, NAME), self.field(index, URL), self.field(index, GROUP), self.field(index, LOGO)]
        })
    }

    pub fn url(&self, index: usize) -> Option<&[u8]> {
        (index < self.len()).then(|| self.field(index, URL))
    }

    /// The number of the channel with this link, or None.
    pub fn index_of_url(&self, url: &[u8]) -> Option<u32> {
        self.by_url
            .binary_search_by(|&row| self.field(row as usize, URL).cmp(url))
            .ok()
            .map(|at| self.by_url[at])
    }

    /// The channels with these links, in the order given. Links that are not in the playlist are skipped.
    pub fn positions<'a>(&self, urls: impl IntoIterator<Item = &'a [u8]>) -> Vec<u32> {
        urls.into_iter().filter_map(|url| self.index_of_url(url)).collect()
    }


    pub fn group(&self, group: &[u8]) -> Vec<u32> {
        self.groups.iter().find(|(name, _)| name.as_bytes() == group).map(|(_, rows)| rows.clone()).unwrap_or_default()
    }

    pub fn groups(&self) -> &[(String, Vec<u32>)] {
        &self.groups
    }

    /// name\0url\0group\0logo\0 for each of the wanted channels; numbers past the end are skipped.
    pub fn packed_rows(&self, wanted: impl IntoIterator<Item = usize>) -> Vec<u8> {
        let mut out = Vec::new();
        for fields in wanted.into_iter().filter_map(|index| self.row(index)) {
            for field in fields {
                out.extend_from_slice(field);
                out.push(0);
            }
        }
        out
    }

    /// The names and groups that are not plain ASCII, once each and each followed by a zero byte. Kotlin
    /// normalises these with its own rules; plain ASCII only needs lower-casing, which Rust does.
    pub fn non_ascii(&self) -> Vec<u8> {
        let mut seen = std::collections::HashSet::new();
        let mut out = Vec::new();
        for row in 0..self.len() {
            for col in [NAME, GROUP] {
                let field = self.field(row, col);
                if !field.is_ascii() && seen.insert(field) {
                    out.extend_from_slice(field);
                    out.push(0);
                }
            }
        }
        out
    }

    /// name\0group\0 for every channel, normalised for search. `originals` is what [Table::non_ascii]
    /// returned and `normalised` the same entries after Kotlin's normalising, in the same order.
    pub fn search_text(&self, originals: &[u8], normalised: &[u8]) -> Vec<u8> {
        let lookup: std::collections::HashMap<&[u8], &[u8]> =
            originals.split(|&b| b == 0).zip(normalised.split(|&b| b == 0)).collect();
        let mut out = Vec::with_capacity(self.data.len() / 2);
        for row in 0..self.len() {
            for col in [NAME, GROUP] {
                let field = self.field(row, col);
                if field.is_ascii() {
                    out.extend(field.iter().map(u8::to_ascii_lowercase));
                } else {
                    out.extend_from_slice(lookup.get(field).copied().unwrap_or(field));
                }
                out.push(0);
            }
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn packed(rows: &[(&str, &str, &str, &str)]) -> Vec<u8> {
        rows.iter()
            .flat_map(|&(name, url, group, logo)| [name, url, group, logo])
            .flat_map(|field| [field.as_bytes(), b"\0"].concat())
            .collect()
    }

    fn sample() -> Table {
        Table::new(packed(&[
            ("BBC One", "http://x/1", "UK", "http://x/1.png"),
            ("BBC News", "http://x/2", "News", ""),
            ("CNN", "http://x/3", "News", ""),
            ("ZDF", "http://x/4", "Ändern", ""),
        ]))
    }

    #[test]
    fn rows_come_back_as_written() {
        let t = sample();
        assert_eq!(t.len(), 4);
        let row = t.row(1).unwrap();
        assert_eq!(row[NAME], b"BBC News");
        assert_eq!(row[URL], b"http://x/2");
        assert_eq!(row[GROUP], b"News");
        assert!(row[LOGO].is_empty());
        assert!(t.row(4).is_none());
        assert_eq!(t.row(0).unwrap()[LOGO], b"http://x/1.png");
    }

    #[test]
    fn a_cut_off_channel_is_ignored() {
        let mut data = packed(&[("One", "http://x/1", "G", "")]);
        data.extend_from_slice(b"Two\0http://x/2\0G");
        assert_eq!(Table::new(data).len(), 1);
        assert_eq!(Table::new(Vec::new()).len(), 0);
    }

    #[test]
    fn links_are_found_and_unknown_ones_skipped() {
        let t = sample();
        assert_eq!(t.index_of_url(b"http://x/3"), Some(2));
        assert_eq!(t.index_of_url(b"http://x/9"), None);
        let wanted = [b"http://x/4".as_slice(), b"http://x/no", b"http://x/1"];
        assert_eq!(t.positions(wanted), [3, 0]);
        assert_eq!(t.url(3), Some(&b"http://x/4"[..]));
        assert_eq!(t.url(9), None);
    }

    #[test]
    fn groups_keep_playlist_order_and_sort_by_name() {
        let t = sample();
        assert_eq!(t.group(b"News"), [1, 2]);
        assert!(t.group(b"No such group").is_empty());
        // Kotlin compares UTF-16 units, so Ä (0xC4) sorts after every ASCII letter.
        let groups = t.groups();
        let names: Vec<&str> = groups.iter().map(|(name, _)| name.as_str()).collect();
        assert_eq!(names, ["News", "UK", "Ändern"]);
        assert_eq!(groups[0].1, [1, 2]);
    }

    #[test]
    fn a_playlist_goes_straight_into_a_table() {
        let text = "#EXTM3U\n#EXTINF:-1 group-title=\"UK\",BBC One\nhttp://x/1\n\
                    #EXTINF:-1 group-title=\"News\",BBC News\nhttp://x/2\n#EXTINF:-1 group-title=\"News\",CNN\nhttp://x/2\n";
        let mut packed = Vec::new();
        crate::m3u::parse_into(text.as_bytes(), &mut packed).unwrap();
        let table = Table::new(packed);
        // The repeated link is kept once.
        assert_eq!(table.len(), 2);
        assert_eq!(table.groups().iter().map(|(name, _)| name.as_str()).collect::<Vec<_>>(), ["News", "UK"]);
        assert_eq!(table.row(1).unwrap()[NAME], b"BBC News");
    }

    #[test]
    fn rows_can_be_read_together() {
        let t = sample();
        assert_eq!(t.packed_rows([2, 9]), b"CNN\0http://x/3\0News\0\0");
    }

    #[test]
    fn search_text_lowers_ascii_and_uses_what_kotlin_returns_for_the_rest() {
        let t = sample();
        assert_eq!(t.non_ascii(), "Ändern\0".as_bytes());
        let text = t.search_text(&t.non_ascii(), b"andern\0");
        assert_eq!(text, b"bbc one\0uk\0bbc news\0news\0cnn\0news\0zdf\0andern\0");
    }
}
