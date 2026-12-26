package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The mass advance: off by default, only where the force wins and then holds. */
class AvanzataMassaTest extends AbstractClientSettingTestCase {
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
  void offByDefaultInTheAlliesBox() {
    final StrategaInterruttori s = StrategaInterruttori.AVANZATA_MASSA;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(AvanzataMassa.attiva(data, player("Americans"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "avanzata_massa");
    assertThat(AvanzataMassa.attiva(data, player("Americans"))).isTrue();
    assertThat(AvanzataMassa.attiva(data, player("British"))).isTrue();
    assertThat(AvanzataMassa.attiva(data, player("Germans"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(AvanzataMassa.TIPO);
    assertThat(RegistroDecisioni.MOTIVI)
        .contains(
            "AVANZATA_ATTACCO",
            "AVANZATA_ATTESA",
            "AVANZATA_RINUNCIA",
            "AVANZATA_SEGUE",
            "AVANZATA_NON_SEGUE");
  }

  @Test
  void theForceGoesWhereItWinsAndThenHolds() {
    final AvanzataMassa.Config c = AvanzataMassa.Config.get();
    assertThat(AvanzataMassa.avanza(90, 40, 0, c)).isTrue();
    // it does not hold for sure, but taking it back is dear
    assertThat(AvanzataMassa.avanza(90, 95, 60, c)).isTrue();
    assertThat(AvanzataMassa.avanza(90, 95, 20, c)).isFalse();
    assertThat(AvanzataMassa.avanza(60, 0, 100, c)).isFalse();
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }
}
