package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DifesaAereaTest {
  @TempDir Path profile;

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void inProductionOnBothSidesNiente_neutraliOnTheAxisToo() {
    assertThat(Stratega.ASSE_CONSIGLIATO)
        .contains(
            StrategaInterruttori.RIPARAZIONI_MISURATE,
            StrategaInterruttori.CACCIA_INTERCETTORI,
            StrategaInterruttori.NIENTE_NEUTRALI);
    assertThat(Stratega.ALLEATI_CONSIGLIATI)
        .contains(
            StrategaInterruttori.RIPARAZIONI_MISURATE, StrategaInterruttori.CACCIA_INTERCETTORI);
    // still off by default: Pro+ nudo stays Hard
    assertThat(StrategaInterruttori.RIPARAZIONI_MISURATE.predefinito()).isFalse();
    assertThat(StrategaInterruttori.CACCIA_INTERCETTORI.predefinito()).isFalse();
  }

  @Test
  void aFactoryInRangeOfEnemyBombersIsThreatenedOnlyAfterARaid() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    final GameData data = TestMapGameData.GLOBAL1940.getGameData();
    for (final String n : List.of("Germans", "British")) {
      Stratega.registra(data, data.getPlayerList().getPlayerId(n));
    }
    final GamePlayer de = data.getPlayerList().getPlayerId("Germans");
    final GamePlayer uk = data.getPlayerList().getPlayerId("British");
    assertThat(DifesaAerea.caccia(data, de)).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Axis", "caccia_intercettori");
    assertThat(DifesaAerea.caccia(data, de)).isTrue();
    assertThat(DifesaAerea.caccia(data, uk)).isFalse();
    final Territory london = data.getMap().getTerritoryOrNull("United Kingdom");
    data.performChange(
        ChangeFactory.addUnits(
            london, data.getUnitTypeList().getUnitTypeOrThrow("bomber").create(4, uk)));
    // bombers in range but no raid yet: no factory wants fighters
    assertThat(DifesaAerea.bombardate(data, de, 2)).isEmpty();
    assertThat(DifesaAerea.minacciate(data, de)).isEmpty();
  }

  @Test
  void theDataHaveTheValuesAndTheSwitchesAreOff() {
    final DifesaAerea.Config c = DifesaAerea.Config.get();
    assertThat(c.cacciaTipo()).isEqualTo("fighter");
    assertThat(c.bombardieriMinimi()).isEqualTo(2);
    assertThat(c.massimoPerFabbrica()).isEqualTo(4);
    assertThat(StrategaInterruttori.RIPARAZIONI_MISURATE.predefinito()).isFalse();
    assertThat(StrategaInterruttori.CACCIA_INTERCETTORI.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("riparazioni_misurate"))
        .contains(StrategaInterruttori.RIPARAZIONI_MISURATE);
    assertThat(StrategaInterruttori.of("caccia_intercettori"))
        .contains(StrategaInterruttori.CACCIA_INTERCETTORI);
  }

  @Test
  void theRepairIsTheSmallestThatPlacesWhatThePusBuy() {
    // the 12/12 case: Germany 44 PU, two factories at the maximum damage (20 on 10), infantry 3
    final int[] r = DifesaAerea.piano(new int[] {20, 20}, new int[] {10, 10}, 0, 44, 3, 0);
    final int repaired = r[0] + r[1];
    final int capacity = Math.max(0, 10 - (20 - r[0])) + Math.max(0, 10 - (20 - r[1]));
    assertThat(capacity).isGreaterThanOrEqualTo((44 - repaired) / 3);
    // one factory brought back first (the second one would need 11 points for 1 capacity)
    assertThat(r[1]).isZero();
    assertThat(repaired).isLessThan(25);
    // enough capacity elsewhere: nothing repaired
    assertThat(DifesaAerea.piano(new int[] {6}, new int[] {10}, 20, 30, 3, 1)).containsExactly(0);
    // little damage: only what the units need (3 points: capacity 9, 27 PU = 9 units)
    assertThat(DifesaAerea.piano(new int[] {4}, new int[] {10}, 0, 30, 3, 0)).containsExactly(3);
    // no PU: nothing
    assertThat(DifesaAerea.piano(new int[] {10}, new int[] {10}, 0, 0, 3, 0)).containsExactly(0);
  }

  @Test
  void theFightersWantedAreAShareOfTheBombersWithAMinimumAndACap() {
    final DifesaAerea.Config c = DifesaAerea.Config.get();
    assertThat(DifesaAerea.voluti(1, c)).isZero();
    assertThat(DifesaAerea.voluti(2, c)).isEqualTo(1);
    assertThat(DifesaAerea.voluti(7, c)).isEqualTo(4);
    assertThat(DifesaAerea.voluti(20, c)).isEqualTo(4);
  }

  @Test
  void theFightersTakeOffOnlyWhenTheExpectedGainCoversTheLoss() {
    // 4 fighters (1/6 each) against 2 bombers: gain 4/6 x (12 + 3.5) > loss 2/6 x 10
    assertThat(
            DifesaAerea.decolla(
                4 / 6.0,
                List.of(12, 12),
                List.of(true, true),
                2 / 6.0,
                List.of(10, 10, 10, 10),
                3.5,
                1.0))
        .isTrue();
    // 1 fighter against 4 bombers and 3 escorts: gain 1/6 x 10 < loss 1 x 10
    assertThat(
            DifesaAerea.decolla(
                1 / 6.0,
                List.of(10, 10, 10, 12, 12, 12, 12),
                List.of(false, false, false, true, true, true, true),
                7 / 6.0,
                List.of(10),
                3.5,
                1.0))
        .isFalse();
  }
}
