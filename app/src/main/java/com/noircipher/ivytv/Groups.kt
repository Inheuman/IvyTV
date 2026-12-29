package com.noircipher.ivytv

import java.io.ByteArrayOutputStream

/** The grouping and sorting in rust/src/groups.rs. */
private object NativeGroups {
    init { System.loadLibrary("ivytv_core") }

    @JvmStatic external fun index(packed: ByteArray): IntArray
}

/** The playlist's groups in name order, each with its channels in playlist order. */
fun groupChannels(channels: List<Channel>): Map<String, List<Channel>> {
    val packed = ByteArrayOutputStream()
    val encoded = HashMap<String, ByteArray>()
    for (channel in channels) {
        packed.write(encoded.getOrPut(channel.group) { channel.group.replace("\u0000", "").toByteArray() })
        packed.write(0)
    }
    val data = NativeGroups.index(packed.toByteArray())

    var at = 1
    val groups = LinkedHashMap<String, List<Channel>>()
    repeat(data[0]) {
        val size = data[at++]
        val members = ArrayList<Channel>(size)
        repeat(size) { members.add(channels[data[at++]]) }
        groups[members[0].group] = members
    }
    return groups
}
