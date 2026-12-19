package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.ai.proplus.ReteSbarchi.Esito;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

/**
 * Step RETE DI SBARCHI: the data, the switch off by default and outside the boxes, the pure rule of
 * a candidate, the stall of the network, important targets and land distances from the map (Global
 * 1940, same names as Europe 1940).
 */
class ReteSbarchiTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataHaveTheValuesAndTheSwitchIsInTheRecommendedBox() {
    final ReteSbarchi.Config c = ReteSbarchi.Config.get();
    assertThat(c.diDefault()).isFalse();
    assertThat(c.nazioni()).containsExactly("Americans", "British");
    assertThat(c.sogliaEsposizione()).isEqualTo(50);
    assertThat(c.rinforzo()).containsEntry("Americans", "British");
    assertThat(c.sogliaTenuta()).isEqualTo(50);
    assertThat(c.distanzaRete()).isEqualTo(2);
    assertThat(StrategaInterruttori.RETE_SBARCHI.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("rete_sbarchi")).contains(StrategaInterruttori.RETE_SBARCHI);
    // 16/12 Matteo: the network goes into "Alleati consigliati" (and so into "Alleati forti")
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(StrategaInterruttori.RETE_SBARCHI);
    assertThat(Stratega.ALLEATI_FORTI).contains(StrategaInterruttori.RETE_SBARCHI);
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    assertThat(ReteSbarchi.attiva(data, usa)).isFalse();
    final GamePlayer uk = data.getPlayerList().getPlayerId("British");
    assertThat(ReteSbarchi.attiva(data, uk)).isFalse();
    assertThat(SbarcoConcentrato.attivo(data, uk)).isFalse();
  }

  @Test
  void theExposedLandingsSwitchIsOffByDefaultAndInTheRecommendedBox() {
    assertThat(StrategaInterruttori.SBARCHI_ESPOSTI.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("sbarchi_esposti"))
        .contains(StrategaInterruttori.SBARCHI_ESPOSTI);
    // 19/12 Matteo: in "Alleati consigliati"
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(StrategaInterruttori.SBARCHI_ESPOSTI);
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    assertThat(ReteSbarchi.sbarchiEsposti(data, usa)).isFalse();
  }

  @Test
  void theHoldThresholdIsReadFromTheGame() {
    ReteSbarchi.setTenuta(data.getProperties(), "Allies", 25.0);
    assertThat(ReteSbarchi.sogliaTenuta(data.getProperties(), "Allies")).isEqualTo(25);
    ReteSbarchi.setTenuta(data.getProperties(), "Allies", null);
    assertThat(ReteSbarchi.sogliaTenuta(data.getProperties(), "Allies")).isEqualTo(50);
  }

  @Test
  void importantTargetsAreTakenOnlyWhenTheyHoldOrTheNetworkIsStalled() {
    // important: wins and holds = take; wins and does not hold = defer, unless stalled
    assertThat(ReteSbarchi.valuta(true, 90, 70, 20, 33, false, 0, 50, -5))
        .isEqualTo(Esito.PRESA_STABILE);
    assertThat(ReteSbarchi.valuta(true, 90, 70, 60, 33, false, 0, 50, 10)).isEqualTo(Esito.RINVIO);
    assertThat(ReteSbarchi.valuta(true, 90, 70, 60, 33, true, 0, 50, 10))
        .isEqualTo(Esito.PRESA_STALLO);
    assertThat(ReteSbarchi.valuta(true, 60, 70, 0, 33, true, 0, 50, 10)).isEqualTo(Esito.SCARTO);
    // minor: needs network value; holds alone or trades in our favour (attrition)
    assertThat(ReteSbarchi.valuta(false, 90, 70, 30, 33, false, 0, 50, 5)).isEqualTo(Esito.SCARTO);
    assertThat(ReteSbarchi.valuta(false, 90, 70, 40, 33, false, 12, 50, -3)).isEqualTo(Esito.NODO);
    assertThat(ReteSbarchi.valuta(false, 90, 70, 80, 33, false, 12, 50, 4)).isEqualTo(Esito.NODO);
    assertThat(ReteSbarchi.valuta(false, 90, 70, 80, 33, false, 12, 50, -4))
        .isEqualTo(Esito.SCARTO);
  }

  @Test
  void exposedTransportsBlockStableTakesAndNodesButNotTheWayOut() {
    assertThat(ReteSbarchi.esposta(Esito.NODO, 60, 50)).isEqualTo(Esito.ESPOSTA);
    assertThat(ReteSbarchi.esposta(Esito.PRESA_STABILE, 60, 50)).isEqualTo(Esito.ESPOSTA);
    assertThat(ReteSbarchi.esposta(Esito.NODO, 50, 50)).isEqualTo(Esito.NODO);
    assertThat(ReteSbarchi.esposta(Esito.PRESA_STALLO, 90, 50)).isEqualTo(Esito.PRESA_STALLO);
    assertThat(ReteSbarchi.esposta(Esito.RINVIO, 90, 50)).isEqualTo(Esito.RINVIO);
  }

  @Test
  void theNetworkStallsWhenItStopsGrowing() {
    final ReteSbarchi.Stato st = new ReteSbarchi.Stato();
    st.misura(3, 0, 5);
    st.misura(4, 0, 5);
    st.misura(5, 0, 5);
    assertThat(st.stallo(2)).isFalse(); // nothing yet: no stall
    st.misura(6, 40, 5);
    assertThat(st.senzaCrescita).isZero();
    st.misura(7, 41, 5); // +2.5% < 5%
    st.misura(7, 99, 5); // same round: ignored
    assertThat(st.stallo(2)).isFalse();
    st.misura(8, 30, 5);
    assertThat(st.stallo(2)).isTrue();
    st.misura(9, 60, 5);
    assertThat(st.stallo(2)).isFalse();
  }

  @Test
  void importantTargetsAndDistancesComeFromTheMap() {
    final Territory france = data.getMap().getTerritoryOrNull("France");
    final Territory normandy = data.getMap().getTerritoryOrNull("Normandy Bordeaux");
    assertThat(ReteSbarchi.importante(france)).isTrue();
    assertThat(ReteSbarchi.importante(data.getMap().getTerritoryOrNull("Germany"))).isTrue();
    assertThat(ReteSbarchi.distanzeTerra(data, normandy, 2)).containsEntry(france, 1);
    assertThat(ReteSbarchi.distanzeTerra(data, normandy, 2).get(normandy)).isZero();
  }
}
