package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Hold and feed the bridgeheads: off by default, the smallest garrison, the bridgehead's plan. */
class TieniTestaTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY,
        profile.toString());
    for (final String n : List.of("Americans", "British", "Germans")) {
      Stratega.registra(data, player(n));
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInTheAlliesBoxForTheTwoNationsThatLand() {
    final StrategaInterruttori s = StrategaInterruttori.TIENI_TESTA;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(TieniTesta.attiva(data, player("Americans"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "tieni_testa");
    assertThat(TieniTesta.attiva(data, player("Americans"))).isTrue();
    assertThat(TieniTesta.attiva(data, player("British"))).isTrue();
    assertThat(TieniTesta.attiva(data, player("Germans"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(TieniTesta.TIPO);
    assertThat(RegistroDecisioni.MOTIVI)
        .contains("TIENI_TESTA_RISERVA", "TIENI_TESTA_ALIMENTATA", "TIENI_TESTA_GUARNIGIONE");
  }

  @Test
  void theSmallestGarrisonThatHolds() {
    // the retake falls by 10 points per unit
    assertThat(TieniTesta.minimo(10, k -> 100 - 10 * k, 50)).isEqualTo(5);
    assertThat(TieniTesta.minimo(4, k -> 100 - 10 * k, 50)).isEqualTo(-1);
    assertThat(TieniTesta.minimo(5, k -> 100 - 10 * k, 50)).isEqualTo(5);
    // no threat: nobody is kept
    assertThat(TieniTesta.minimo(8, k -> 0, 50)).isZero();
    assertThat(TieniTesta.minimo(0, k -> 100, 50)).isEqualTo(-1);
  }

  @Test
  void thePriceOfTakingTheBridgehead() {
    // 60 of defenders lost, the enemy loses 40: swing 20
    assertThat(TieniTesta.costo(60, 20)).isBetween(66.0, 67.0);
    assertThat(TieniTesta.costo(60, 60)).isZero();
    assertThat(TieniTesta.costo(0, 0)).isZero();
  }

  @Test
  void fewEstimatesForALargeForce() {
    final AtomicInteger calls = new AtomicInteger();
    TieniTesta.minimo(
        40,
        k -> {
          calls.incrementAndGet();
          return 100 - 3 * k;
        },
        50);
    assertThat(calls.get()).isLessThanOrEqualTo(8);
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }
}
