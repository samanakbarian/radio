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
fun BluetoothScreen() {
    val devs by Hub.bt.devices.collectAsState()
    val status by Hub.bt.status.collectAsState()
    val now = System.currentTimeMillis()
    val trackers = devs.count { it.tracker }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Text(status, fontSize = 13.sp, color = Pal.dim, modifier = Modifier.padding(top = 10.dp))
            Row(Modifier.padding(top = 6.dp)) {
                StatTile("Bluetooth LE", "${devs.count { !it.classic }}", Pal.ble, Modifier.weight(1f))
                StatTile("Klassisk BT", "${devs.count { it.classic }}", Pal.classic, Modifier.weight(1f))
                StatTile("Spårare", "$trackers", if (trackers > 0) Pal.dns else Pal.dim, Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Hint("Telefoner, klockor, hörlurar, bilar och spårare ropar hela tiden ut små \"här är jag\"-meddelanden, flera gånger i sekunden. De är öppna för alla, och appen gissar typen utifrån dem. Många enheter byter adress var 15:e minut för att inte kunna spåras.")
            SectionTitle("Enheter runt dig", "Starkast (närmast) först · tryck för detaljer")
        }
        items(devs, key = { it.address }) { d ->
            InfoCard(onClick = { Details.open(Detail.Bt(d.address)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.emoji, fontSize = 22.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name ?: "Namnlös enhet", fontWeight = FontWeight.SemiBold, color = if (d.name == null) Pal.dim else Pal.text, maxLines = 1)
                        Text(d.kind, fontSize = 12.sp, color = Pal.dim, maxLines = 2)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${d.rssi} dBm", fontSize = 13.sp, color = if (d.classic) Pal.classic else Pal.ble)
                        Text(fmtDist(d.distance), fontSize = 12.sp, color = Pal.dim)
                    }
                }
                Spacer(Modifier.height(6.dp))
                SignalBar(d.rssi, -100, -35, if (d.classic) Pal.classic else Pal.ble)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Tag(if (d.classic) "Klassisk" else "LE", if (d.classic) Pal.classic else Pal.ble)
                    if (d.tracker) Tag("Spårare", Pal.dns)
                    if (d.separated) Tag("Borta från ägaren", Pal.bad)
                    d.maker?.let { Tag(it, Pal.dim) }
                    if (d.connectable) Tag("Anslutningsbar", Pal.dim)
                }
                Text(
                    "${d.address} · ${d.packets} signaler · sedd i ${(now - d.firstSeen) / 1000} s",
                    fontSize = 11.sp, color = Pal.dim, modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
