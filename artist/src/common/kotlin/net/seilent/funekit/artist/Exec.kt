package net.seilent.funekit.artist

interface Exec {
    fun execute(run: () -> Unit): Boolean
}
