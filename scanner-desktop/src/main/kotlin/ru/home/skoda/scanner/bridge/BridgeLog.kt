package ru.home.skoda.scanner.bridge

import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArrayList

/** Ring-buffer + listeners for bridge stderr / diagnostics (shown in Compose log). */
object BridgeLog {
    private const val CAPACITY = 300
    private val ring = ArrayDeque<String>(CAPACITY)
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()

    @Synchronized
    fun append(line: String) {
        val msg = if (line.startsWith("[bridge]")) line else "[bridge] $line"
        while (ring.size >= CAPACITY) ring.removeFirst()
        ring.addLast(msg)
        listeners.forEach { runCatching { it(msg) } }
    }

    fun addListener(listener: (String) -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: (String) -> Unit) {
        listeners.remove(listener)
    }

    @Synchronized
    fun snapshot(): List<String> = ring.toList()

    @Synchronized
    fun recent(n: Int = 40): String = ring.toList().takeLast(n).joinToString("\n")

    @Synchronized
    fun clear() {
        ring.clear()
    }
}
