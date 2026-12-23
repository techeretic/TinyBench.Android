package tools.tinybench.android

import tools.tinybench.android.core.data.Json

/** What the website's own code gives, from the same files the iOS app is tested with. */
fun cases(name: String): List<Json> =
    (Json.read(object {}.javaClass.getResource("/$name.json")!!.readText()) as Json.Array).items

class Stopped : Exception()
