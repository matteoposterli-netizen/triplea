package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Step RINFORZO A TERRA: the data, the switch off by default and in no box, the pure rules (which
 * bridgehead is admitted, which first).
 */
class RinforzoATerraTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataAndTheSwitchOffInNoBox() {
    final RinforzoATerra.Config c = RinforzoATerra.Config.get();
    assertThat(c.nazioni()).containsExactly("Americans");
    assertThat(c.sogliaTenuta()).isEqualTo(50.0);
    assertThat(c.sogliaRischio()).isEqualTo(40.0);
    assertThat(c.minimo()).isEqualTo(1.0);
    assertThat(c.distanza()).isEqualTo(2);
    assertThat(StrategaInterruttori.RINFORZO_A_TERRA.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("rinforzo_a_terra"))
        .contains(StrategaInterruttori.RINFORZO_A_TERRA);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(StrategaInterruttori.RINFORZO_A_TERRA);
    assertThat(Stratega.ALLEATI_FORTI).doesNotContain(StrategaInterruttori.RINFORZO_A_TERRA);
    for (final String n : new String[] {"Americans", "British", "Germans"}) {
      final GamePlayer p = data.getPlayerList().getPlayerId(n);
      assertThat(RinforzoATerra.attiva(data, p)).isFalse();
    }
    assertThat(RegistroDecisioni.TIPI).contains("rinforzo_a_terra");
    assertThat(RegistroDecisioni.MOTIVI).contains("RINFORZO_A_TERRA", "RINFORZO_A_TERRA_NESSUNO");
  }

  @Test
  void theTerritoriesNearABridgehead() {
    final var t = data.getMap().getTerritoryOrNull("Normandy Bordeaux");
    final var near = RinforzoATerra.vicini(data, t, 2);
    assertThat(near).containsEntry(data.getMap().getTerritoryOrNull("France"), 1);
    assertThat(near).doesNotContainKey(t);
    assertThat(near.values()).allMatch(d -> d >= 1 && d <= 2);
  }

  @Test
  void theBridgeheadChosen() {
    final RinforzoATerra.Config c = RinforzoATerra.Config.get();
    // a target two steps away weighs half
    assertThat(RinforzoATerra.peso(30, 1)).isEqualTo(30.0);
    assertThat(RinforzoATerra.peso(30, 2)).isEqualTo(15.0);
    assertThat(RinforzoATerra.peso(30, 0)).isZero();
    // holds after the unload and is worth something
    assertThat(RinforzoATerra.ammessa(new RinforzoATerra.Candidata("A", 10, 30), c)).isTrue();
    // the Axis retakes it beyond the threshold
    assertThat(RinforzoATerra.ammessa(new RinforzoATerra.Candidata("A", 10, 70), c)).isFalse();
    // next to nothing of value
    assertThat(RinforzoATerra.ammessa(new RinforzoATerra.Candidata("A", 0, 0), c)).isFalse();
    // the highest value that holds, then by name
    assertThat(
            RinforzoATerra.scegli(
                List.of(
                    new RinforzoATerra.Candidata("Normandy Bordeaux", 40, 80),
                    new RinforzoATerra.Candidata("Southern France", 20, 10),
                    new RinforzoATerra.Candidata("Holland Belgium", 20, 40),
                    new RinforzoATerra.Candidata("Norway", 5, 0)),
                c))
        .map(RinforzoATerra.Candidata::nome)
        .contains("Holland Belgium");
    assertThat(
            RinforzoATerra.scegli(
                List.of(new RinforzoATerra.Candidata("Normandy Bordeaux", 40, 80)), c))
        .isEmpty();
  }
}
