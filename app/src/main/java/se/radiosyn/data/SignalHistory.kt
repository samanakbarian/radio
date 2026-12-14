package se.radiosyn.data

/** Senaste mätvärdena per sändare, för små historikgrafer i detaljvyerna. */
object SignalHistory {
    private val map = HashMap<String, ArrayDeque<Float>>()
    private val lastAdd = HashMap<String, Long>()

    @Synchronized
    fun add(id: String, v: Float, minIntervalMs: Long = 0) {
        val now = System.currentTimeMillis()
        if (minIntervalMs > 0 && now - (lastAdd[id] ?: 0) < minIntervalMs) return
        lastAdd[id] = now
        val q = map.getOrPut(id) { ArrayDeque() }
        q.addLast(v)
        while (q.size > 120) q.removeFirst()
        if (map.size > 3000) { map.clear(); lastAdd.clear() }
    }

    @Synchronized
    fun get(id: String): List<Float> = map[id]?.toList() ?: emptyList()
}
