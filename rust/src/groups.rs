//! Sorts the playlist's groups and lists which channels belong to each.

use std::collections::HashMap;

/// `packed` holds the group of every channel, each followed by a zero byte. Returns the number of groups,
/// then for each group in name order: how many channels it has, followed by their positions.
pub fn index(packed: &[u8]) -> Vec<i32> {
    let mut members: HashMap<&[u8], Vec<i32>> = HashMap::new();
    let count = packed.iter().filter(|&&b| b == 0).count();
    for (i, group) in packed.split(|&b| b == 0).take(count).enumerate() {
        members.entry(group).or_default().push(i as i32);
    }
    let mut groups: Vec<_> = members.into_iter().collect();
    // Kotlin orders strings by UTF-16 units.
    groups.sort_by_cached_key(|(name, _)| String::from_utf8_lossy(name).encode_utf16().collect::<Vec<u16>>());

    let mut out = vec![groups.len() as i32];
    for (_, channels) in groups {
        out.push(channels.len() as i32);
        out.extend(channels);
    }
    out
}

#[cfg(test)]
mod tests {
    #[test]
    fn sorted_groups_keep_playlist_order_inside() {
        assert_eq!(super::index(b"b\0a\0b\0\0"), [3, 1, 3, 1, 1, 2, 0, 2]);
    }
}
