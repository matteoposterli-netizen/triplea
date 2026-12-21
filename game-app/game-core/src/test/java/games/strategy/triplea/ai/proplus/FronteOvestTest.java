package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

/**
 * Step ORCHESTRATORE OVEST: the data, the switch off by default and in no box, the pure check of
 * the pressure, the Germans counted in the west (Global 1940, same names as Europe 1940).
 */
class FronteOvestTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataAndTheSwitchOffInNoBox() {
    final FronteOvest.Config c = FronteOvest.Config.get();
    assertThat(c.nazioni()).containsExactly("Americans");
    assertThat(c.territoriOvest()).contains("France", "Normandy Bordeaux", "Western Germany");
    assertThat(c.basi()).containsExactly("United Kingdom", "Gibraltar");
    assertThat(c.roundVerifica()).isEqualTo(2);
    assertThat(c.crescitaMinima()).isEqualTo(3);
    assertThat(StrategaInterruttori.ORCHESTRATORE_OVEST.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("orchestratore_ovest"))
        .contains(StrategaInterruttori.ORCHESTRATORE_OVEST);
    assertThat(Stratega.ALLEATI_CONSIGLIATI)
        .doesNotContain(StrategaInterruttori.ORCHESTRATORE_OVEST);
    assertThat(Stratega.ALLEATI_FORTI).doesNotContain(StrategaInterruttori.ORCHESTRATORE_OVEST);
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    final GamePlayer uk = data.getPlayerList().getPlayerId("British");
    assertThat(FronteOvest.attivo(data, usa)).isFalse();
    assertThat(FronteOvest.attivo(data, uk)).isFalse();
    assertThat(PressioneOvest.minaccia(data, usa)).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains("fronte_ovest");
    assertThat(RegistroDecisioni.MOTIVI).contains("FASE_PRESSIONE", "FASE_SBARCO");
  }

  @Test
  void thePressureCheck() {
    // no pressure yet
    assertThat(FronteOvest.inefficace(-1, 6, 0, 0, 2, 3)).isFalse();
    // too early to judge
    assertThat(FronteOvest.inefficace(5, 6, 4, 4, 2, 3)).isFalse();
    // two rounds, Germans did not come: it does not work
    assertThat(FronteOvest.inefficace(5, 7, 4, 6, 2, 3)).isTrue();
    // two rounds, Germans came: it works
    assertThat(FronteOvest.inefficace(5, 7, 4, 7, 2, 3)).isFalse();
  }

  @Test
  void theHarbourGivesOneMoreZone() {
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    final games.strategy.engine.data.Unit tr =
        data.getUnitTypeList().getUnitTypeOrThrow("transport").createTemp(1, usa).get(0);
    // the US East coast has a harbour, the open Atlantic none
    assertThat(
            SbarcoConcentrato.bonusPorto(
                data, usa, data.getMap().getTerritoryOrNull("101 Sea Zone"), tr))
        .isEqualTo(1);
    assertThat(
            SbarcoConcentrato.bonusPorto(
                data, usa, data.getMap().getTerritoryOrNull("103 Sea Zone"), tr))
        .isZero();
  }

  @Test
  void theGermansInTheWestAreCounted() {
    assertThat(FronteOvest.tedeschiOvest(data)).isPositive();
  }
}
