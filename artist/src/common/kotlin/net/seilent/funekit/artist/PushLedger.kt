package net.seilent.funekit.artist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

class PushLedger : SynchronizedObject() {
    data class Held(val name: String, val mbid: String?, val device: String)

    data class Push(val name: String, val mbid: String?, val done: Set<String> = emptySet(), val origin: ImgOrigin? = null)

    data class Upgrade(val key: String, val name: String, val mbid: String?, val at: Long, val done: Set<String> = emptySet(), val origin: ImgOrigin? = null)

    private val pushes = ArrayList<Push>()
    private val held = ArrayList<Held>()
    private val upgrades = ArrayList<Upgrade>()
    private val upgradeDevices = LinkedHashSet<String>()

    internal fun blocked(r: ArtBlocks.Record) {
        synchronized(this) {
            pushes.removeAll { Names.fold(it.name) == Names.fold(r.name) }
            held.removeAll { Names.fold(it.name) == Names.fold(r.name) }
            upgrades.removeAll { it.key == r.key || Names.fold(it.name) == Names.fold(r.name) }
        }
    }

    internal fun unblocked(r: ArtBlocks.Record) {
        synchronized(this) {
            pushes.removeAll { Names.fold(it.name) == Names.fold(r.name) }
            pushes += Push(r.name, if (r is ArtBlocks.Block) Names.mbid(r.key) else null)
        }
    }

    internal fun dropped(key: String) {
        synchronized(this) {
            upgrades.removeAll { it.key == key }
        }
    }

    fun upgraded(key: String, name: String, mbid: String?, at: Long, device: String?, origin: ImgOrigin? = null) {
        synchronized(this) {
            upgrades.removeAll { it.key == key }
            device?.let { upgradeDevices += it }
            upgrades += Upgrade(key, name, Names.mbid(mbid), at, setOfNotNull(device), origin)
        }
    }

    fun upgrades(device: String): List<Upgrade> {
        synchronized(this) {
            upgradeDevices += device
            return upgrades.filter { device !in it.done }
        }
    }

    fun upgradeDone(u: Upgrade, device: String) {
        synchronized(this) {
            upgradeDevices += device
            for (i in upgrades.indices) upgrades[i] = upgrades[i].let { if (it.key == u.key && it.at == u.at) it.copy(done = it.done + device) else it }
            upgrades.removeAll { it.done.containsAll(upgradeDevices) }
        }
    }

    fun dropUpgrade(u: Upgrade) {
        synchronized(this) {
            upgrades.removeAll { it.key == u.key && it.at == u.at }
        }
    }

    fun hold(name: String, mbid: String?, device: String) {
        synchronized(this) {
            held.removeAll { it.device == device && Names.fold(it.name) == Names.fold(name) }
            held += Held(name, Names.mbid(mbid), device)
        }
    }

    fun held(device: String): List<Held> = synchronized(this) { held.filter { it.device == device } }

    fun released(h: Held) {
        synchronized(this) {
            held.remove(h)
        }
    }

    fun addPush(name: String, mbid: String?, origin: ImgOrigin? = null) {
        synchronized(this) {
            pushes.removeAll { Names.fold(it.name) == Names.fold(name) }
            pushes += Push(name, Names.mbid(mbid), origin = origin)
        }
    }

    fun pushes(device: String): List<Push> = synchronized(this) { pushes.filter { device !in it.done } }

    fun pushed(p: Push, device: String) {
        synchronized(this) {
            for (i in pushes.indices) pushes[i] = pushes[i].let { if (it.name == p.name && it.mbid == p.mbid) it.copy(done = it.done + device) else it }
        }
    }

    internal fun lines(): List<List<String>> = synchronized(this) {
        buildList {
            for (h in held) add(listOf("held", h.name, h.mbid ?: "", h.device))
            for (d in upgradeDevices) add(listOf("upgradedevice", d))
            for (u in upgrades) add(listOf("upgrade", u.key, u.name, u.mbid ?: "", u.at.toString(), u.done.joinToString(","), u.origin?.word ?: ""))
            for (p in pushes) {
                add(listOf("push", p.name, p.mbid ?: "", p.done.joinToString(",")))
                p.origin?.let { add(listOf("origin", p.name, p.mbid ?: "", it.word)) }
            }
        }
    }

    internal fun clear() {
        synchronized(this) {
            pushes.clear()
            held.clear()
            upgrades.clear()
            upgradeDevices.clear()
        }
    }

    internal fun load(p: List<String>): Boolean = synchronized(this) {
        when (p[0]) {
            "held" -> p.size == 4 && held.add(Held(p[1], p[2].ifEmpty { null }, p[3]))
            "upgradedevice" -> p.size == 2 && upgradeDevices.add(p[1])
            "upgrade" -> p.size == 7 && p[4].toLongOrNull() != null && upgrades.none { it.key == p[1] } &&
                upgrades.add(Upgrade(p[1], p[2], p[3].ifEmpty { null }, p[4].toLong(), set(p[5]), ImgOrigin.of(p[6])))
            "push" -> p.size == 4 && pushes.add(Push(p[1], p[2].ifEmpty { null }, set(p[3])))
            "origin" -> p.size == 4 && origin(p[1], p[2].ifEmpty { null }, p[3])
            else -> false
        }
    }

    private fun origin(name: String, mbid: String?, word: String): Boolean {
        val o = ImgOrigin.of(word) ?: return false
        val i = pushes.indexOfLast { it.name == name && it.mbid == mbid }
        if (i < 0) return false
        pushes[i] = pushes[i].copy(origin = o)
        return true
    }

    private fun set(s: String) = s.split(',').filter { it.isNotEmpty() }.toSet()

    internal companion object {
        val KINDS = setOf("held", "upgradedevice", "upgrade", "push", "origin")
    }
}
