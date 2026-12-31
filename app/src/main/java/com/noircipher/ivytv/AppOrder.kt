package com.noircipher.ivytv

/** [items] in the viewer's order; ones never arranged follow in the order they came. */
fun <T> arranged(items: List<T>, order: List<String>, key: (T) -> String): List<T> {
    val rank = order.withIndex().associate { it.value to it.index }
    return items.sortedBy { rank[key(it)] ?: Int.MAX_VALUE }
}

/** [list] with [value] moved [by] places, stopping at either end. */
fun moved(list: List<String>, value: String, by: Int): List<String> {
    val from = list.indexOf(value)
    if (from < 0) return list
    val to = (from + by).coerceIn(0, list.lastIndex)
    return list.toMutableList().also { it.add(to, it.removeAt(from)) }
}
