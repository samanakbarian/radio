package se.radiosyn.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.radiosyn.Hub

@Composable
fun FieldScreen() {
    val hist by Hub.field.history.collectAsState()
    val xyz by Hub.field.xyz.collectAsState()
    val available by Hub.field.available.collectAsState()
    val cur = hist.lastOrNull() ?: 0f
    val (label, color) = when {
        cur == 0f -> "Väntar på sensorn…" to Pal.dim
        cur < 25 -> "Ovanligt svagt – kanske nära stål som skärmar av" to Pal.wifi
        cur < 70 -> "Normalt – mest jordens eget magnetfält" to Pal.good
        cur < 200 -> "Förhöjt – elektronik, högtalare eller magnet i närheten" to Pal.cell
        else -> "Mycket starkt – en magnet eller motor alldeles intill!" to Pal.bad
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        if (!available) { Hint("Den här telefonen saknar magnetometer."); return@Column }
        Text("%.0f µT".format(cur), fontSize = 56.sp, fontWeight = FontWeight.Bold, color = color, modifier = Modifier.padding(top = 16.dp))
        Text(label, fontSize = 15.sp, color = color)
        Spacer(Modifier.height(12.dp))
        LineChart(listOf(hist to color), Modifier.height(180.dp), minY = 0f, maxY = maxOf(100f, (hist.maxOrNull() ?: 0f) * 1.1f), capacity = 300)
        Text("x %.0f · y %.0f · z %.0f µT".format(xyz[0], xyz[1], xyz[2]), fontSize = 12.sp, color = Pal.dim, modifier = Modifier.padding(top = 6.dp))
        SectionTitle("Prova själv")
        Hint("Håll telefonen nära en laddare, en högtalare, en mikrovågsugn som går, ett kylskåpsmagnet eller en elkabel. Jordens magnetfält är ungefär 50 µT i Sverige – allt utöver det kommer från saker runt dig. Magnetometern sitter oftast i telefonens överkant.")
        Spacer(Modifier.height(24.dp))
    }
}
