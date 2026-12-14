package se.radiosyn.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.radiosyn.Hub

@Composable
fun CellScreen() {
    val cells by Hub.cell.cells.collectAsState()
    val status by Hub.cell.status.collectAsState()
    val net by Hub.cell.network.collectAsState()

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            if (net.isNotEmpty()) Text(net, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Pal.cell, modifier = Modifier.padding(top = 12.dp))
            Text(status, fontSize = 13.sp, color = Pal.dim)
            Spacer(Modifier.height(8.dp))
            Hint("Din telefon pratar hela tiden med en mobilmast och lyssnar på grannmasterna för att kunna byta när du rör dig. Samtal och data är krypterade, men masternas signaler syns. \"Avstånd\" kommer från Timing Advance: hur tidigt telefonen måste sända för att signalen ska hinna fram. Det är en riktig mätning, inte en gissning.")
            SectionTitle("Master", "Den du är ansluten till överst · tryck för detaljer")
        }
        items(cells, key = { it.key + it.registered }) { c ->
            InfoCard(onClick = { Details.open(Detail.Cell(c.key)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🗼", fontSize = 22.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.tech, fontWeight = FontWeight.SemiBold, color = Pal.text)
                            if (c.registered) Tag("Ansluten", Pal.good) else Tag("Granne", Pal.dim)
                        }
                        Text(listOfNotNull(c.operator, c.band).joinToString(" · "), fontSize = 12.sp, color = Pal.dim)
                    }
                    Text(c.dbm?.let { "$it dBm" } ?: "–", fontSize = 13.sp, color = Pal.cell)
                }
                Spacer(Modifier.height(6.dp))
                SignalBar(c.dbm ?: -140, -130, -50, Pal.cell)
                c.distanceM?.let {
                    Text("📏 Ca ${if (it >= 1000) "%.1f km".format(it / 1000.0) else "$it m"} till masten", fontSize = 13.sp, color = Pal.cell, modifier = Modifier.padding(top = 6.dp))
                }
                if (c.details.isNotEmpty())
                    Text(c.details.joinToString(" · "), fontSize = 11.sp, color = Pal.dim, modifier = Modifier.padding(top = 4.dp))
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
