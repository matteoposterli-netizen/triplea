package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.ai.pro.ProTuning;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

/**
 * Step PRESSIONE A OVEST: the data, the switches off by default and in no box, the pure rules (the
 * weights, the distance factor, the purchase), Hard's hook unchanged (Global 1940, same names as
 * Europe 1940).
 */
class PressioneOvestTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataHaveTheValuesAndTheSwitchesAreOffAndInNoBox() {
    final PressioneOvest.Config c = PressioneOvest.Config.get();
    assertThat(c.nazioni()).containsExactly("Americans", "British");
    assertThat(c.pesi()).containsKeys("France", "Germany", "Western Germany", "Southern Italy");
    assertThat(c.maxTrasportiVuoti()).isEqualTo(4);
    assertThat(c.primoRound()).containsEntry("British", 2).containsEntry("Americans", 3);
    assertThat(StrategaInterruttori.RETE_PESATA.predefinito()).isFalse();
    assertThat(StrategaInterruttori.MINACCIA_OVEST.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("rete_pesata")).contains(StrategaInterruttori.RETE_PESATA);
    assertThat(StrategaInterruttori.of("minaccia_ovest"))
        .contains(StrategaInterruttori.MINACCIA_OVEST);
    assertThat(Stratega.ALLEATI_CONSIGLIATI)
        .doesNotContain(StrategaInterruttori.RETE_PESATA, StrategaInterruttori.MINACCIA_OVEST);
    assertThat(Stratega.ALLEATI_FORTI)
        .doesNotContain(StrategaInterruttori.RETE_PESATA, StrategaInterruttori.MINACCIA_OVEST);
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    assertThat(PressioneOvest.pesata(data, usa)).isFalse();
    assertThat(PressioneOvest.minaccia(data, usa)).isFalse();
    assertThat(PressioneOvest.spola(data, usa)).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains("minaccia_ovest");
    assertThat(RegistroDecisioni.MOTIVI)
        .contains("MINACCIA_TRASPORTI_AMMESSI", "MINACCIA_TRASPORTI_FERMATI", "MINACCIA_SPOLA");
  }

  @Test
  void theWeightsAndTheDistanceFactor() {
    assertThat(PressioneOvest.peso("France")).isEqualTo(3.0);
    assertThat(PressioneOvest.peso("Northern Italy")).isEqualTo(2.0);
    assertThat(PressioneOvest.peso("Poland")).isEqualTo(1.0);
    assertThat(PressioneOvest.fattoreDistanza(0)).isZero();
    assertThat(PressioneOvest.fattoreDistanza(1)).isEqualTo(1.0);
    assertThat(PressioneOvest.fattoreDistanza(2)).isCloseTo(0.5, within(1e-9));
    assertThat(PressioneOvest.fattoreDistanza(4)).isCloseTo(0.125, within(1e-9));
    assertThat(PressioneOvest.fattoreDistanza(5)).isZero();
  }

  @Test
  void thePurchaseRuleAndHardsHookUnchanged() {
    assertThat(PressioneOvest.comprareTrasporti(3, 4)).isTrue();
    assertThat(PressioneOvest.comprareTrasporti(4, 4)).isFalse();
    assertThat(ProTuning.DEFAULT.buysNewTransports(null)).isTrue();
  }
}
