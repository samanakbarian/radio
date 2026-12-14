package se.radiosyn

import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import se.radiosyn.scan.*
import se.radiosyn.ui.*
import se.radiosyn.vpn.DnsEntry
import se.radiosyn.vpn.DnsLog
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background

/** Renderar varje skärm och detaljvy med påhittade signaler, inklusive besvärliga fall (dubbletter, saknade värden). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h2400dp-xxhdpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private val now = System.currentTimeMillis()

    @Before
    fun fake() {
        Hub.wifi.aps.value = listOf(
            WifiAp("Telia-4F2A", false, "aa:bb:cc:00:00:01", -48, 2437, 6, 6, "2,4 GHz", 20, "WPA2", "WiFi 6", 2, "[WPA2-PSK-CCMP][RSN-PSK-CCMP][WPS][ESS]"),
            WifiAp("Telia-4F2A-5G", false, "aa:bb:cc:00:00:02", -55, 5220, 44, 42, "5 GHz", 80, "WPA3", "WiFi 6", 2),
            WifiAp("(dolt nätverk)", true, "aa:bb:cc:00:00:03", -81, 2412, 1, 1, "2,4 GHz", 20, "WPA2", "", 9),
            WifiAp("Gästnät", false, "aa:bb:cc:00:00:04", -60, 2462, 11, 11, "2,4 GHz", 20, "Öppet", "WiFi 6", 2),
            WifiAp("Gästnät", false, "aa:bb:cc:00:00:04", -60, 2462, 11, 11, "2,4 GHz", 20, "Öppet", "WiFi 6", 2), // dubblett
        )
        Hub.bt.devices.value = listOf(
            BtDevice("4A:11:22:33:44:55", null, -70, false, "Apple", "AirTag / Hitta-pryl borta från sin ägare", "🏷️", null, false, now - 60_000, now, 40, true, true,
                listOf("0x004C (Apple): 12 19 00 11 22"), listOf("0xFD44 – Apple"), "02 01 06 1B FF 4C 00 12 19"),
            BtDevice("00:11:22:33:44:66", "JBL Flip 6", -60, true, null, "Ljud/video", "🎧", null, true, now - 5000, now, 3),
            BtDevice("C0:11:22:33:44:77", "Galaxy Watch", -66, false, "Samsung", "Klocka/aktivitetsarmband", "⌚", -4, true, now - 1000, now, 1),
        )
        Hub.cell.cells.value = listOf(
            CellTower("4G LTE", true, "Telia", "20849410", "B20 (800 MHz)", -86, 3, listOf("Mast (eNB) 81442, sektor 2", "PCI 188", "Område (TAC) 1205", "RSRP -101 dBm", "SNR 11 dB"), 1328, 806),
            // Två grannar utan cell-id som ser likadana ut – det här kraschade version 0.3
            CellTower("2G GSM", false, "Telia", "?", null, -95, 2, emptyList(), null),
            CellTower("2G GSM", false, "Telia", "?", null, -97, 2, emptyList(), null, dup = 1),
            CellTower("5G NR", false, null, "PCI 311", "n78 (3,5 GHz)", null, 0, emptyList(), null, 3549),
        )
        Hub.gnss.sats.value = listOf(
            Satellite("GPS (USA)", "🇺🇸", 12, 135f, 40f, 38f, true, 1575, true, true),
            Satellite("GPS (USA)", "🇺🇸", 12, 135f, 40f, 33f, true, 1176, true, true),
            Satellite("Galileo (EU)", "🇪🇺", 5, 250f, 70f, 41f, true, 1575, true, true),
            Satellite("BeiDou (Kina)", "🇨🇳", 3, 170f, 12f, 19f, false, 1561, false, true),
            Satellite("GLONASS (Ryssland)", "🇷🇺", 8, 20f, -2f, 0f, false, null),
        )
        DnsLog.entries.value = listOf(
            DnsEntry(now, 10123, "Väder", "app-measurement.com", "A", listOf("142.250.74.110"), true, "Google"),
            DnsEntry(now, 10123, "Väder", "app-measurement.com", "A", listOf("142.250.74.110"), true, "Google"), // samma ms
            DnsEntry(now - 1000, 10200, "Instagram", "scontent-arn2-1.cdninstagram.com", "AAAA", listOf("2a03:2880::1"), true, null),
            DnsEntry(now - 2000, 10300, "Spel", "graph.facebook.com", "A", emptyList(), false, null),
            DnsEntry(now - 3000, 10300, "Spel", "googleads.g.doubleclick.net", "A", emptyList(), true, "Google", blocked = true),
        )
        Hub.traffic.rxKBs.value = List(60) { (it % 7) * 10f }
        Hub.traffic.txKBs.value = List(60) { (it % 5) * 3f }
        Hub.field.history.value = List(100) { 48f + it % 3 }
    }

    private fun shot(@Suppress("UNUSED_PARAMETER") name: String) = rule.waitForIdle()

    private fun screen(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent { RadiosynTheme { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSizeBg()) { content() } } }
        shot(name)
    }

    @Test fun radar() = screen("radar") { RadarScreen() }
    @Test fun skydd() = screen("skydd") { ProtectScreen() }
    @Test fun wifi() = screen("wifi") { WifiScreen() }
    @Test fun bluetooth() = screen("bluetooth") { BluetoothScreen() }
    @Test fun mobilnat() = screen("mobilnat") { CellScreen() }
    @Test fun satelliter() = screen("satelliter") { GnssScreen() }
    @Test fun trafik() = screen("trafik") { TrafficScreen() }
    @Test fun historik() = screen("historik") { HistoryScreen() }
    @Test fun falt() = screen("falt") { FieldScreen() }

    private fun detail(name: String, d: Detail) {
        Details.close(); Details.open(d)
        screen(name) { DetailHost() }
        Details.close()
    }

    @Test fun detaljWifi() = detail("d-wifi", Detail.Wifi("aa:bb:cc:00:00:01"))
    @Test fun detaljBt() = detail("d-bt", Detail.Bt("4A:11:22:33:44:55"))
    @Test fun detaljCell() = detail("d-cell", Detail.Cell(Hub.cell.cells.value[0].key))
    @Test fun detaljSat() = detail("d-sat", Detail.Sat(Hub.gnss.sats.value[0].key))
    @Test fun detaljSystem() = detail("d-system", Detail.SatSystem("GPS (USA)"))
    @Test fun detaljDoman() = detail("d-doman", Detail.Domain("graph.facebook.com"))
    @Test fun detaljApp() = detail("d-app", Detail.App("Väder"))
    @Test fun detaljSaknas() = detail("d-saknas", Detail.Bt("finns-inte"))
}

private fun androidx.compose.ui.Modifier.fillMaxSizeBg() =
    this.fillMaxSize().background(Pal.bg)
