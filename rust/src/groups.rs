//! Groups the channels of a playlist by group name.

use std::collections::HashMap;

/// Every group with the numbers of its channels, in playlist order inside each group. The groups
/// themselves are in name order.
pub fn sorted<'a>(names: impl Iterator<Item = &'a [u8]>) -> Vec<(String, Vec<u32>)> {
    let mut members: HashMap<&[u8], Vec<u32>> = HashMap::new();
    for (i, group) in names.enumerate() {
        members.entry(group).or_default().push(i as u32);
    }
    let mut groups: Vec<(String, Vec<u32>)> = members
        .into_iter()
        .map(|(name, channels)| (String::from_utf8_lossy(name).into_owned(), channels))
        .collect();
    // Kotlin orders strings by UTF-16 units.
    groups.sort_by_cached_key(|(name, _)| name.encode_utf16().collect::<Vec<u16>>());
    groups
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sorted_groups_keep_playlist_order_inside() {
        let names = ["b", "a", "b", ""];
        let groups = sorted(names.iter().map(|name| name.as_bytes()));
        assert_eq!(
            groups.iter().map(|(name, channels)| (name.as_str(), channels.clone())).collect::<Vec<_>>(),
            [("", vec![3]), ("a", vec![1]), ("b", vec![0, 2])]
        );
    }
}
