package net.seilent.funekit.fake

import java.io.File

fun SetFile.read(dir: File): FakeSet = read(dir.path)

fun SetFile.write(dir: File, set: FakeSet) = File(dir, SetFile.NAME).writeText(set.name)
