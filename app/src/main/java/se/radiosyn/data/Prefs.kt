package se.radiosyn.data

import android.content.Context

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("radiosyn", Context.MODE_PRIVATE)

    fun guardOn(c: Context) = p(c).getBoolean("guard", false)
    fun setGuard(c: Context, v: Boolean) = p(c).edit().putBoolean("guard", v).apply()

    fun blockOn(c: Context) = p(c).getBoolean("block", false)
    fun setBlock(c: Context, v: Boolean) = p(c).edit().putBoolean("block", v).apply()

    fun notifiedAt(c: Context, addr: String) = p(c).getLong("n_$addr", 0)
    fun setNotified(c: Context, addr: String, t: Long) = p(c).edit().putLong("n_$addr", t).apply()
}
