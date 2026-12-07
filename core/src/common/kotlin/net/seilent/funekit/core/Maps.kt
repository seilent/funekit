package net.seilent.funekit.core

class LruMap<K, V>(private val cap: Int) {
    private val map = LinkedHashMap<K, V>()

    val size: Int get() = map.size

    operator fun get(key: K): V? {
        if (!map.containsKey(key)) return null
        val v = map.getValue(key)
        map.remove(key)
        map[key] = v
        return v
    }

    operator fun set(key: K, value: V) {
        map.remove(key)
        map[key] = value
        if (map.size > cap) map.remove(map.keys.first())
    }

    fun getOrPut(key: K, make: () -> V): V = get(key) ?: make().also { set(key, it) }

    fun remove(key: K): V? = map.remove(key)

    fun clear() = map.clear()
}

class SortedMap<K, V>(private val cmp: Comparator<in K>) {
    private val keyList = ArrayList<K>()
    private val valueList = ArrayList<V>()

    private fun find(key: K): Int = keyList.binarySearch(key, cmp)

    val size: Int get() = keyList.size

    val keys: List<K> get() = keyList.toList()

    val values: List<V> get() = valueList.toList()

    operator fun contains(key: K): Boolean = find(key) >= 0

    operator fun get(key: K): V? = find(key).let { if (it >= 0) valueList[it] else null }

    operator fun set(key: K, value: V) {
        val i = find(key)
        if (i >= 0) {
            valueList[i] = value
        } else {
            keyList.add(-i - 1, key)
            valueList.add(-i - 1, value)
        }
    }

    fun remove(key: K): V? {
        val i = find(key)
        if (i < 0) return null
        keyList.removeAt(i)
        return valueList.removeAt(i)
    }

    fun clear() {
        keyList.clear()
        valueList.clear()
    }
}

class LongEntry(val key: Long, val value: Long)

class SortedLongMap {
    private val keys = ArrayList<Long>()
    private val values = ArrayList<Long>()

    val size: Int get() = keys.size

    private fun find(key: Long): Int = keys.binarySearch(key)

    operator fun get(key: Long): Long? = find(key).let { if (it >= 0) values[it] else null }

    operator fun set(key: Long, value: Long) {
        val i = find(key)
        if (i >= 0) {
            values[i] = value
        } else {
            keys.add(-i - 1, key)
            values.add(-i - 1, value)
        }
    }

    fun remove(key: Long): Long? {
        val i = find(key)
        if (i < 0) return null
        keys.removeAt(i)
        return values.removeAt(i)
    }

    fun floorEntry(key: Long): LongEntry? {
        val i = find(key)
        val at = if (i >= 0) i else -i - 2
        return if (at >= 0) LongEntry(keys[at], values[at]) else null
    }

    fun ceilingEntry(key: Long): LongEntry? {
        val i = find(key)
        val at = if (i >= 0) i else -i - 1
        return if (at < keys.size) LongEntry(keys[at], values[at]) else null
    }

    fun clear() {
        keys.clear()
        values.clear()
    }
}

class IdentitySet<T : Any> {
    private class Id(val v: Any) {
        override fun equals(other: Any?) = other is Id && other.v === v

        override fun hashCode() = v.hashCode()
    }

    private val set = HashSet<Id>()

    val size: Int get() = set.size

    fun add(v: T): Boolean = set.add(Id(v))

    fun addAll(vs: Iterable<T>) = vs.forEach { add(it) }

    operator fun contains(v: T): Boolean = Id(v) in set

    fun remove(v: T): Boolean = set.remove(Id(v))
}
