package br.com.chamaja.app

import br.com.chamaja.app.data.distanceKm
import br.com.chamaja.app.data.stateCode
import br.com.chamaja.app.ui.distance
import br.com.chamaja.app.ui.parseMoney
import org.junit.Assert.*
import org.junit.Test

class FormatTest {
    @Test fun `interpreta valores digitados em reais`() {
        mapOf("150" to 15000, "150,00" to 15000, "1.234,56" to 123456, "1.500" to 150000, "99.90" to 9990, "R$ 80,5" to 8050).forEach { (t, c) -> assertEquals(t, c, parseMoney(t)) }
        listOf("", "abc", "-5", "1,2,3", "99999999999").forEach { assertNull(it, parseMoney(it)) }
    }
    @Test fun `monta link do WhatsApp`() {
        assertEquals("https://wa.me/5511987654321?text=Ol%C3%A1%2C%20Jo%C3%A3o%21", br.com.chamaja.app.ui.whatsAppLink("(11) 98765-4321", "Olá, João!"))
        assertEquals("https://wa.me/551133334444", br.com.chamaja.app.ui.whatsAppLink("1133334444", ""))
    }
    @Test fun `formata distancias`() {
        assertEquals("A 350 m", distance(.35)); assertEquals("A 50 m", distance(.01)); assertEquals("A 1,2 km", distance(1.2)); assertEquals("A 120 km", distance(120.4)); assertNull(distance(null))
    }
    @Test fun `calcula distancia entre Sao Paulo e Rio`() = assertEquals(361.0, distanceKm(-23.5505, -46.6333, -22.9068, -43.1729), 3.0)
    @Test fun `reconhece estados com e sem acento`() {
        assertEquals("SP", stateCode("São Paulo")); assertEquals("SP", stateCode("State of São Paulo")); assertEquals("CE", stateCode("ceara")); assertEquals("RJ", stateCode("rj")); assertNull(stateCode("Lisboa"))
    }
}
