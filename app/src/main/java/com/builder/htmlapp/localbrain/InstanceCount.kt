package com.builder.htmlapp.localbrain

/**
 * How many processes of this app are running.
 *
 * Android only reports an app's own processes to it, which is exactly what is needed here: a second
 * copy of the app holding the microphone looks, from inside the first, like another process of the
 * same package. Pure so a test can hold the counting to real names.
 */
object InstanceCount {
    fun of(processNames: List<String?>, pkg: String): Int =
        processNames.count { it != null && (it == pkg || it.startsWith(pkg + ":")) }
}
