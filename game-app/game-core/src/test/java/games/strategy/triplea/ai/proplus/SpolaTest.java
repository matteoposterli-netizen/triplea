package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

/**
 * Step SPOLA: the data, the switch off by default and in the Allies' box, the pure rules (free load
 * of a port, a port worth the trip, the stop along the route).
 */
class SpolaTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataAndTheSwitchOffInNoBox() {
    final Spola.Config c = Spola.Config.get();
    assertThat(c.nazioni()).containsExactly("Americans", "British", "Italians");
    assertThat(c.raggio()).isEqualTo(12);
    assertThat(c.caricoMinimo()).isEqualTo(4);
    assertThat(c.sogliaRischio()).isEqualTo(40.0);
    assertThat(c.soloPatriaConOrchestratore()).isTrue();
    assertThat(StrategaInterruttori.SPOLA.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("spola")).contains(StrategaInterruttori.SPOLA);
    // 22/12, Matteo: in the "Alleati consigliati" box (not in the Axis one)
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(StrategaInterruttori.SPOLA);
    assertThat(Stratega.ALLEATI_FORTI).contains(StrategaInterruttori.SPOLA);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(StrategaInterruttori.SPOLA);
    for (final String n : new String[] {"Americans", "British", "Italians", "Germans"}) {
      final GamePlayer p = data.getPlayerList().getPlayerId(n);
      assertThat(Spola.attiva(data, p)).isFalse();
    }
    assertThat(RegistroDecisioni.TIPI).contains("spola_trasporti");
    assertThat(RegistroDecisioni.MOTIVI).contains("SPOLA_TURNO");
  }

  @Test
  void theFreeLoadOfAPort() {
    // troops only
    assertThat(Spola.caricoLibero(6, false, 10)).isEqualTo(6);
    // a home factory adds what it can place (2 per unit)
    assertThat(Spola.caricoLibero(6, true, 10)).isEqualTo(26);
    assertThat(Spola.caricoLibero(0, true, 0)).isZero();
    assertThat(Spola.valeIlViaggio(4, 4)).isTrue();
    assertThat(Spola.valeIlViaggio(2, 4)).isFalse();
  }

  @Test
  void theStopAlongTheRoute() {
    // the farthest safe stop
    assertThat(Spola.tappa(new double[] {0, 10, 60, 20}, 40)).isEqualTo(3);
    assertThat(Spola.tappa(new double[] {0, 10, 60, 80}, 40)).isEqualTo(1);
    // no safe stop ahead, safe where it is: it stays
    assertThat(Spola.tappa(new double[] {30, 70, 90}, 40)).isZero();
    // nothing safe: the least risky (the farthest on ties)
    assertThat(Spola.tappa(new double[] {90, 70, 80}, 40)).isEqualTo(1);
    assertThat(Spola.tappa(new double[] {90, 70, 70}, 40)).isEqualTo(2);
  }
}
